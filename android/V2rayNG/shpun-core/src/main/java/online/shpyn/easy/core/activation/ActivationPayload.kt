package online.shpyn.easy.core.activation

import online.shpyn.easy.core.slots.SlotId

/** Decoded `shpun-easy-activation/v1` payload, see contracts/activation-payload.md. */
data class ActivationPayload(
    val payloadId: String,
    val bundleId: String,
    val generation: Long,
    val issuedAt: Long,
    val expiresAt: Long?,
    val activation: Activation?,
    /**
     * Only slots present in the payload are listed. A slot mapped to `null` means "remove this
     * slot"; a slot missing from the map means "leave it unchanged".
     */
    val slots: Map<SlotId, SlotGrant?>,
    val supportTelegram: String?,
    val offlineFirstConnect: Boolean,
) {
    data class Activation(val endpoint: String, val token: String)

    /** [fallbackUrl]: backup on another HTTPS host (#25); absent in issues before v0.2. */
    data class SlotGrant(val subUrl: String, val title: String?, val expireAt: Long?, val fallbackUrl: String? = null)

    companion object {
        const val SCHEMA_V1 = "shpun-easy-activation/v1"
    }
}

sealed class ActivationResult {
    data class Valid(val payload: ActivationPayload) : ActivationResult()
    data class Invalid(val reason: Reason, val detail: String? = null) : ActivationResult()

    enum class Reason { MALFORMED, UNSUPPORTED_VERSION, UNKNOWN_KEY, BAD_SIGNATURE, EXPIRED }
}
