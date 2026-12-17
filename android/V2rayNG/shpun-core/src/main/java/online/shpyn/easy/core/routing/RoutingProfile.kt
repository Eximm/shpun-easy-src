package online.shpyn.easy.core.routing

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.util.Base64

/**
 * Shpun routing as the panel already sends it to Happ (contracts/routing.md, #4): a Happ routing profile in the
 * subscription response, either as the `routing` HTTP header or as a `happ://routing/...` line of the body.
 * Shpun Easy has no rule set of its own: whatever the panel sends is what the tunnel does.
 */
data class RoutingProfile(
    val name: String,
    /** Traffic that matches no rule goes through the tunnel (true) or directly (false). */
    val globalProxy: Boolean,
    val directSites: List<String>,
    val directIp: List<String>,
    val proxySites: List<String>,
    val proxyIp: List<String>,
    val blockSites: List<String>,
    val blockIp: List<String>,
    val domainStrategy: String,
    /** DNS for proxied names (through the tunnel) and for direct names; null = core default. */
    val remoteDns: String?,
    val domesticDns: String?,
    val dnsHosts: Map<String, String>,
    val fakeDns: Boolean,
    val geoipUrl: String?,
    val geositeUrl: String?,
    /** Unix seconds; a newer value forces fresh geo files (Happ/INCY semantics). 0 = not given. */
    val lastUpdated: Long,
    /** Rule groups in evaluation order, e.g. [BLOCK, PROXY, DIRECT]. */
    val order: List<Outbound>,
) {
    enum class Outbound { BLOCK, PROXY, DIRECT }

    /** True when a rule needs geoip.dat / geosite.dat. */
    val needsGeoIp get() = (directIp + proxyIp + blockIp).any { it.startsWith("geoip:") }
    val needsGeoSite get() = (directSites + proxySites + blockSites).any { it.startsWith("geosite:") }
}

/** What a subscription response says about routing. */
sealed class RoutingSignal {
    /** No routing link at all: the previous profile of the slot stays. */
    object Absent : RoutingSignal()

    /** `happ://routing/off`: the panel turned routing off for this subscription. */
    object Off : RoutingSignal()

    /** [json] is the profile as sent, stored to be read again later. */
    data class Profile(val profile: RoutingProfile, val json: String) : RoutingSignal()

    /** A link that cannot be read. Never applied; the previous profile stays. */
    data class Invalid(val reason: String) : RoutingSignal()
}

object RoutingProfiles {
    private const val SCHEME = "happ://routing/"
    private const val MAX_LINK = 512 * 1024
    private const val MAX_ITEMS = 5_000
    private const val MAX_ITEM = 256
    private val STRATEGIES = setOf("AsIs", "IPIfNonMatch", "IPOnDemand")
    private val DEFAULT_ORDER = listOf(RoutingProfile.Outbound.BLOCK, RoutingProfile.Outbound.PROXY, RoutingProfile.Outbound.DIRECT)

    /** The header wins over the body, as both carry the same link when a panel sends both. */
    fun fromResponse(header: (String) -> String?, body: String): RoutingSignal {
        val link = header("routing")?.trim()?.takeIf { it.startsWith(SCHEME, ignoreCase = true) }
            ?: body.lineSequence().map { it.trim() }.firstOrNull { it.startsWith(SCHEME, ignoreCase = true) }
            ?: bodyLinkInBase64(body)
            ?: return RoutingSignal.Absent
        return fromLink(link)
    }

    /** Base64 subscription bodies carry the routing line inside the encoded list. */
    private fun bodyLinkInBase64(body: String): String? {
        val trimmed = body.trim()
        if (trimmed.isEmpty() || trimmed.contains("://") || trimmed.length > 8 * MAX_LINK) return null
        val decoded = decode(trimmed) ?: return null
        return decoded.lineSequence().map { it.trim() }.firstOrNull { it.startsWith(SCHEME, ignoreCase = true) }
    }

    fun fromLink(link: String): RoutingSignal {
        if (link.length > MAX_LINK) return RoutingSignal.Invalid("too_large")
        val rest = link.substring(SCHEME.length)
        val command = rest.substringBefore('/').lowercase()
        if (command == "off") return RoutingSignal.Off
        if (command != "add" && command != "onadd") return RoutingSignal.Invalid("unknown_command")
        val json = decode(rest.substringAfter('/', "")) ?: return RoutingSignal.Invalid("bad_base64")
        return parse(json)?.let { RoutingSignal.Profile(it, json) } ?: RoutingSignal.Invalid("bad_profile")
    }

    fun parse(json: String): RoutingProfile? {
        val o = runCatching { JsonParser.parseString(json) }.getOrNull()?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val strategy = o.str("DomainStrategy")?.let { s -> STRATEGIES.firstOrNull { it.equals(s, ignoreCase = true) } } ?: "AsIs"
        return RoutingProfile(
            name = o.str("Name")?.take(MAX_ITEM) ?: "Shpun",
            globalProxy = o.bool("GlobalProxy") ?: true,
            directSites = o.list("DirectSites"),
            directIp = o.list("DirectIp"),
            proxySites = o.list("ProxySites"),
            proxyIp = o.list("ProxyIp"),
            blockSites = o.list("BlockSites"),
            blockIp = o.list("BlockIp"),
            domainStrategy = strategy,
            remoteDns = dns(o, "RemoteDNSType", "RemoteDNSDomain", "RemoteDNSIP", "RemoteDns"),
            domesticDns = dns(o, "DomesticDNSType", "DomesticDNSDomain", "DomesticDNSIP", "DomesticDns"),
            dnsHosts = o.hosts("DnsHosts"),
            fakeDns = o.bool("FakeDNS") ?: false,
            geoipUrl = o.str("Geoipurl")?.takeIf(::isHttpsUrl),
            geositeUrl = o.str("Geositeurl")?.takeIf(::isHttpsUrl),
            lastUpdated = o.str("LastUpdated")?.toLongOrNull()?.coerceAtLeast(0) ?: 0L,
            order = order(o.str("RouteOrder")),
        )
    }

    /**
     * "block-proxy-direct" and its permutations, taken as written. A partial order (the panel sends "direct") is
     * read conservatively until its meaning is confirmed (#42): blocking stays first unless the order names block
     * itself, then the named groups, then the rest in the default order. So "direct" = block, direct, proxy:
     * direct beats proxy where they overlap, a block rule is never bypassed. Unknown words and repeats are
     * ignored; nothing usable gives the default order.
     */
    internal fun order(value: String?): List<RoutingProfile.Outbound> {
        val parts = value?.lowercase()?.split('-', ',', ' ', '_')?.filter { it.isNotBlank() } ?: return DEFAULT_ORDER
        val named = parts.mapNotNull { p -> RoutingProfile.Outbound.entries.firstOrNull { it.name.lowercase() == p } }.distinct()
        if (named.isEmpty()) return DEFAULT_ORDER
        val head = if (RoutingProfile.Outbound.BLOCK in named) named else listOf(RoutingProfile.Outbound.BLOCK) + named
        return head + DEFAULT_ORDER.filter { it !in head }
    }

    /** DoH uses the URL, plain DNS ("DoU") the IP. Only addresses the core accepts are passed on. */
    private fun dns(o: JsonObject, typeKey: String, domainKey: String, ipKey: String, legacyKey: String): String? {
        val type = o.str(typeKey)?.lowercase()
        val url = o.str(domainKey)?.takeIf(::isHttpsUrl)
        val ip = (o.str(ipKey) ?: o.str(legacyKey))?.takeIf(::isIp)
        return if (type == "doh") url ?: ip else ip ?: url
    }

    private fun JsonObject.str(key: String): String? {
        val e: JsonElement = get(key) ?: return null
        return if (e.isJsonPrimitive) e.asString.trim().takeIf { it.isNotEmpty() } else null
    }

    private fun JsonObject.bool(key: String): Boolean? {
        val e = get(key) ?: return null
        if (!e.isJsonPrimitive) return null
        val p = e.asJsonPrimitive
        return if (p.isBoolean) p.asBoolean else when (p.asString.trim().lowercase()) {
            "true", "1" -> true
            "false", "0" -> false
            else -> null
        }
    }

    private fun JsonObject.list(key: String): List<String> {
        val e = get(key)?.takeIf { it.isJsonArray } ?: return emptyList()
        return e.asJsonArray.asSequence()
            .filter { it.isJsonPrimitive }
            .map { it.asString.trim() }
            .filter { it.isNotEmpty() && it.length <= MAX_ITEM && it.none { c -> c.isWhitespace() || c == '"' } }
            .distinct().take(MAX_ITEMS).toList()
    }

    private fun JsonObject.hosts(key: String): Map<String, String> {
        val e = get(key)?.takeIf { it.isJsonObject } ?: return emptyMap()
        return e.asJsonObject.entrySet().asSequence()
            .filter { (k, v) -> v.isJsonPrimitive && isHostName(k) && isIp(v.asString.trim()) }
            .take(MAX_ITEMS).associate { (k, v) -> k.lowercase() to v.asString.trim() }
    }

    internal fun decode(s: String): String? {
        val clean = s.trim().replace("\n", "").replace("\r", "")
        if (clean.isEmpty()) return null
        val padded = clean.trimEnd('=').let { it + "=".repeat((4 - it.length % 4) % 4) }
        val bytes = runCatching { Base64.getDecoder().decode(padded) }.recoverCatching { Base64.getUrlDecoder().decode(padded) }.getOrNull()
            ?: return null
        return String(bytes, Charsets.UTF_8)
    }

    internal fun isHttpsUrl(s: String) = s.length <= 2048 && s.startsWith("https://") && s.none { it.isWhitespace() } &&
        runCatching { java.net.URI(s).host?.isNotEmpty() == true }.getOrDefault(false)

    internal fun isIp(s: String) = IPV4.matches(s) || (s.contains(':') && s.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' })

    private fun isHostName(s: String) = s.length in 1..253 && HOST.matches(s)

    private val IPV4 = Regex("^((25[0-5]|2[0-4]\\d|1?\\d?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1?\\d?\\d)$")
    private val HOST = Regex("^[A-Za-z0-9]([A-Za-z0-9-]{0,62}[A-Za-z0-9])?(\\.[A-Za-z0-9]([A-Za-z0-9-]{0,62}[A-Za-z0-9])?)*$")
}

/**
 * One routing rule in the shape the core understands. Built from a profile without any Android type, so the
 * mapping is unit-tested; the app turns it into upstream's ruleset entries.
 */
data class RoutingRule(
    val remarks: String,
    val outbound: RoutingProfile.Outbound,
    val domain: List<String> = emptyList(),
    val ip: List<String> = emptyList(),
    val port: String? = null,
)

object RoutingRules {
    /**
     * Local networks never go through the tunnel. Written as address ranges, not "geoip:private": upstream rewrites
     * that tag to a separate China-only file Shpun does not ship.
     */
    val LAN = listOf(
        "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16", "172.16.0.0/12", "192.168.0.0/16",
        "224.0.0.0/4", "255.255.255.255/32", "::1/128", "fc00::/7", "fe80::/10",
    )

    /** Used without a profile, with routing switched off, or when the panel sent `off`: everything through the tunnel. */
    fun global(): List<RoutingRule> = listOf(RoutingRule("LAN", RoutingProfile.Outbound.DIRECT, ip = LAN))

    /**
     * Rules of [profile]. Geo tags whose file is missing are left out ([hasGeoIp] / [hasGeoSite]); the caller only
     * applies a profile with geo rules once the files are in place, so this is the last line of defence against a
     * core that would refuse to start.
     */
    fun of(profile: RoutingProfile, hasGeoIp: Boolean, hasGeoSite: Boolean): List<RoutingRule> {
        fun ips(list: List<String>) = list.flatMap { ip ->
            when {
                ip.equals("geoip:private", ignoreCase = true) -> LAN
                ip.startsWith("geoip:") -> if (hasGeoIp) listOf(ip) else emptyList()
                else -> listOf(ip)
            }
        }.distinct()
        fun sites(list: List<String>) = list.filter { !it.startsWith("geosite:") || hasGeoSite }

        val rules = mutableListOf(RoutingRule("LAN", RoutingProfile.Outbound.DIRECT, ip = LAN))
        for (group in profile.order) {
            val (domains, addresses) = when (group) {
                RoutingProfile.Outbound.BLOCK -> sites(profile.blockSites) to ips(profile.blockIp)
                RoutingProfile.Outbound.PROXY -> sites(profile.proxySites) to ips(profile.proxyIp)
                RoutingProfile.Outbound.DIRECT -> sites(profile.directSites) to ips(profile.directIp)
            }
            val label = group.name.lowercase()
            if (domains.isNotEmpty()) rules += RoutingRule("Shpun $label sites", group, domain = domains)
            if (addresses.isNotEmpty()) rules += RoutingRule("Shpun $label ip", group, ip = addresses)
        }
        if (!profile.globalProxy) rules += RoutingRule("Shpun direct rest", RoutingProfile.Outbound.DIRECT, port = "0-65535")
        return rules
    }
}
