package online.shpyn.easy

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.util.Base64

/**
 * Per-installation device identity (contracts/subscriptions-api.md): a P-256 key in Android Keystore that never
 * leaves it, and an AES key that seals the server's bearer token at rest. A data-clearing reinstall creates a
 * new key, i.e. a new installation with a new code; that is intended.
 */
object EasyDeviceKey {
    private const val STORE = "AndroidKeyStore"
    private const val SIGN_ALIAS = "shpun_easy_device_v1"
    private const val SEAL_ALIAS = "shpun_easy_token_v1"

    private val store: KeyStore get() = KeyStore.getInstance(STORE).apply { load(null) }

    private fun b64(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    @Synchronized
    private fun signingKey(): Pair<PrivateKey, ByteArray> {
        val ks = store
        if (!ks.containsAlias(SIGN_ALIAS)) {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, STORE).apply {
                initialize(
                    KeyGenParameterSpec.Builder(SIGN_ALIAS, KeyProperties.PURPOSE_SIGN)
                        .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                        .setDigests(KeyProperties.DIGEST_SHA256)
                        .build()
                )
            }.generateKeyPair()
        }
        val entry = ks.getEntry(SIGN_ALIAS, null) as KeyStore.PrivateKeyEntry
        return entry.privateKey to entry.certificate.publicKey.encoded // X.509 SubjectPublicKeyInfo (DER)
    }

    /** SPKI DER of the device key, base64url without padding. Creates the key on first use. */
    fun publicKeySpki(): String = b64(signingKey().second)

    /** SHA256withECDSA (DER) over [message], base64url without padding. */
    fun sign(message: ByteArray): String = b64(Signature.getInstance("SHA256withECDSA").run {
        initSign(signingKey().first)
        update(message)
        sign()
    })

    @Synchronized
    private fun sealKey(): SecretKey {
        val ks = store
        if (!ks.containsAlias(SEAL_ALIAS)) {
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).apply {
                init(
                    KeyGenParameterSpec.Builder(SEAL_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build()
                )
            }.generateKey()
        }
        return (ks.getEntry(SEAL_ALIAS, null) as KeyStore.SecretKeyEntry).secretKey
    }

    /** AES-GCM with a Keystore key: "iv.ciphertext" in base64url. */
    fun seal(secret: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, sealKey()) }
        return b64(c.iv) + "." + b64(c.doFinal(secret.toByteArray(Charsets.UTF_8)))
    }

    /** Null when the sealed value cannot be opened (key lost, data restored elsewhere): register again. */
    fun open(sealed: String?): String? = runCatching {
        val (iv, data) = sealed!!.split('.').also { require(it.size == 2) }
        val d = Base64.getUrlDecoder()
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, sealKey(), GCMParameterSpec(128, d.decode(iv))) }
        String(c.doFinal(d.decode(data)), Charsets.UTF_8)
    }.getOrNull()
}
