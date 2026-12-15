package online.shpyn.easy.core.subscription

import online.shpyn.easy.core.subscription.SubscriptionResponseValidator.Rejection
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.util.Base64

class SubscriptionResponseValidatorTest {
    private fun headers(vararg kv: Pair<String, String>): (String) -> String? {
        val m = kv.associate { it.first.lowercase() to it.second }
        return { m[it.lowercase()] }
    }

    private fun b64(vararg lines: String) = Base64.getEncoder().encodeToString(lines.joinToString("\n").toByteArray())

    private val good = "vless://u@1.2.3.4:443?type=tcp&security=reality#A"
    private val placeholder = "vless://u@0.0.0.0:1?type=tcp&security=none#TEST"

    @Test
    fun `hwid not supported header rejects even with a usable body (Mi 9, tests contracts hwid-not-supported)`() {
        assertEquals(Rejection.HWID_NOT_SUPPORTED, SubscriptionResponseValidator.check(headers("X-HWID-Not-Supported" to "true"), b64(good)))
    }

    @Test
    fun `device limit headers reject`() {
        assertEquals(Rejection.DEVICE_LIMIT, SubscriptionResponseValidator.check(headers("x-hwid-max-devices-reached" to "true"), b64(good)))
        assertEquals(Rejection.DEVICE_LIMIT, SubscriptionResponseValidator.check(headers("x-hwid-limit" to "TRUE"), b64(good)))
    }

    @Test
    fun `false header values do not reject`() {
        assertNull(SubscriptionResponseValidator.check(headers("x-hwid-not-supported" to "false", "x-hwid-limit" to "0"), b64(good)))
    }

    @Test
    fun `placeholder-only profiles are a service response (no headers)`() {
        assertEquals(Rejection.SERVICE_PROFILE, SubscriptionResponseValidator.check(headers(), b64(placeholder, placeholder)))
        assertEquals(Rejection.SERVICE_PROFILE, SubscriptionResponseValidator.check(headers(), placeholder))
    }

    @Test
    fun `one real server among placeholders is accepted`() {
        assertNull(SubscriptionResponseValidator.check(headers(), b64(placeholder, good)))
    }

    @Test
    fun `xray json with placeholder addresses only is rejected, real one accepted`() {
        val bad = """{"outbounds":[{"protocol":"vless","settings":{"vnext":[{"address":"0.0.0.0","port":1}]}}]}"""
        val ok = """[{"outbounds":[{"protocol":"vless","settings":{"vnext":[{"address":"edge.example","port":443}]}},{"protocol":"freedom"}]}]"""
        assertEquals(Rejection.SERVICE_PROFILE, SubscriptionResponseValidator.check(headers(), bad))
        assertNull(SubscriptionResponseValidator.check(headers(), ok))
    }

    @Test
    fun `vmess and hysteria2 hosts are read`() {
        val vmess = "vmess://" + Base64.getEncoder().encodeToString("""{"add":"0.0.0.0","port":"1"}""".toByteArray())
        assertEquals(listOf("0.0.0.0", "h.example"), SubscriptionResponseValidator.serverHosts(b64(vmess, "hysteria2://p@h.example:8443?sni=x#n")))
    }

    @Test
    fun `body without profiles is left to the parser`() {
        assertNull(SubscriptionResponseValidator.check(headers(), "not a subscription"))
    }

    @Test
    fun `update interval in hours`() {
        assertEquals(60L, SubscriptionResponseValidator.updateIntervalMinutes(headers("profile-update-interval" to "1")))
        assertEquals(360L, SubscriptionResponseValidator.updateIntervalMinutes(headers("Profile-Update-Interval" to " 6 ")))
        assertNull(SubscriptionResponseValidator.updateIntervalMinutes(headers("profile-update-interval" to "0")))
        assertNull(SubscriptionResponseValidator.updateIntervalMinutes(headers("profile-update-interval" to "x")))
        assertNull(SubscriptionResponseValidator.updateIntervalMinutes(headers()))
    }
}
