package online.shpyn.easy.core.activation

import online.shpyn.easy.core.slots.SlotId
import online.shpyn.easy.core.testing.TestApk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ActivationVerifierTest {
    private val key = TestApk.newKeyPair()
    private val verifier = ActivationVerifier(mapOf("test-kid" to key.public))
    private val legacy = ActivationVerifier(mapOf("test-kid" to key.public), allowLegacy = true)

    @Test
    fun `valid envelope is parsed`() {
        val r = verifier.verify(TestApk.envelope(TestApk.payloadJson(), key), nowEpochSec = 2_000)
        val p = (r as ActivationResult.Valid).payload
        assertEquals("bundle-1", p.bundleId)
        assertEquals(1, p.generation)
        assertEquals("https://sub.example.invalid/s/TEST-WIFI", p.slots[SlotId.WIFI]!!.subUrl)
        assertFalse(p.slots.containsKey(SlotId.MOBILE)) // absent = unchanged
        assertTrue(p.offlineFirstConnect)
    }

    @Test
    fun `explicit null slot is legacy only`() {
        val json = TestApk.payloadJson(slots = """{"mobile":null}""")
        malformed(verifier.verify(TestApk.envelope(json, key), 2_000))
        val p = (legacy.verify(TestApk.envelope(json, key), 2_000) as ActivationResult.Valid).payload
        assertTrue(p.slots.containsKey(SlotId.MOBILE))
        assertNull(p.slots[SlotId.MOBILE])
    }

    @Test
    fun `payload without expiry is legacy only`() {
        val json = TestApk.payloadJson(expiresAt = null)
        malformed(verifier.verify(TestApk.envelope(json, key), 2_000))
        assertTrue(legacy.verify(TestApk.envelope(json, key), 2_000) is ActivationResult.Valid)
    }

    @Test
    fun `backup address is parsed per slot (#25)`() {
        val json = TestApk.payloadJson(slots = """{"wifi":{"sub_url":"https://a.example.invalid/t1","fallback_url":"https://b.example.invalid/t1"},""" +
            """"mobile":{"sub_url":"https://a.example.invalid/t2","fallback_url":"https://b.example.invalid/t2"}}""")
        val p = (verifier.verify(TestApk.envelope(json, key), 2_000) as ActivationResult.Valid).payload
        assertEquals("https://b.example.invalid/t1", p.slots[SlotId.WIFI]!!.fallbackUrl)
        assertEquals("https://b.example.invalid/t2", p.slots[SlotId.MOBILE]!!.fallbackUrl)
    }

    @Test
    fun `issue without backup stays valid, bad backup is malformed`() {
        val ok = verifier.verify(TestApk.envelope(TestApk.payloadJson(), key), 2_000) as ActivationResult.Valid
        assertNull(ok.payload.slots[SlotId.WIFI]!!.fallbackUrl)
        for (bad in listOf("\"http://b.example.invalid/t\"", "\"https://a.example.invalid/t\"", "5", "null")) {
            val json = TestApk.payloadJson(slots = """{"wifi":{"sub_url":"https://a.example.invalid/t","fallback_url":$bad}}""")
            malformed(verifier.verify(TestApk.envelope(json, key), 2_000))
        }
    }

    @Test
    fun `tampered payload fails signature`() {
        val r = verifier.verify(TestApk.envelope(TestApk.payloadJson(), key, tamper = true), 2_000)
        assertEquals(ActivationResult.Reason.BAD_SIGNATURE, (r as ActivationResult.Invalid).reason)
    }

    @Test
    fun `other key fails signature, unknown kid rejected`() {
        val other = TestApk.newKeyPair()
        val r1 = verifier.verify(TestApk.envelope(TestApk.payloadJson(), other), 2_000)
        assertEquals(ActivationResult.Reason.BAD_SIGNATURE, (r1 as ActivationResult.Invalid).reason)
        val r2 = verifier.verify(TestApk.envelope(TestApk.payloadJson(), key, kid = "nope"), 2_000)
        assertEquals(ActivationResult.Reason.UNKNOWN_KEY, (r2 as ActivationResult.Invalid).reason)
    }

    @Test
    fun `expired payload rejected`() {
        val r = verifier.verify(TestApk.envelope(TestApk.payloadJson(expiresAt = 1_500), key), 2_000)
        assertEquals(ActivationResult.Reason.EXPIRED, (r as ActivationResult.Invalid).reason)
    }

    @Test
    fun `non-https subscription url rejected`() {
        val json = TestApk.payloadJson(slots = """{"wifi":{"sub_url":"http://plain.example.invalid/x"}}""")
        val r = verifier.verify(TestApk.envelope(json, key), 2_000)
        assertEquals(ActivationResult.Reason.MALFORMED, (r as ActivationResult.Invalid).reason)
    }

    @Test
    fun `garbage is malformed`() {
        val r = verifier.verify("not json".toByteArray(), 2_000)
        assertEquals(ActivationResult.Reason.MALFORMED, (r as ActivationResult.Invalid).reason)
    }

    private fun malformed(r: ActivationResult) =
        assertEquals(ActivationResult.Reason.MALFORMED, (r as ActivationResult.Invalid).reason)

    @Test
    fun `duplicate key in the signed payload is rejected (#9)`() {
        val json = TestApk.payloadJson().replaceFirst("\"bundle_id\":\"bundle-1\",", "\"bundle_id\":\"bundle-1\",\"bundle_id\":\"evil\",")
        malformed(verifier.verify(TestApk.envelope(json, key), 2_000))
    }

    @Test
    fun `duplicate key in the envelope is rejected`() {
        val env = String(TestApk.envelope(TestApk.payloadJson(), key)).replaceFirst("{", "{\"kid\":\"other\",")
        malformed(verifier.verify(env.toByteArray(), 2_000))
    }

    @Test
    fun `bom, trailing data and lenient syntax are rejected`() {
        val env = TestApk.envelope(TestApk.payloadJson(), key)
        malformed(verifier.verify(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + env, 2_000))
        malformed(verifier.verify(env + " {}".toByteArray(), 2_000))
        malformed(verifier.verify(String(env).replace("\"v\":1", "v:1").toByteArray(), 2_000))
    }
}
