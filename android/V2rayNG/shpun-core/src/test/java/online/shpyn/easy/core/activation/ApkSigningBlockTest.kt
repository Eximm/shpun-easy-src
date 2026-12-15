package online.shpyn.easy.core.activation

import online.shpyn.easy.core.testing.TestApk
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.File
import java.util.zip.ZipFile

class ApkSigningBlockTest {

    private fun tmp(bytes: ByteArray) = File.createTempFile("shpun-test", ".apk").apply { writeBytes(bytes); deleteOnExit() }

    @Test
    fun `plain zip has no signing block`() {
        val f = tmp(TestApk.zipBytes("a.txt" to "hello"))
        assertNull(ApkSigningBlock.readValue(f))
    }

    @Test
    fun `injected value is read back and zip stays readable`() {
        val value = "payload-bytes".toByteArray()
        val apk = TestApk.inject(TestApk.zipBytes("a.txt" to "hello", "b.txt" to "world"), ApkSigningBlock.SHPUN_ACTIVATION_ID, value)
        val f = tmp(apk)
        assertArrayEquals(value, ApkSigningBlock.readValue(f))
        ZipFile(f).use { z -> assertEquals("world", z.getInputStream(z.getEntry("b.txt")).readBytes().decodeToString()) }
    }

    @Test
    fun `works with zip comment and keeps foreign pairs`() {
        var apk = TestApk.zipBytes("a.txt" to "x", comment = "some comment")
        apk = TestApk.inject(apk, 0x7109871a, ByteArray(100) { 7 }) // looks like a v2 signature pair
        apk = TestApk.inject(apk, ApkSigningBlock.SHPUN_ACTIVATION_ID, "v1".toByteArray())
        apk = TestApk.inject(apk, ApkSigningBlock.SHPUN_ACTIVATION_ID, "v2".toByteArray()) // replace
        val pairs = java.io.RandomAccessFile(tmp(apk), "r").use { ApkSigningBlock.readPairs(it) }!!
        assertEquals(2, pairs.size)
        assertArrayEquals("v2".toByteArray(), pairs[ApkSigningBlock.SHPUN_ACTIVATION_ID])
        assertEquals(100, pairs[0x7109871a]!!.size)
    }

    @Test
    fun `second shpun pair is rejected, not last-wins`() {
        var apk = TestApk.inject(TestApk.zipBytes("a" to "b"), ApkSigningBlock.SHPUN_ACTIVATION_ID, "first".toByteArray())
        apk = TestApk.inject(apk, ApkSigningBlock.SHPUN_ACTIVATION_ID, "second".toByteArray(), duplicate = true)
        val f = File.createTempFile("shpun-test", ".apk").apply { writeBytes(apk); deleteOnExit() }
        assertThrows<ApkSigningBlock.FormatException> { ApkSigningBlock.readValue(f) }
    }

    @Test
    fun `oversized shpun value is rejected`() {
        val apk = TestApk.inject(TestApk.zipBytes("a" to "b"), ApkSigningBlock.SHPUN_ACTIVATION_ID, ByteArray(ApkSigningBlock.MAX_PAYLOAD_SIZE + 1))
        assertThrows<ApkSigningBlock.FormatException> { ApkSigningBlock.readValue(tmp(apk)) }
    }

    @Test
    fun `garbage file is a format error, not a crash`() {
        assertThrows<ApkSigningBlock.FormatException> { ApkSigningBlock.readValue(tmp(ByteArray(10))) }
        assertThrows<ApkSigningBlock.FormatException> { ApkSigningBlock.readValue(tmp(ByteArray(4000) { 1 })) }
    }

    /**
     * Manual end-to-end check against a real signed APK (run with SHPUN_TEST_APK=<path>):
     * writes <path>.shpe.apk with an injected payload; then verify it with `apksigner verify -v`.
     */
    @Test
    fun `inject into real signed apk when SHPUN_TEST_APK is set`() {
        val path = System.getenv("SHPUN_TEST_APK")
        assumeTrue(!path.isNullOrBlank())
        val src = File(path!!)
        // SHPUN_TEST_ENVELOPE=<envelope.json> injects a contract test vector instead of a random one.
        val env = System.getenv("SHPUN_TEST_ENVELOPE")?.takeIf { it.isNotBlank() }?.let { File(it).readBytes() }
            ?: TestApk.envelope(TestApk.payloadJson(), TestApk.newKeyPair())
        val out = File(src.path + ".shpe.apk")
        out.writeBytes(TestApk.inject(src.readBytes(), ApkSigningBlock.SHPUN_ACTIVATION_ID, env))
        assertArrayEquals(env, ApkSigningBlock.readValue(out))
        println("SHPE injected: ${out.absolutePath}")
    }
}
