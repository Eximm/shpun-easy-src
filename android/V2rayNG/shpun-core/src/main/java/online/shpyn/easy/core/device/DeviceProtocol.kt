package online.shpyn.easy.core.device

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import online.shpyn.easy.core.slots.SlotId
import online.shpyn.easy.core.slots.SlotUrls

/**
 * Client side of contracts/subscriptions-api.md "Установка и привязка" / "Восстановление на телефоне" (#11, #25).
 * Pure logic: the app supplies keys, HTTP and storage.
 */
object DeviceCode {
    private val FORMAT = Regex("^[0-9]{6}$")

    fun isValid(code: String?): Boolean = code != null && FORMAT.matches(code)

    /** "012345" -> "012 345"; leading zeros are part of the code. */
    fun display(code: String): String = if (isValid(code)) code.substring(0, 3) + " " + code.substring(3) else code
}

object RegistrationProof {
    private const val CONTEXT = "shpun-easy-register/v1"

    /** UTF-8 bytes signed with SHA256withECDSA: "shpun-easy-register/v1\n" + nonce + "\n" + hwid. */
    fun message(nonce: String, hwid: String): ByteArray = "$CONTEXT\n$nonce\n$hwid".toByteArray(Charsets.UTF_8)
}

/** Registration answer of POST /devices. */
data class Registration(val deviceId: String, val code: String, val token: String, val revision: Long, val state: DeviceState.Kind)

/** GET /device. */
data class DeviceState(
    val deviceId: String,
    val code: String,
    val revision: Long,
    val kind: Kind,
    val pending: Pending?,
    /** Only slots present in the answer; an omitted slot is left untouched. */
    val slots: Map<SlotId, SlotGrant>,
    /** Confirmed bundles of this installation (#31); null from a server that does not send the field. */
    val bundles: List<ServerBundle>? = null,
    val activeBundleId: String? = null,
) {
    data class ServerBundle(val bundleId: String, val slots: Map<SlotId, SlotGrant>)

    enum class Kind { UNBOUND, PENDING, BOUND, REVOKED }

    data class Pending(val requestId: String, val buyer: String, val expiresAt: Long)

    data class SlotGrant(
        val revision: Long,
        val subscriptionId: String,
        val status: Status,
        val urls: SlotUrls?,
        val confirmedDeletion: Boolean,
    )

    enum class Status(val wire: String) {
        ACTIVE("active"), EXPIRED("expired"), TRAFFIC_EXHAUSTED("traffic_exhausted"), DEVICE_LIMIT("device_limit"),
        TEMPORARILY_UNAVAILABLE("temporarily_unavailable"), INVALID_RESPONSE("invalid_response"),
        REVOKED("revoked"), DELETED("deleted"), UNKNOWN("unknown");

        companion object {
            fun of(wire: String?): Status = entries.firstOrNull { it.wire == wire } ?: UNKNOWN
        }
    }
}

/**
 * Strict parsing of the device API answers. Anything malformed is rejected as a whole (null); the caller then
 * keeps its last good state. Subscription URLs must be HTTPS and distinct; they are never logged.
 */
object DeviceProtocol {
    private val UUID = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    private val TOKEN = Regex("^[A-Za-z0-9_-]{43}$")

    fun parseRegistration(json: String): Registration? = runCatching {
        val o = obj(json) ?: return null
        val token = o.str("deviceToken")?.takeIf { TOKEN.matches(it) } ?: return null
        val base = parseState(o) ?: return null
        Registration(base.deviceId, base.code, token, base.revision, base.kind)
    }.getOrNull()

    fun parseDevice(json: String): DeviceState? = runCatching { obj(json)?.let(::parseState) }.getOrNull()

    private fun parseState(o: JsonObject): DeviceState? {
        val deviceId = o.str("deviceId")?.takeIf { UUID.matches(it) } ?: return null
        val code = o.str("code")?.takeIf { DeviceCode.isValid(it) } ?: return null
        val revision = o.long("revision")?.takeIf { it > 0 } ?: return null
        val kind = when (o.str("state")) {
            "unbound" -> DeviceState.Kind.UNBOUND
            "pending" -> DeviceState.Kind.PENDING
            "bound" -> DeviceState.Kind.BOUND
            "revoked" -> DeviceState.Kind.REVOKED
            else -> return null
        }
        val pending = o.obj("pending")?.let { p ->
            val id = p.str("requestId")?.takeIf { UUID.matches(it) } ?: return null
            val buyer = p.str("buyer")?.takeIf { it.isNotBlank() && it.length <= 64 } ?: return null
            DeviceState.Pending(id, buyer, p.long("expiresAt") ?: return null)
        }
        if (kind == DeviceState.Kind.PENDING && pending == null) return null
        val slots = parseSlots(o.obj("slots")) ?: return null
        val bundles = o.get("bundles")?.takeIf { !it.isJsonNull }?.let { el ->
            if (!el.isJsonArray) return null
            el.asJsonArray.map { b ->
                val bo = b.takeIf { it.isJsonObject }?.asJsonObject ?: return null
                val id = bo.str("bundleId")?.takeIf { UUID.matches(it) }?.lowercase() ?: return null
                DeviceState.ServerBundle(id, parseSlots(bo.obj("slots")) ?: return null)
            }.also { list -> if (list.map { it.bundleId }.toSet().size != list.size) return null }
        }
        val active = o.get("activeBundleId")?.takeIf { !it.isJsonNull }?.let { el ->
            o.str("activeBundleId")?.takeIf { UUID.matches(it) }?.lowercase() ?: return null
        }
        return DeviceState(deviceId, code, revision, kind, pending, slots, bundles, active)
    }

    /** Null = malformed. An absent object is an empty map: omission and null leave slots untouched. */
    private fun parseSlots(s: JsonObject?): Map<SlotId, DeviceState.SlotGrant>? {
        val slots = LinkedHashMap<SlotId, DeviceState.SlotGrant>()
        if (s == null) return slots
        for (slot in SlotId.entries) {
            val el = s.get(slot.key) ?: continue
            if (el.isJsonNull) continue
            slots[slot] = parseSlot(el) ?: return null
        }
        return slots
    }

    private fun parseSlot(el: JsonElement): DeviceState.SlotGrant? {
        val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val revision = o.long("revision")?.takeIf { it > 0 } ?: return null
        val subscriptionId = o.str("subscriptionId")?.takeIf { it.isNotBlank() } ?: return null
        val status = DeviceState.Status.of(o.str("status"))
        val urls = if (status == DeviceState.Status.ACTIVE) {
            val url = o.str("url")?.takeIf(::isHttps) ?: return null
            val fallback = o.str("fallbackUrl")?.takeIf(::isHttps) ?: return null
            if (url == fallback) return null
            SlotUrls(url, fallback)
        } else null
        val deletion = o.get("confirmedDeletion")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean == true
        return DeviceState.SlotGrant(revision, subscriptionId, status, urls, deletion)
    }

    private fun isHttps(url: String) = url.startsWith("https://") && url.length > 8 && url.none { it.isWhitespace() }

    private fun obj(json: String): JsonObject? = JsonParser.parseString(json).takeIf { it.isJsonObject }?.asJsonObject
    private fun JsonObject.str(n: String): String? = get(n)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
    private fun JsonObject.long(n: String): Long? = get(n)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.let { runCatching { it.asLong }.getOrNull() }
    private fun JsonObject.obj(n: String): JsonObject? = get(n)?.takeIf { it.isJsonObject }?.asJsonObject
}

/** What to do with one slot of a GET /device answer, given what this device last applied. */
sealed class SlotAction {
    /** Store these addresses (replacement verified in staging before it replaces a working slot). */
    data class Apply(val urls: SlotUrls) : SlotAction()

    /** Stop using the slot; keep the record (revoked). */
    data object Revoke : SlotAction()

    /** Remove the slot: only after an explicit, confirmed deletion with a newer revision. */
    data object Delete : SlotAction()

    /** Show the reason, keep URLs (expired, traffic, limit); or keep the last good state (temporary, unknown). */
    data class Keep(val status: DeviceState.Status) : SlotAction()

    /** Old or repeated revision, or a command for a previous subscription: ignore. */
    data object Stale : SlotAction()
}

/** Last applied revision of a slot; survives deletion so an old command is never replayed. */
data class AppliedSlot(val revision: Long, val subscriptionId: String)

/** The slot on the phone, as far as the device API is concerned. */
enum class LocalSlot { PRESENT, EMPTY, DELETED_BY_USER }

object SlotPolicy {
    /**
     * [explicit]: the user asked for it on this phone (accepted a binding, or "Обновить" on the code card). Only then
     * is an active grant applied to an empty slot whatever its revision, and only then does a subscription the user
     * deleted come back (#29: no automatic restore after deletion, also not on a later revision).
     */
    fun decide(grant: DeviceState.SlotGrant, applied: AppliedSlot?, local: LocalSlot = LocalSlot.PRESENT, explicit: Boolean = false): SlotAction {
        val active = grant.status == DeviceState.Status.ACTIVE && grant.urls != null
        if (local != LocalSlot.PRESENT && explicit && active) return SlotAction.Apply(grant.urls!!)
        if (local == LocalSlot.DELETED_BY_USER) return SlotAction.Stale
        if (applied != null && grant.revision <= applied.revision) return SlotAction.Stale
        return when (grant.status) {
            DeviceState.Status.ACTIVE -> SlotAction.Apply(grant.urls ?: return SlotAction.Stale)
            DeviceState.Status.REVOKED -> SlotAction.Revoke
            DeviceState.Status.DELETED ->
                // Only for the subscription this slot holds, and only when confirmed (contract "deleted").
                if (grant.confirmedDeletion && applied != null && applied.subscriptionId == grant.subscriptionId) SlotAction.Delete
                else SlotAction.Keep(grant.status)
            else -> SlotAction.Keep(grant.status)
        }
    }
}
