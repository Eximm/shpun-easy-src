package online.shpyn.easy

import android.content.Context
import com.google.gson.Gson
import com.v2ray.ang.AppConfig
import com.v2ray.ang.util.LogUtil
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import online.shpyn.easy.core.bundle.BundleSync
import online.shpyn.easy.core.device.AppliedSlot
import online.shpyn.easy.core.device.DeviceProtocol
import online.shpyn.easy.core.device.DeviceState
import online.shpyn.easy.core.device.LocalSlot
import online.shpyn.easy.core.device.RegistrationProof
import online.shpyn.easy.core.device.SlotAction
import online.shpyn.easy.core.device.SlotPolicy
import online.shpyn.easy.core.slots.SlotChange
import online.shpyn.easy.core.slots.SlotId
import java.util.concurrent.TimeUnit

/**
 * Device registration and recovery by code (contracts/subscriptions-api.md, #11/#25).
 *
 * The bearer token goes only to the Easy API endpoints of this build, never to subscription hosts. Nothing here
 * blocks the VPN: already issued subscriptions keep working offline. A failed registration leaves the stored code;
 * a local stand-in code is never generated.
 */
object EasyDevice {
    sealed class Result {
        data class Ok(val state: DeviceState, val applied: Set<SlotId>, val acceptedId: String? = null) : Result()
        /** No Easy API configured in this build (e.g. release before the production endpoints exist). */
        data object NotConfigured : Result()
        data object Unavailable : Result()
        data object Revoked : Result()
    }

    private val json = "application/json; charset=utf-8".toMediaType()
    private val gson = Gson()

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false) // never carry Authorization anywhere else
            .build()
    }

    fun endpoints(context: Context): List<String> =
        context.resources.getStringArray(com.v2ray.ang.R.array.shpun_device_endpoints)
            .map { it.trim().trimEnd('/') }.filter { it.startsWith("https://") }

    private class Http(val code: Int, val body: String, val retryAfter: Long?)

    /**
     * Primary endpoint, then backup on network failure, 429 or 5xx. Null when none answered.
     * [primaryOnly]: a one-time import grant is never sent to the separate backup domain (#39).
     */
    private fun call(context: Context, method: String, path: String, body: Any?, token: String?, primaryOnly: Boolean = false): Http? {
        for (base in endpoints(context).let { if (primaryOnly) it.take(1) else it }) {
            val req = Request.Builder().url(base + path).header("Accept", "application/json").apply {
                token?.let { header("Authorization", "Bearer $it") }
                when (method) {
                    "GET" -> get()
                    else -> post(gson.toJson(body).toRequestBody(json))
                }
            }.build()
            val res = runCatching { http.newCall(req).execute() }.getOrElse {
                LogUtil.w(AppConfig.TAG, "Shpun device: endpoint unreachable (${it.javaClass.simpleName})")
                null
            } ?: continue
            val out = res.use { Http(it.code, it.body?.string().orEmpty(), it.header("Retry-After")?.toLongOrNull()) }
            if (out.code == 429 || out.code >= 500) {
                LogUtil.w(AppConfig.TAG, "Shpun device: $method $path -> ${out.code}")
                continue
            }
            return out
        }
        return null
    }

    /** Registers (or re-proves) this installation's key; stores code and sealed token. */
    private fun register(context: Context): Result? {
        val spki = EasyDeviceKey.publicKeySpki()
        val ch = call(context, "POST", "/challenges", mapOf("publicKeySpki" to spki), null) ?: return Result.Unavailable
        if (ch.code != 201) return Result.Unavailable
        val nonce = runCatching { gson.fromJson(ch.body, Map::class.java)["nonce"] as String }.getOrNull() ?: return Result.Unavailable
        val hwid = EasyStore.hwid
        val proof = EasyDeviceKey.sign(RegistrationProof.message(nonce, hwid))
        val reg = call(context, "POST", "/devices",
            linkedMapOf("publicKeySpki" to spki, "nonce" to nonce, "proof" to proof, "hwid" to hwid), null) ?: return Result.Unavailable
        if (reg.code == 403) return Result.Revoked.also { EasyStore.deviceKind = DeviceState.Kind.REVOKED.name }
        if (reg.code != 201) return Result.Unavailable.also { LogUtil.w(AppConfig.TAG, "Shpun device: register -> ${reg.code}") }
        val r = DeviceProtocol.parseRegistration(reg.body) ?: return Result.Unavailable
        EasyStore.deviceCode = r.code
        EasyStore.deviceId = r.deviceId
        EasyStore.deviceToken = EasyDeviceKey.seal(r.token)
        EasyStore.deviceKind = r.state.name
        LogUtil.i(AppConfig.TAG, "Shpun device: registered")
        return null
    }

    /**
     * Older builds saved the device token without the id. A stale cabinet session
     * can make GET /device fail before it returns that id. On explicit import,
     * prove the same installation key and HWID without needing the old subscription.
     * Serialized with sync so two calls cannot rotate each other's token.
     */
    @Synchronized
    fun identityForImport(context: Context): String? {
        if (endpoints(context).isEmpty() || EasyStore.deviceKind == DeviceState.Kind.REVOKED.name) return null
        val id = EasyStore.deviceId
        if (id != null && EasyDeviceKey.open(EasyStore.deviceToken) != null) return id
        if (register(context) != null) return null
        return EasyStore.deviceId
    }

    /**
     * Blocking. Registers when needed, reads GET /device and applies newer slot revisions.
     * [restore]: empty slots the user explicitly asked to bring back; their current server grant is applied even
     * when this device already applied that revision before the user deleted the slot.
     */
    @Synchronized
    fun sync(context: Context, restore: Set<SlotId> = emptySet(), explicit: Boolean = restore.isNotEmpty(), acceptedId: String? = null): Result {
        if (endpoints(context).isEmpty()) return Result.NotConfigured
        if (EasyStore.deviceKind == DeviceState.Kind.REVOKED.name) return Result.Revoked
        for (attempt in 0..1) {
            val token = EasyDeviceKey.open(EasyStore.deviceToken)
            if (token == null) register(context)?.let { return it }
            val t = EasyDeviceKey.open(EasyStore.deviceToken) ?: return Result.Unavailable
            val res = call(context, "GET", "/device", null, t) ?: return Result.Unavailable
            if (res.code == 401 && attempt == 0) {
                // Token lost or rotated elsewhere: a fresh challenge with the same key keeps device and code.
                EasyStore.deviceToken = null
                continue
            }
            if (res.code != 200) return Result.Unavailable
            val state = DeviceProtocol.parseDevice(res.body) ?: return Result.Unavailable
            return Result.Ok(state, apply(state, restore, explicit, acceptedId))
        }
        return Result.Unavailable
    }

    private fun apply(state: DeviceState, restore: Set<SlotId>, explicit: Boolean, acceptedId: String?): Set<SlotId> {
        EasyStore.deviceCode = state.code
        EasyStore.deviceId = state.deviceId
        EasyStore.deviceKind = state.kind.name
        EasyStore.devicePending = state.pending
        val plan = BundleSync.plan(state, EasyStore.localBundles(), explicit, acceptedId)
        if (plan == null) return applyActive(state.slots, restore) // server without bundles
        // #31: bundles are the source; the top-level slots are never imported again.
        EasyStore.useBundleRevisions()
        EasyStore.serverBundleIds = state.bundles.orEmpty().map { it.bundleId }.toSet()
        EasyStore.saveSyncPlan(plan)
        val changed = plan.activeGrants?.let { applyActive(it, if (explicit && (acceptedId == null || acceptedId == EasyStore.activeBundleId)) SlotId.entries.toSet() else if (acceptedId == null) restore else emptySet()) }.orEmpty().toMutableSet()
        plan.adopt?.let { changed += EasyStore.activateIntoEmpty(it) }
        // A bundle seen for the first time gets its name, term and traffic once (#31).
        EasyStore.bundleRecords().filter { r -> r.id != EasyStore.activeBundleId && r.slots.isNotEmpty() && r.slots.all { it.meta == null } }
            .forEach { EasyStore.probeBundle(it.id) }
        return changed
    }

    /** Grants of the bundle in the working slots. */
    private fun applyActive(grants: Map<SlotId, DeviceState.SlotGrant>, restore: Set<SlotId>): Set<SlotId> {
        val changed = mutableSetOf<SlotId>()
        for ((slot, grant) in grants) {
            val local = when {
                EasyStore.slotItem(slot) != null -> LocalSlot.PRESENT
                EasyStore.deletedByUser(slot) -> LocalSlot.DELETED_BY_USER
                else -> LocalSlot.EMPTY
            }
            val action = SlotPolicy.decide(grant, EasyStore.appliedSlot(slot), local, explicit = slot in restore)
            when (action) {
                is SlotAction.Apply -> {
                    val result = EasyStore.assignSlot(slot, action.urls, null)
                    if (result == SlotChange.REPLACEMENT_FAILED) continue // retried on the next sync
                    if (result == SlotChange.CREATED) EasyStore.refreshSlot(slot)
                    if (result != SlotChange.UNCHANGED) changed += slot
                }
                SlotAction.Revoke, SlotAction.Delete -> {
                    EasyStore.removeSlot(slot)
                    changed += slot
                }
                is SlotAction.Keep, SlotAction.Stale -> Unit
            }
            if (action !is SlotAction.Stale) {
                EasyStore.setAppliedSlot(slot, AppliedSlot(grant.revision, grant.subscriptionId))
                EasyStore.setSlotServerStatus(slot, grant.status.wire)
            }
        }
        return changed
    }

    /** Answers a pending request shown with the buyer's mask. Blocking. */
    fun confirm(context: Context, requestId: String, accept: Boolean): Result {
        val token = EasyDeviceKey.open(EasyStore.deviceToken) ?: return Result.Unavailable
        val res = call(context, "POST", "/device/confirm", mapOf("requestId" to requestId, "accept" to accept), token)
            ?: return Result.Unavailable
        LogUtil.i(AppConfig.TAG, "Shpun device: confirm($accept) -> ${res.code}")
        // Whatever happened (409 request_changed included), re-read the authoritative state. Accepting on the
        // phone is the explicit action that may bring back a subscription the user deleted here earlier.
        val ok = accept && res.code == 200
        val restore = if (ok) SlotId.entries.filter { EasyStore.slotItem(it) == null }.toSet() else emptySet()
        val id = if (!ok) null else runCatching {
            val raw = org.json.JSONObject(res.body).getString("acceptedBundleId")
            java.util.UUID.fromString(raw).toString().takeIf { it == raw }
        }.getOrNull()
        val result = sync(context, restore, explicit = id != null, acceptedId = id)
        if (result !is Result.Ok || id == null) return result
        val accepted = result.state.bundles?.singleOrNull { it.bundleId == id } ?: return result
        return if (accepted.slots.size == SlotId.entries.size && accepted.slots.values.all { it.status.wire == "active" })
            result.copy(acceptedId = id) else result
    }

    /**
     * #39: redeems a one-time grant the cabinet issued for this installation. Blocking. The grant goes in the
     * JSON body to the primary endpoint only, is not retried elsewhere and is not kept.
     * Left: the bundle added; Right: why not (an unknown outcome included: the caller compares /device).
     */
    fun redeemImport(context: Context, grant: String): Pair<online.shpyn.easy.core.account.FlexImport.Added?, online.shpyn.easy.core.account.FlexImport.Redeem?> {
        val token = EasyDeviceKey.open(EasyStore.deviceToken) ?: return null to online.shpyn.easy.core.account.FlexImport.Redeem.CHANGED
        val res = call(context, "POST", "/device/import", mapOf("grant" to grant), token, primaryOnly = true)
        LogUtil.i(AppConfig.TAG, "Shpun device: import -> ${res?.code}")
        if (res?.code == 200) online.shpyn.easy.core.account.FlexImport.parseAdded(res.body)?.let { return it to null }
        return null to online.shpyn.easy.core.account.FlexImport.redeemFailure(res?.code?.takeIf { it != 200 } ?: if (res == null) null else 503, res?.body.orEmpty())
    }

    /**
     * POST /device/active (#31): the server checks the owner and both profiles. True only on 200; on 404, 409 or
     * 503 the caller keeps the previous bundle and re-reads /device.
     */
    fun select(context: Context, bundleId: String): Boolean {
        val token = EasyDeviceKey.open(EasyStore.deviceToken) ?: return false
        val res = call(context, "POST", "/device/active", mapOf("bundleId" to bundleId), token) ?: return false
        LogUtil.i(AppConfig.TAG, "Shpun device: select bundle -> ${res.code}")
        return res.code == 200
    }
}
