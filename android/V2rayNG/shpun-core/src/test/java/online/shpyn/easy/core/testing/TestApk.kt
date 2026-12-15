package online.shpyn.easy.core.testing

import online.shpyn.easy.core.activation.ApkSigningBlock
import org.bouncycastle.math.ec.rfc8032.Ed25519
import org.bouncycastle.util.encoders.Base64
import java.io.ByteArrayOutputStream
import java.io.RandomAccessFile
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * TEST STUB — not production. Reference implementation of APK Signing Block injection, used to
 * verify the client reader and as an executable spec for the backend generator (task B-006).
 */
object TestApk {

    fun zipBytes(vararg entries: Pair<String, String>, comment: String? = null): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            for ((name, body) in entries) {
                zos.putNextEntry(ZipEntry(name)); zos.write(body.toByteArray()); zos.closeEntry()
            }
            if (comment != null) zos.setComment(comment)
        }
        return bos.toByteArray()
    }

    /**
     * Adds/replaces [id] -> [value] in the APK Signing Block, creating the block if absent.
     * Keeps all other pairs and fixes the EOCD central-directory offset.
     */
    fun inject(apk: ByteArray, id: Int, value: ByteArray, duplicate: Boolean = false): ByteArray {
        val tmp = File.createTempFile("inject", ".apk")
        try {
            tmp.writeBytes(apk)
            val (cdOffset, eocdOffset, pairs, blockStart) = RandomAccessFile(tmp, "r").use { raf ->
                val cd = ApkSigningBlock.centralDirectoryOffset(raf)
                val eocd = ApkSigningBlock.findEocd(raf)
                val existing = ApkSigningBlock.readPairs(raf)
                val start = if (existing != null) {
                    raf.seek(cd - 24)
                    val b = ByteArray(8); raf.readFully(b)
                    cd - ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).long - 8
                } else cd
                Quad(cd, eocd, (existing ?: emptyMap()).entries.map { it.key to it.value }.toMutableList(), start)
            }
            // duplicate = true appends a second pair with the same id (malformed input for tests).
            if (!duplicate) pairs.removeAll { it.first == id }
            pairs.add(id to value)

            var pairsLen = 0L
            pairs.forEach { pairsLen += 8 + 4 + it.second.size }
            val blockSize = pairsLen + 24 // size field in header/footer excludes the leading size field
            val block = ByteBuffer.allocate((blockSize + 8).toInt()).order(ByteOrder.LITTLE_ENDIAN)
            block.putLong(blockSize)
            for ((k, v) in pairs) { block.putLong(4L + v.size); block.putInt(k); block.put(v) }
            block.putLong(blockSize)
            block.putLong(ApkSigningBlock.MAGIC_LO)
            block.putLong(ApkSigningBlock.MAGIC_HI)

            val head = apk.copyOfRange(0, blockStart.toInt())
            val cdAndEocd = apk.copyOfRange(cdOffset.toInt(), apk.size)
            val newCdOffset = head.size + block.capacity()
            val eocdRel = (eocdOffset - cdOffset).toInt()
            ByteBuffer.wrap(cdAndEocd).order(ByteOrder.LITTLE_ENDIAN).putInt(eocdRel + 16, newCdOffset)
            return head + block.array() + cdAndEocd
        } finally {
            tmp.delete()
        }
    }

    private data class Quad(val cd: Long, val eocd: Long, val pairs: MutableList<Pair<Int, ByteArray>>, val start: Long)

    class KeyPair(val secret: ByteArray, val public: ByteArray)

    fun newKeyPair(): KeyPair {
        val sk = ByteArray(Ed25519.SECRET_KEY_SIZE)
        Ed25519.generatePrivateKey(SecureRandom(), sk)
        val pk = ByteArray(Ed25519.PUBLIC_KEY_SIZE)
        Ed25519.generatePublicKey(sk, 0, pk, 0)
        return KeyPair(sk, pk)
    }

    fun b64url(bytes: ByteArray): String =
        Base64.toBase64String(bytes).replace('+', '-').replace('/', '_').trimEnd('=')

    fun envelope(payloadJson: String, key: KeyPair, kid: String = "test-kid", tamper: Boolean = false): ByteArray {
        val payload = payloadJson.toByteArray()
        val sig = ByteArray(Ed25519.SIGNATURE_SIZE)
        Ed25519.sign(key.secret, 0, payload, 0, payload.size, sig, 0)
        val signedPayload = if (tamper) payloadJson.replace("TEST-WIFI", "EVIL-WIFI").toByteArray() else payload
        return """{"v":1,"alg":"Ed25519","kid":"$kid","payload":"${b64url(signedPayload)}","sig":"${b64url(sig)}"}"""
            .toByteArray()
    }

    fun payloadJson(
        bundle: String = "bundle-1",
        generation: Long = 1,
        issuedAt: Long = 1_000,
        expiresAt: Long? = 10_000,
        slots: String = """{"wifi":{"sub_url":"https://sub.example.invalid/s/TEST-WIFI","title":"Shpun Wi-Fi","expire_at":5000}}""",
    ): String = """
        {"schema":"shpun-easy-activation/v1","payload_id":"p-$bundle-$generation","bundle_id":"$bundle",
         "generation":$generation,"issued_at":$issuedAt${expiresAt?.let { ",\"expires_at\":$it" } ?: ""},
         "slots":$slots,"support":{"telegram":"https://t.me/example_support"},
         "flags":{"offline_first_connect":true}}
    """.trimIndent()
}
