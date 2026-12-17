package online.shpyn.easy.core.account

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OwnerAuthTest {
    private val origin = "https://localhost:18443"
    private val req = OwnerAuth.newRequest()
    private val code = "C".repeat(43)

    @Test
    fun `request has 32-byte state and verifier and the RFC 7636 challenge`() {
        assertTrue(OwnerAuth.isToken(req.state) && OwnerAuth.isToken(req.verifier))
        assertNotEquals(req.state, req.verifier)
        // RFC 7636 appendix B
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", OwnerAuth.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
        val url = req.authorizeUrl(origin)
        assertTrue(url.startsWith("$origin/easy/authorize?client_id=shpun-easy&redirect_uri=https%3A%2F%2Flocalhost%3A18443%2Feasy%2Fcallback"))
        assertTrue(url.contains("code_challenge_method=S256") && url.contains("state=${req.state}"))
    }

    @Test
    fun `code, denial and invalid callbacks`() {
        val cb = "$origin/easy/callback"
        assertEquals(CallbackResult.Code(code), OwnerAuth.parseCallback(origin, "$cb?state=${req.state}&code=$code", req))
        assertEquals(CallbackResult.Denied, OwnerAuth.parseCallback(origin, "$cb?state=${req.state}&error=access_denied", req))
        listOf(
            "$cb?state=${OwnerAuth.newRequest().state}&code=$code", // wrong state
            "$cb?code=$code", // no state
            "$cb?state=${req.state}&code=short",
            "$cb?state=${req.state}&code=$code&error=access_denied",
            "$cb?state=${req.state}&state=${req.state}&code=$code", // duplicate parameter
            "$cb?state=${req.state}&error=server_error",
            "https://evil.example/easy/callback?state=${req.state}&code=$code",
            "https://localhost:18444/easy/callback?state=${req.state}&code=$code",
            "http://localhost:18443/easy/callback?state=${req.state}&code=$code",
            "$origin/easy/callback/x?state=${req.state}&code=$code",
            "$cb?state=${req.state}&code=$code#frag",
            "online.shpyn.easy:/auth?state=${req.state}&code=$code",
            "not a uri ::", null,
        ).forEach { assertEquals(CallbackResult.Invalid, OwnerAuth.parseCallback(origin, it, req), it) }
        assertEquals(CallbackResult.Invalid, OwnerAuth.parseCallback(origin, "$cb?state=${req.state}&code=$code", null)) // spent
    }

    @Test
    fun `token grant`() {
        val s = "S".repeat(43)
        assertEquals(TokenGrant(s, 604800), OwnerAuth.parseGrant("""{"session":"$s","expiresIn":604800}"""))
        assertEquals(TokenGrant(s, 31536000), OwnerAuth.parseGrant("""{"session":"$s","expiresIn":31536000}"""))
        assertNull(OwnerAuth.parseGrant("""{"session":"$s","expiresIn":31536001}"""))
        assertNull(OwnerAuth.parseGrant("""{"session":"$s","expiresIn":0}"""))
        assertNull(OwnerAuth.parseGrant("""{"session":"short","expiresIn":60}"""))
        assertNull(OwnerAuth.parseGrant("""{"session":"$s"}"""))
        assertNull(OwnerAuth.parseGrant("oops"))
    }

    @Test
    fun `flex list, names and versions`() {
        val list = FlexSubscription.parseList("""{"items":[
          {"usi":1,"title":"Flex Standard","status":"active","expireAt":"2027-01-01","displayName":null,"nameVersion":1},
          {"usi":3,"title":"Flex Family","status":"active","expireAt":null,"displayName":"  Мамин телефон ","nameVersion":4},
          {"usi":3,"title":"dup","status":"active","displayName":null,"nameVersion":1},
          {"usi":"5","title":"bad","nameVersion":1},
          {"usi":6,"title":"no version"}
        ]}""")!!
        assertEquals(listOf(1L, 3L), list.map { it.usi })
        assertNull(list[0].displayName)
        assertEquals("Мамин телефон", list[1].displayName)
        assertNull(list[1].expireAt)
        assertEquals(4L, list[1].nameVersion)
        assertEquals("Дача" to 5L, FlexSubscription.parseName("""{"displayName":"Дача","nameVersion":5}"""))
        assertEquals(null to 6L, FlexSubscription.parseName("""{"displayName":null,"nameVersion":6}"""))
    }

    @Test
    fun `display name rules`() {
        assertEquals(null, DisplayName.normalize("   ").getOrThrow())
        assertEquals("Дача", DisplayName.normalize(" Дача ").getOrThrow())
        assertEquals(40, DisplayName.normalize("😀".repeat(40)).getOrThrow()!!.codePointCount(0, 80)) // code points, not chars
        assertTrue(DisplayName.normalize("я".repeat(41)).isFailure)
    }

    @Test
    fun `devices keep duplicates, unknown limit and partial`() {
        val d = DeviceList.parse("""{"devices":[{"model":"Xiaomi Mi 9","platform":"Android"},{"model":"Xiaomi Mi 9","platform":"Android"},{"model":null,"platform":"iOS"}],"limit":3,"partial":false}""")!!
        assertEquals(3, d.devices.size)
        assertEquals(3, d.limit)
        assertFalse(d.partial)
        val e = DeviceList.parse("""{"devices":[],"limit":null,"partial":true}""")!!
        assertTrue(e.devices.isEmpty() && e.limit == null && e.partial)
        assertTrue(DeviceList.parse("""{"devices":[]}""")!!.partial) // missing flag: not claimed complete
        assertNull(DeviceList.parse("""{"limit":3}"""))
    }

    @Test
    fun `forecast amount has at most two decimals`() {
        assertEquals(Forecast.Unknown, Forecast.parse("""{"scope":"account","status":"top_up","amount":149.905,"currency":"RUB","date":"2026-12-20"}"""))
        assertTrue(Forecast.parse("""{"scope":"account","status":"top_up","amount":149.90,"currency":"RUB","date":"2026-12-20"}""") is Forecast.TopUp)
    }

    @Test
    fun `notification categories`() {
        assertEquals(NotificationPrefs(false, true), NotificationPrefs.parse("""{"categories":{"news":false,"renewal":true}}"""))
        assertNull(NotificationPrefs.parse("""{"categories":{"news":false}}"""))
    }
}
