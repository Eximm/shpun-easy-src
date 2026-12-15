package online.shpyn.easy

import android.content.Context
import com.v2ray.ang.AppConfig
import com.v2ray.ang.util.LogUtil
import online.shpyn.easy.core.activation.ActivationDecision
import online.shpyn.easy.core.activation.ActivationPolicy
import online.shpyn.easy.core.activation.ActivationResult
import online.shpyn.easy.core.activation.ActivationVerifier
import online.shpyn.easy.core.activation.ApkSigningBlock
import online.shpyn.easy.core.slots.SlotChange
import online.shpyn.easy.core.slots.SlotId
import online.shpyn.easy.core.slots.SlotUrls
import java.io.File

/**
 * Applies the activation payload embedded in this APK's signing block (contracts/activation-payload.md).
 * Format is a DRAFT until approved by backend; see coordination/TASKS.md A-006 / B-002.
 */
object EasyActivation {

    sealed class Outcome {
        data object NoPayload : Outcome()
        data class Rejected(val why: String) : Outcome()
        data class Ignored(val reason: ActivationDecision.Reason) : Outcome()
        data class Applied(val slots: Set<SlotId>) : Outcome()
    }

    /** Blocking (reads the APK): call off the main thread. */
    fun applyEmbedded(context: Context, nowEpochSec: Long = System.currentTimeMillis() / 1000): Outcome {
        val keys = trustedKeys(context)
        val raw = try {
            ApkSigningBlock.readValue(File(context.applicationInfo.sourceDir))
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Shpun activation: cannot read signing block", e)
            return Outcome.Rejected("format")
        } ?: return Outcome.NoPayload

        if (keys.isEmpty()) return Outcome.Rejected("no trusted keys in this build")

        val payload = when (val r = ActivationVerifier(keys, allowLegacy = com.v2ray.ang.BuildConfig.DEBUG).verify(raw, nowEpochSec)) {
            is ActivationResult.Invalid -> {
                LogUtil.w(AppConfig.TAG, "Shpun activation rejected: ${r.reason}")
                return Outcome.Rejected(r.reason.name)
            }
            is ActivationResult.Valid -> r.payload
        }

        return when (val d = ActivationPolicy.decide(EasyStore.activationState, payload)) {
            is ActivationDecision.Ignore -> Outcome.Ignored(d.reason)
            is ActivationDecision.Apply -> {
                // contracts/activation-payload.md v0.2 (#9): an APK only fills empty slots of a clean installation.
                // It never removes a slot (null is ignored) and never replaces a stored URL, so a failed or
                // interrupted run is simply repeated on the next start: writing an empty slot is idempotent.
                val filled = mutableSetOf<SlotId>()
                for ((slot, grant) in payload.slots) {
                    if (grant == null || EasyStore.slotItem(slot) != null) continue
                    if (EasyStore.assignSlot(slot, SlotUrls(grant.subUrl, grant.fallbackUrl), grant.title) == SlotChange.CREATED) filled += slot
                }
                payload.supportTelegram?.let { EasyStore.supportUrl = it }
                EasyStore.offlineFirstConnect = payload.offlineFirstConnect
                // Commit the state last: it is what makes the next start ignore this APK.
                EasyStore.activationState = d.newState
                LogUtil.i(AppConfig.TAG, "Shpun activation applied: payload=${payload.payloadId} gen=${payload.generation}")
                Outcome.Applied(filled)
            }
        }
    }

    /**
     * Trusted Ed25519 keys as "kid:hex" strings from resources. Release builds ship none until the
     * production key is provided by backend (B-002); shpunDebug ships a published TEST key.
     */
    private fun trustedKeys(context: Context): Map<String, ByteArray> =
        context.resources.getStringArray(com.v2ray.ang.R.array.shpun_activation_keys)
            .mapNotNull { entry ->
                val kid = entry.substringBefore(':', "")
                val hex = entry.substringAfter(':', "")
                if (kid.isBlank() || hex.length != 64) null else kid to hexToBytes(hex)
            }.toMap()
}

private fun hexToBytes(hex: String): ByteArray =
    ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
