package online.shpyn.easy.core.activation

/**
 * Persisted anti-rollback state. Stored by the app; this class only decides.
 *
 * @param seenBundles bundle_id -> highest generation ever applied for that bundle.
 */
data class ActivationState(
    val currentBundleId: String?,
    val currentIssuedAt: Long,
    val seenBundles: Map<String, Long>,
) {
    companion object {
        val EMPTY = ActivationState(null, 0, emptyMap())
    }
}

sealed class ActivationDecision {
    data class Apply(val newState: ActivationState) : ActivationDecision()
    data class Ignore(val reason: Reason) : ActivationDecision()

    enum class Reason {
        /** This installation was already initialised from an APK; an APK never changes it again (#9). */
        ALREADY_ACTIVATED,
    }
}

/**
 * contracts/activation-payload.md v0.2: the embedded payload initialises **only a clean installation**.
 * Re-import, switching bundles from an APK and rolling URLs back by installing another APK are forbidden;
 * re-binding goes through the authorised server state. Data-clearing reinstall resets local history.
 */
object ActivationPolicy {
    fun decide(state: ActivationState, payload: ActivationPayload): ActivationDecision {
        if (state.currentBundleId != null || state.seenBundles.isNotEmpty()) {
            return ActivationDecision.Ignore(ActivationDecision.Reason.ALREADY_ACTIVATED)
        }
        return ActivationDecision.Apply(
            ActivationState(
                currentBundleId = payload.bundleId,
                currentIssuedAt = payload.issuedAt,
                seenBundles = mapOf(payload.bundleId to payload.generation),
            )
        )
    }
}
