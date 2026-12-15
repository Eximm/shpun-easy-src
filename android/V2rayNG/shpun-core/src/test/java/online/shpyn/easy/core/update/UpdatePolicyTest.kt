package online.shpyn.easy.core.update

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.*
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64

class UpdatePolicyTest {
    private val keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    private val cert = "a".repeat(64)
    private val origin = "https://example.invalid"
    private val doc = """{"schema":"shpun-easy-update/v1","package":"online.shpyn.easy","channel":"stable","abi":"universal","sha256":"$cert","certificateSha256":"$cert","url":"$origin/updates/$cert.apk","sequence":9,"versionCode":300,"minSupportedVersion":1,"expiresAt":500,"size":120,"minSdk":24,"halted":false,"versionName":"test"}"""
    private fun read(text: String = doc, last: Long = 0, hash: String = "", tamper: Boolean = false): Release? {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val signer = Signature.getInstance("Ed25519")
        signer.initSign(keys.private)
        signer.update(text.toByteArray())
        val payload = encoder.encodeToString((if (tamper) "$text " else text).toByteArray())
        val sig = encoder.encodeToString(signer.sign())
        val body = """{"v":1,"alg":"Ed25519","kid":"test","payload":"$payload","sig":"$sig"}"""
        return UpdatePolicy.verify(body.toByteArray(),mapOf("test" to keys.public.encoded.takeLast(32).toByteArray()),origin,cert,400,last,hash)
    }
    @Test fun rollbackAndHalt() {
        val valid = read()!!
        assertTrue(valid.available(200,34))
        assertFalse(valid.available(300,34))
        assertFalse(valid.available(200,23))
        assertEquals(valid,read(last=9,hash=valid.digest))
        assertNull(read(last=10))
        assertNull(read(last=9,hash="changed"))
        assertFalse(read(doc.replace("false","true"))!!.available(200,34))
    }
    @Test fun rejectWrongTargets() {
        assertNull(read(tamper=true))
        for (bad in listOf(doc.replace(origin,"https://other.invalid"),doc.replace("500","400"),
            doc.replace("stable","beta"),doc.replace("universal","x86"),doc.replace("online.shpyn.easy","other"),
            doc.replace("certificateSha256\":\"a","certificateSha256\":\"b"),doc.replace("120","999999999"),
            doc.replace("\"size\":120","\"size\":120,\"size\":1"))) assertNull(read(bad))
    }
}
