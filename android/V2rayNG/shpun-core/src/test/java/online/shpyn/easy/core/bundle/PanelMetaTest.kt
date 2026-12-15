package online.shpyn.easy.core.bundle

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import online.shpyn.easy.core.subscription.SubscriptionResponseValidator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.io.File

class PanelMetaTest {
    @Test fun `usage follows the server counters of each mode and clamps the bar`() {
        fun meta(upload: Long, total: Long) = PanelMeta.parse {
            if (it == "subscription-userinfo") "upload=$upload; download=0; total=$total" else null
        }
        for ((used, fraction) in listOf(0L to 0f, 25L to 0.25f, 100L to 1f, 120L to 1f)) {
            val b = BundleSummary.of(meta(900,0), meta(used,100))
            assertEquals(Traffic.Unlimited(900), b.main)
            assertEquals(fraction, (b.mobile as Traffic.Limited).fraction)
        }
    }

    private fun headers(o: JsonObject): (String) -> String? = { name -> o.get(name.lowercase())?.asString }

    private val fixture: JsonObject by lazy {
        JsonParser.parseString(File("../../../tests/contracts/device/panel-metadata.json").readText()).asJsonObject
    }

    @Test
    fun `contract fixture gives one card with the expected values`() {
        val wifi = PanelMeta.parse(headers(fixture.getAsJsonObject("wifi")))
        val mobile = PanelMeta.parse(headers(fixture.getAsJsonObject("mobile")))
        val s = BundleSummary.of(wifi, mobile)
        val exp = fixture.getAsJsonObject("expected")
        assertEquals(exp.get("expiresAt").asLong, s.expiresAt)
        assertEquals(Traffic.Unlimited(3072), s.main)
        val m = exp.getAsJsonObject("mobile")
        assertEquals(Traffic.Limited(m.get("usedBytes").asLong, m.get("totalBytes").asLong, m.get("remainingBytes").asLong), s.mobile)
        assertEquals(m.get("refillAt").asLong, s.refillAt)
        assertEquals("Shpun", s.title)
        assertEquals("example", wifi.providerId)
        assertEquals(true, wifi.hwidActive)
        // Interval of each mode stays its own.
        assertEquals(exp.getAsJsonObject("wifi").get("intervalMinutes").asLong,
            SubscriptionResponseValidator.updateIntervalMinutes(headers(fixture.getAsJsonObject("wifi"))))
        assertEquals(m.get("intervalMinutes").asLong, SubscriptionResponseValidator.updateIntervalMinutes(headers(fixture.getAsJsonObject("mobile"))))
    }

    @Test
    fun `absent total is unknown, not unlimited`() {
        val p = PanelMeta.parse { if (it == "subscription-userinfo") "upload=1; download=2; expire=0" else null }
        assertEquals(Traffic.Unknown, p.traffic)
        assertNull(p.total)
        assertEquals(0L, p.expire)
    }

    @Test
    fun `missing or malformed header keeps the last good value`() {
        val first = PanelMeta.parse { mapOf("subscription-userinfo" to "upload=10; download=20; total=100; expire=1893456000",
            "subscription-refill-date" to "1890777600", "profile-title" to "Shpun")[it] }
        val next = PanelMeta.parse { mapOf("subscription-userinfo" to "upload=15; download=abc; total=", "subscription-refill-date" to "soon")[it] }
        val merged = first.merge(next)
        assertEquals(Traffic.Limited(35, 100, 65), merged.traffic)
        assertEquals(1893456000L, merged.expire)
        assertEquals(1890777600L, merged.refillAt)
        assertEquals("Shpun", merged.title)
    }

    @Test
    fun `remaining never below zero and modes are never summed`() {
        val mobile = PanelMeta(upload = 70, download = 50, total = 100)
        assertEquals(Traffic.Limited(120, 100, 0), mobile.traffic)
        val s = BundleSummary.of(PanelMeta(upload = 5, download = 5, total = 0, expire = 0), mobile)
        assertEquals(Traffic.Unlimited(10), s.main)
        assertNull(s.expiresAt) // neither mode has a term; refill is not a term
    }

    @Test
    fun `texts are decoded as data`() {
        val p = PanelMeta.parse { mapOf("profile-title" to "base64:0J/RgNC40LLQtdGC", "announce" to "<b>Hi</b>\u0007")[it] }
        assertEquals("Привет", p.title)
        assertEquals("<b>Hi</b>", p.announce)
        assertEquals(1893456000L, PanelMeta.parse { if (it == "subscription-userinfo") "expire=1893456000000" else null }.expire)
    }

    @Test
    fun `only the mode on the phone is shown`() {
        val s = BundleSummary.of(null, PanelMeta(upload = 1, download = 1, total = 10, expire = 1893456000))
        assertNull(s.main)
        assertEquals(1893456000L, s.expiresAt)
    }

    @Test
    fun `line breaks from character references, no HTML interpreted`() {
        val p = PanelMeta.parse { if (it == "announce") "Скидка&#10;до 15.12 &lt;b&gt;x&lt;/b&gt; &#x41; &bogus; &#0;" else null }
        assertEquals("Скидка\nдо 15.12 <b>x</b> A &bogus; &#0;", p.announce)
    }

    @Test
    fun `bundle title without the mode name`() {
        assertEquals("Shpun", PanelMeta.bundleTitle("Shpun / Wi-Fi", "Shpun / Mobile"))
        assertEquals("Shpun Премиум", PanelMeta.bundleTitle("Shpun Премиум / Wi-Fi", null))
        assertEquals("Shpun", PanelMeta.bundleTitle("Shpun", "Shpun Mobile"))
        assertEquals("Семейный", PanelMeta.bundleTitle(null, "Семейный · Мобильный"))
        assertNull(PanelMeta.bundleTitle(null, null))
        val s = BundleSummary.of(PanelMeta(title = "Shpun / Wi-Fi", announce = "A"), PanelMeta(title = "Shpun / Mobile", announce = "B"))
        assertEquals("Shpun", s.title)
        assertEquals("A", s.mainAnnounce)
        assertEquals("B", s.mobileAnnounce)
    }
}
