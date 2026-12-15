package online.shpyn.easy.core.activation

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Reads ID-value pairs from the APK Signing Block (the block between the ZIP entries and the
 * central directory used by APK Signature Schemes v2/v3).
 *
 * Shpun Easy stores its activation payload there under [SHPUN_ACTIVATION_ID] so that a server can
 * personalise an already-signed APK without re-signing it (see docs/decisions/ADR-0002).
 * The block is not covered by the v2/v3 signature, therefore everything read here is untrusted
 * until [ActivationVerifier] checks the Ed25519 signature inside the payload.
 */
object ApkSigningBlock {
    /** "SHPE" — Shpun Easy activation payload. */
    const val SHPUN_ACTIVATION_ID: Int = 0x53485045

    internal const val MAGIC_LO = 0x20676953204b5041L // "APK Sig "
    internal const val MAGIC_HI = 0x3234206b636f6c42L // "Block 42"
    private const val EOCD_SIG = 0x06054b50
    private const val EOCD_MIN_SIZE = 22
    private const val MAX_COMMENT = 0xFFFF
    private const val MAX_BLOCK_SIZE = 32L * 1024 * 1024

    /** Max accepted size of the Shpun payload value. */
    const val MAX_PAYLOAD_SIZE = 64 * 1024

    class FormatException(message: String) : Exception(message)

    /** Returns the value stored under [id], or null when the APK has no signing block or no such pair. */
    fun readValue(apk: File, id: Int = SHPUN_ACTIVATION_ID): ByteArray? =
        RandomAccessFile(apk, "r").use { raf -> readPairs(raf)?.get(id) }

    /**
     * Returns all ID-value pairs, or null when there is no APK Signing Block.
     * @throws FormatException when a block exists but is malformed.
     */
    fun readPairs(raf: RandomAccessFile): Map<Int, ByteArray>? {
        val cdOffset = centralDirectoryOffset(raf)
        if (cdOffset < 32) return null
        val footer = read(raf, cdOffset - 24, 24)
        val sizeInFooter = footer.long
        val lo = footer.long
        val hi = footer.long
        if (lo != MAGIC_LO || hi != MAGIC_HI) return null
        if (sizeInFooter < 24 || sizeInFooter > MAX_BLOCK_SIZE) throw FormatException("bad block size $sizeInFooter")
        val blockStart = cdOffset - sizeInFooter - 8
        if (blockStart < 0) throw FormatException("block start before file start")
        val sizeInHeader = read(raf, blockStart, 8).long
        if (sizeInHeader != sizeInFooter) throw FormatException("header/footer size mismatch")

        val pairsLen = (sizeInFooter - 24).toInt()
        val pairs = read(raf, blockStart + 8, pairsLen)
        val result = LinkedHashMap<Int, ByteArray>()
        while (pairs.hasRemaining()) {
            if (pairs.remaining() < 8) throw FormatException("truncated pair length")
            val len = pairs.long
            if (len < 4 || len > pairs.remaining()) throw FormatException("bad pair length $len")
            val id = pairs.int
            val valueLen = (len - 4).toInt()
            if (id == SHPUN_ACTIVATION_ID && valueLen > MAX_PAYLOAD_SIZE) {
                throw FormatException("shpun payload too large: $valueLen")
            }
            val value = ByteArray(valueLen)
            pairs.get(value)
            // Contract: exactly one SHPE pair. A second one is an attack or a broken packer, never "last wins" (#9).
            if (id == SHPUN_ACTIVATION_ID && result.containsKey(id)) throw FormatException("duplicate shpun pair")
            result[id] = value
        }
        return result
    }

    /** Offset of the ZIP central directory, taken from the End Of Central Directory record. */
    internal fun centralDirectoryOffset(raf: RandomAccessFile): Long {
        val eocd = findEocd(raf)
        return read(raf, eocd + 16, 4).int.toLong() and 0xFFFFFFFFL
    }

    internal fun findEocd(raf: RandomAccessFile): Long {
        val fileSize = raf.length()
        if (fileSize < EOCD_MIN_SIZE) throw FormatException("file too small")
        val maxBack = minOf(fileSize, (EOCD_MIN_SIZE + MAX_COMMENT).toLong()).toInt()
        val tail = read(raf, fileSize - maxBack, maxBack)
        for (i in maxBack - EOCD_MIN_SIZE downTo 0) {
            if (tail.getInt(i) == EOCD_SIG) {
                val commentLen = tail.getShort(i + 20).toInt() and 0xFFFF
                if (i + EOCD_MIN_SIZE + commentLen == maxBack) return fileSize - maxBack + i
            }
        }
        throw FormatException("EOCD not found")
    }

    private fun read(raf: RandomAccessFile, offset: Long, len: Int): ByteBuffer {
        val bytes = ByteArray(len)
        raf.seek(offset)
        raf.readFully(bytes)
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    }
}
