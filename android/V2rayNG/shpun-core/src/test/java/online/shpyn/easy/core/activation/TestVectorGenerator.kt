package online.shpyn.easy.core.activation

import online.shpyn.easy.core.testing.TestApk
import org.bouncycastle.math.ec.rfc8032.Ed25519
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.security.MessageDigest

/**
 * TEST STUB — not production. Writes the published TEST key and contract test vectors to
 * `$SHPUN_GEN_VECTORS` (normally tests/contracts/activation). Deterministic: the key seed is
 * SHA-256 of a fixed public string, so it is intentionally NOT secret.
 */
class TestVectorGenerator {
    companion object {
        const val TEST_KID = "test-2026-12"
        private const val SEED_TEXT = "shpun-easy TEST activation key - never use in production"

        fun testKey(): TestApk.KeyPair {
            val sk = MessageDigest.getInstance("SHA-256").digest(SEED_TEXT.toByteArray())
            val pk = ByteArray(Ed25519.PUBLIC_KEY_SIZE)
            Ed25519.generatePublicKey(sk, 0, pk, 0)
            return TestApk.KeyPair(sk, pk)
        }

        fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    }

    @Test
    fun `test key verifies its own vectors`() {
        val key = testKey()
        val v = ActivationVerifier(mapOf(TEST_KID to key.public))
        val r = v.verify(TestApk.envelope(TestApk.payloadJson(), key, kid = TEST_KID), 2_000)
        assertTrue(r is ActivationResult.Valid)
    }

    /** Backend's own issue (contracts #25, chatgpt/easy-device-stage) must pass the strict release parser. */
    @Test
    fun `backend valid-dual fixture verifies with both backups`() {
        val env = File("../../../tests/contracts/activation/valid-dual.envelope.json")
        assumeTrue(env.isFile)
        val v = ActivationVerifier(mapOf(TEST_KID to testKey().public))
        val p = (v.verify(env.readBytes(), 1_800_000_000) as ActivationResult.Valid).payload
        for (slot in online.shpyn.easy.core.slots.SlotId.entries) {
            val g = p.slots[slot]!!
            assertTrue(g.subUrl.startsWith("https://") && g.fallbackUrl!!.startsWith("https://") && g.fallbackUrl != g.subUrl)
        }
        assertTrue(p.offlineFirstConnect)
    }

    @Test
    fun `generate vectors when SHPUN_GEN_VECTORS is set`() {
        val dir = System.getenv("SHPUN_GEN_VECTORS")
        assumeTrue(!dir.isNullOrBlank())
        val out = File(dir!!).apply { mkdirs() }
        val key = testKey()
        File(out, "test-key.txt").writeText(
            "# TEST ONLY. Published on purpose. Ed25519, raw 32-byte keys, hex.\n" +
                "kid=$TEST_KID\nseed_sha256_of=$SEED_TEXT\nsecret=${hex(key.secret)}\npublic=${hex(key.public)}\n"
        )
        val both = """{"wifi":{"sub_url":"https://sub.example.invalid/s/TEST-WIFI","title":"Shpun Wi-Fi","expire_at":1798761600},""" +
            """"mobile":{"sub_url":"https://sub.example.invalid/s/TEST-MOBILE","title":"Shpun Mobile","expire_at":1798761600}}"""
        fun write(name: String, json: String, tamper: Boolean = false) {
            File(out, "$name.payload.json").writeText(json + "\n")
            File(out, "$name.envelope.json").writeBytes(TestApk.envelope(json, key, kid = TEST_KID, tamper = tamper))
        }
        write("valid-both-gen1", TestApk.payloadJson(bundle = "test-bundle-1", generation = 1, issuedAt = 1765584000, slots = both))
        write("valid-wifi-gen2", TestApk.payloadJson(bundle = "test-bundle-1", generation = 2, issuedAt = 1765670400))
        write("remove-mobile-gen3", TestApk.payloadJson(bundle = "test-bundle-1", generation = 3, issuedAt = 1765756800, slots = """{"mobile":null}"""))
        write("tampered", TestApk.payloadJson(bundle = "test-bundle-1", generation = 4, issuedAt = 1765843200), tamper = true)
        write("expired", TestApk.payloadJson(bundle = "test-bundle-1", generation = 5, issuedAt = 1765843200, expiresAt = 1700000000))
    }
}
