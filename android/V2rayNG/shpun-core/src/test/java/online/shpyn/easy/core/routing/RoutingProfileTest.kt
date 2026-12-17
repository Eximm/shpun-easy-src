package online.shpyn.easy.core.routing

import online.shpyn.easy.core.routing.RoutingProfile.Outbound
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Base64

class RoutingProfileTest {
    private val ru = """
        {"Name":"Shpun","GlobalProxy":"true","LastUpdated":"1797430558","RouteOrder":"block-proxy-direct",
         "RemoteDNSType":"DoH","RemoteDNSDomain":"https://8.8.8.8/dns-query","RemoteDNSIP":"8.8.8.8",
         "DomesticDNSType":"DoU","DomesticDNSDomain":"","DomesticDNSIP":"77.88.8.8",
         "Geoipurl":"https://cdn.example.test/geoip.dat","Geositeurl":"https://cdn.example.test/geosite.dat",
         "DnsHosts":{"lknpd.nalog.ru":"213.24.64.181","bad host":"1.2.3.4","x.ru":"not-ip"},
         "DirectSites":["geosite:private","geosite:category-ru","gosuslugi.ru"],
         "DirectIp":["geoip:private","geoip:direct","5.255.255.0/24"],
         "ProxySites":["geosite:youtube","geosite:telegram"],"ProxyIp":[],
         "BlockSites":["geosite:category-ads"],"BlockIp":[],
         "DomainStrategy":"IPIfNonMatch","FakeDNS":"false"}
    """.trimIndent()

    private fun b64(s: String) = Base64.getEncoder().encodeToString(s.toByteArray())
    private fun profile() = (RoutingProfiles.fromLink("happ://routing/onadd/" + b64(ru)) as RoutingSignal.Profile).profile

    @Test
    fun `profile from the routing header is read field by field`() {
        val signal = RoutingProfiles.fromResponse({ if (it == "routing") "happ://routing/onadd/" + b64(ru) else null }, "vless://a@1.2.3.4:443#A")
        val p = (signal as RoutingSignal.Profile).profile
        assertTrue(p.globalProxy)
        assertEquals("IPIfNonMatch", p.domainStrategy)
        assertEquals("https://8.8.8.8/dns-query", p.remoteDns)
        assertEquals("77.88.8.8", p.domesticDns)
        assertEquals(mapOf("lknpd.nalog.ru" to "213.24.64.181"), p.dnsHosts)
        assertEquals("https://cdn.example.test/geoip.dat", p.geoipUrl)
        assertEquals(1797430558L, p.lastUpdated)
        assertEquals(listOf(Outbound.BLOCK, Outbound.PROXY, Outbound.DIRECT), p.order)
        assertTrue(p.needsGeoIp && p.needsGeoSite)
    }

    @Test
    fun `profile line is found in a plain and in a base64 body`() {
        val lines = "vless://a@1.2.3.4:443#A\nhapp://routing/add/" + b64(ru)
        assertTrue(RoutingProfiles.fromResponse({ null }, lines) is RoutingSignal.Profile)
        assertTrue(RoutingProfiles.fromResponse({ null }, b64(lines)) is RoutingSignal.Profile)
    }

    @Test
    fun `no link, off and broken links are told apart`() {
        assertEquals(RoutingSignal.Absent, RoutingProfiles.fromResponse({ null }, "vless://a@1.2.3.4:443#A"))
        assertEquals(RoutingSignal.Off, RoutingProfiles.fromResponse({ "happ://routing/off" }, ""))
        assertTrue(RoutingProfiles.fromLink("happ://routing/onadd/%%%") is RoutingSignal.Invalid)
        assertTrue(RoutingProfiles.fromLink("happ://routing/onadd/" + b64("[1,2]")) is RoutingSignal.Invalid)
        assertTrue(RoutingProfiles.fromLink("happ://routing/delete/x") is RoutingSignal.Invalid)
    }

    @Test
    fun `geo files only over https, unknown strategy and order fall back to defaults`() {
        val p = RoutingProfiles.parse("""{"Geoipurl":"http://x.test/geoip.dat","Geositeurl":"file:///sdcard/g.dat","DomainStrategy":"Weird","RouteOrder":"weird","GlobalProxy":false}""")!!
        assertEquals(null, p.geoipUrl)
        assertEquals(null, p.geositeUrl)
        assertEquals("AsIs", p.domainStrategy)
        assertEquals(listOf(Outbound.BLOCK, Outbound.PROXY, Outbound.DIRECT), p.order)
        assertFalse(p.globalProxy)
    }

    @Test
    fun `partial route order - block stays first unless named, then the named groups, then the rest`() {
        fun order(v: String?) = RoutingProfiles.order(v)
        assertEquals(listOf(Outbound.BLOCK, Outbound.DIRECT, Outbound.PROXY), order("direct"))
        assertEquals(listOf(Outbound.BLOCK, Outbound.DIRECT, Outbound.PROXY), order("direct-direct-proxy"))
        assertEquals(listOf(Outbound.DIRECT, Outbound.BLOCK, Outbound.PROXY), order("direct-block"))
        assertEquals(listOf(Outbound.PROXY, Outbound.DIRECT, Outbound.BLOCK), order("proxy-direct-block"))
        assertEquals(listOf(Outbound.BLOCK, Outbound.PROXY, Outbound.DIRECT), order(null))
        assertEquals(listOf(Outbound.BLOCK, Outbound.PROXY, Outbound.DIRECT), order(""))
    }

    @Test
    fun `panel profile with RouteOrder direct - direct wins where direct and proxy rules overlap`() {
        // Shape of the panel's Wi-Fi profile (#42, 2026-12-17): GlobalProxy, order "direct", RU direct, 3 direct IP, 2 proxy IP.
        val p = RoutingProfiles.parse("""
            {"Name":"Shpun Wi-Fi","GlobalProxy":"true","RouteOrder":"direct","DomainStrategy":"IPIfNonMatch",
             "Geoipurl":"https://cdn.example.test/geoip.dat","Geositeurl":"https://cdn.example.test/geosite.dat",
             "DirectSites":["geosite:category-ru","gosuslugi.ru"],"DirectIp":["geoip:ru","192.0.2.0/24","198.51.100.7"],
             "ProxySites":[],"ProxyIp":["192.0.2.10","203.0.113.0/24"],"BlockSites":[],"BlockIp":[]}
        """.trimIndent())!!
        assertEquals(listOf(Outbound.BLOCK, Outbound.DIRECT, Outbound.PROXY), p.order)
        val rules = RoutingRules.of(p, hasGeoIp = true, hasGeoSite = true)
        // LAN, then direct sites, direct ip, then proxy ip; nothing sends the rest direct.
        assertEquals(listOf("LAN", "Shpun direct sites", "Shpun direct ip", "Shpun proxy ip"), rules.map { it.remarks })
        val firstFor = { ip: String -> rules.first { r -> ip in r.ip }.outbound }
        assertEquals(Outbound.DIRECT, firstFor("192.0.2.0/24")) // 192.0.2.10 matches this direct range first in Xray
        assertEquals(Outbound.PROXY, firstFor("203.0.113.0/24"))
        assertTrue(rules.none { it.port != null })
    }

    @Test
    fun `RouteOrder direct never lets a direct rule bypass a block rule, an explicit order is taken as written`() {
        fun profile(order: String) = RoutingProfiles.parse("""
            {"GlobalProxy":"true","RouteOrder":"$order","DirectSites":["ads.example.test","gosuslugi.ru"],
             "BlockSites":["ads.example.test"],"ProxySites":["gosuslugi.ru"],"DirectIp":[],"ProxyIp":[],"BlockIp":[]}
        """.trimIndent())!!
        // Xray takes the first matching rule.
        fun firstFor(order: String, domain: String) =
            RoutingRules.of(profile(order), hasGeoIp = false, hasGeoSite = false).first { domain in it.domain }.outbound
        assertEquals(Outbound.BLOCK, firstFor("direct", "ads.example.test"))
        assertEquals(Outbound.DIRECT, firstFor("direct", "gosuslugi.ru"))
        assertEquals(Outbound.DIRECT, firstFor("direct-block-proxy", "ads.example.test"))
    }

    @Test
    fun `rules follow the order, keep LAN direct by ranges and never use geoip private`() {
        val rules = RoutingRules.of(profile(), hasGeoIp = true, hasGeoSite = true)
        assertEquals(listOf(Outbound.DIRECT, Outbound.BLOCK, Outbound.PROXY, Outbound.DIRECT, Outbound.DIRECT), rules.map { it.outbound })
        assertTrue(rules.none { r -> r.ip.any { it == "geoip:private" } })
        val directIp = rules.last { it.ip.isNotEmpty() }.ip
        assertTrue(directIp.containsAll(RoutingRules.LAN) && "geoip:direct" in directIp && "5.255.255.0/24" in directIp)
        assertEquals(listOf("geosite:category-ads"), rules[1].domain)
    }

    @Test
    fun `without geo files only plain rules remain`() {
        val rules = RoutingRules.of(profile(), hasGeoIp = false, hasGeoSite = false)
        assertTrue(rules.none { r -> (r.domain + r.ip).any { it.startsWith("geo") } })
        assertTrue(rules.any { "gosuslugi.ru" in it.domain })
    }

    @Test
    fun `global proxy false sends the rest directly, global keeps LAN only`() {
        val p = profile().copy(globalProxy = false)
        assertEquals("0-65535", RoutingRules.of(p, true, true).last().port)
        assertEquals(listOf(Outbound.DIRECT), RoutingRules.global().map { it.outbound })
    }
}
