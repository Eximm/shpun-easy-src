package online.shpyn.easy.core.activation

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ActivationPolicyTest {
    private fun p(bundle: String, gen: Long, issued: Long) = ActivationPayload(
        payloadId = "$bundle-$gen", bundleId = bundle, generation = gen, issuedAt = issued, expiresAt = null,
        activation = null, slots = emptyMap(), supportTelegram = null, offlineFirstConnect = false,
    )

    private fun applied(state: ActivationState, payload: ActivationPayload): ActivationState =
        (ActivationPolicy.decide(state, payload) as ActivationDecision.Apply).newState

    private val ignored = ActivationDecision.Ignore(ActivationDecision.Reason.ALREADY_ACTIVATED)

    @Test
    fun `clean install applies`() {
        val st = applied(ActivationState.EMPTY, p("b1", 1, 100))
        assertEquals("b1", st.currentBundleId)
        assertEquals(mapOf("b1" to 1L), st.seenBundles)
    }

    @Test
    fun `same apk again does not re-apply`() {
        val st = applied(ActivationState.EMPTY, p("b1", 1, 100))
        assertEquals(ignored, ActivationPolicy.decide(st, p("b1", 1, 100)))
    }

    @Test
    fun `newer generation of the same bundle from an apk is ignored (re-binding goes through the server)`() {
        val st = applied(ActivationState.EMPTY, p("b1", 1, 100))
        assertEquals(ignored, ActivationPolicy.decide(st, p("b1", 2, 200)))
    }

    @Test
    fun `another bundle cannot take over an activated installation, older or newer`() {
        val st = applied(ActivationState.EMPTY, p("b1", 1, 100))
        assertEquals(ignored, ActivationPolicy.decide(st, p("b2", 1, 300)))
        assertEquals(ignored, ActivationPolicy.decide(st, p("b0", 1, 50)))
        assertTrue(st.seenBundles.keys == setOf("b1"))
    }
}
