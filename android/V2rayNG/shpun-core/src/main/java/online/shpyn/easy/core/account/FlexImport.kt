package online.shpyn.easy.core.account

import online.shpyn.easy.core.slots.SlotId
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * #39: adding a chosen Flex to this phone after the owner signed in (contract account-api §import).
 * The grant is one-time, lives 60 s, and is kept in memory only: never stored, logged or shown.
 */
object FlexImport {
    private val UUID = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")

    /** 201 {grant, expiresIn}: the grant, or null when the answer is not exactly that. */
    fun parseGrant(body: String): String? {
        val o = obj(body) ?: return null
        val grant = o.get("grant")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
        val ttl = o.get("expiresIn")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asLong ?: -1
        return grant.takeIf { OwnerAuth.isToken(it) && ttl in 1..60 }
    }

    private fun obj(body: String): JsonObject? = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()

    /** 200 {bundleId, active} from POST /device/import. */
    data class Added(val bundleId: String, val active: Boolean)

    fun parseAdded(body: String): Added? {
        val o = obj(body) ?: return null
        val id = o.get("bundleId")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString?.lowercase() ?: return null
        val active = o.get("active")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean ?: return null
        return Added(id, active).takeIf { UUID.matches(id) }
    }

    /** What the phone does after POST /device/import answered (or did not). */
    enum class Redeem {
        /** 409 import_expired: the grant is gone; the owner chooses again. */
        EXPIRED,
        /** 409 device_changed (or 401 on the device token): re-read /device, then the owner tries again. */
        CHANGED,
        /** 404 / 400: this subscription cannot be added here. */
        REFUSED,
        /** No answer, 429 or 5xx: the outcome is unknown; compare /device before saying anything. */
        UNKNOWN,
    }

    fun redeemFailure(code: Int?, body: String): Redeem {
        val error = runCatching { obj(body)?.get("error")?.asString }.getOrNull()
        return when {
            code == null || code == 429 || code >= 500 -> Redeem.UNKNOWN
            code == 409 && error == "import_expired" -> Redeem.EXPIRED
            code == 409 || code == 401 -> Redeem.CHANGED
            else -> Redeem.REFUSED
        }
    }

    fun saved(expected: Map<SlotId, String>, stored: Map<SlotId, String?>): Boolean =
        SlotId.entries.all { slot -> expected[slot]?.let { it == stored[slot] } == true }
}
