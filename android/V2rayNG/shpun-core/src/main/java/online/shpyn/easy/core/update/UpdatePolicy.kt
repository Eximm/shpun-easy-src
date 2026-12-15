package online.shpyn.easy.core.update

import online.shpyn.easy.core.activation.ActivationVerifier
import org.bouncycastle.math.ec.rfc8032.Ed25519
import java.net.URI
import java.security.MessageDigest

data class Release(
    val sequence: Long, val version: Long, val name: String, val url: String, val size: Long,
    val sha256: String, val expires: Long, val halted: Boolean, val minSdk: Long, val digest: String,
) {
    fun available(installed: Long, sdk: Int) = !halted && version > installed && minSdk <= sdk
}

object UpdatePolicy {
    fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    // The update public keys are independent of the personalised APK keys.
    fun verify(bytes: ByteArray, keys: Map<String, ByteArray>, origin: String, certificate: String,
               now: Long, last: Long, lastDigest: String): Release? = runCatching {
        require(bytes.size in 1..65536)
        val env = requireNotNull(ActivationVerifier.parseObject(bytes))
        require(env.get("v").toString() == "1" && env.get("alg").asString == "Ed25519")
        val key = keys.getValue(env.get("kid").asString)
        val raw = requireNotNull(ActivationVerifier.b64url(env.get("payload").asString))
        val sig = requireNotNull(ActivationVerifier.b64url(env.get("sig").asString))
        require(key.size == 32 && sig.size == 64 && Ed25519.verify(sig,0,key,0,raw,0,raw.size))
        val doc = requireNotNull(ActivationVerifier.parseObject(raw))
        fun text(k: String) = doc.getAsJsonPrimitive(k).also { require(it.isString) }.asString
        fun num(k: String) = doc.get(k).toString().toLong().also { require(it > 0) }
        require(text("schema") == "shpun-easy-update/v1" && text("package") == "online.shpyn.easy")
        // The cabinet and the first public channel both use the universal APK.
        require(text("channel") == "stable" && text("abi") == "universal")
        require(text("certificateSha256") == certificate && certificate.matches(Regex("[a-f0-9]{64}")))
        val hash = text("sha256")
        require(hash.matches(Regex("[a-f0-9]{64}")))
        val url = text("url")
        require(URI(origin).let { it.scheme == "https" && it.host != null && it.userInfo == null && it.rawPath == "" && it.rawQuery == null && it.rawFragment == null })
        require(url == "$origin/updates/$hash.apk")
        val seq = num("sequence")
        val digest = hex(MessageDigest.getInstance("SHA-256").digest(raw))
        require(seq > last || seq == last && lastDigest == digest)
        val version = num("versionCode")
        require(num("minSupportedVersion") <= version && version <= Int.MAX_VALUE)
        val size = num("size")
        require(size <= 512L * 1024 * 1024 && num("expiresAt") > now)
        val halted = doc.getAsJsonPrimitive("halted").also { require(it.isBoolean) }.asBoolean
        Release(seq,version,text("versionName"),url,size,hash,num("expiresAt"),halted,num("minSdk"),digest)
    }.getOrNull()
}
