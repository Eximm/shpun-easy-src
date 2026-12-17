package online.shpyn.easy

import android.content.Context
import com.tencent.mmkv.MMKV
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.entities.RulesetItem
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import online.shpyn.easy.core.routing.RoutingProfile
import online.shpyn.easy.core.routing.RoutingProfiles
import online.shpyn.easy.core.routing.RoutingRule
import online.shpyn.easy.core.routing.RoutingRules
import online.shpyn.easy.core.routing.RoutingSignal
import online.shpyn.easy.core.slots.SlotId
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * Shpun routing (#4): the panel's Happ routing profile from the subscription response decides what goes through the
 * tunnel. Upstream presets (China, Iran, ...) and the geo files bundled with upstream are not used: rules and geo
 * files come only from the profile. Without a profile, or with routing off, everything goes through the tunnel
 * except the local network.
 *
 * Changes apply at the next connection, as in Happ.
 */
object EasyRouting {
    private const val MMKV_ID = "shpun_routing"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_GEO_IP_URL = "geo_ip_url"
    private const val KEY_GEO_SITE_URL = "geo_site_url"
    private const val KEY_GEO_STAMP = "geo_stamp"
    private const val KEY_GEO_TIME = "geo_time"
    private const val OFF = "off"

    private const val GEO_MAX_BYTES = 64L * 1024 * 1024
    private const val GEO_TOTAL_MS = 3 * 60_000L
    private const val GEO_MAX_AGE_MS = 7 * 24 * 3600_000L

    /** Happ's defaults for what a profile leaves out. */
    private const val DEFAULT_REMOTE_DNS = "https://cloudflare-dns.com/dns-query"
    private const val DEFAULT_DOMESTIC_DNS = "8.8.8.8"

    /** Upstream's bundled files; the shpun flavor no longer ships them, old installs still hold copies. */
    private val LEGACY_GEO = listOf(AppConfig.GEOIP_ONLY_CN_PRIVATE_DAT)

    private val storage by lazy { MMKV.mmkvWithID(MMKV_ID, MMKV.MULTI_PROCESS_MODE) }

    /** Seen by [EasyGate.check], stored by [EasyGate.onAccepted] once upstream accepted the same response. */
    private val pending = ConcurrentHashMap<String, RoutingSignal>()

    /** Advanced setting; on for everybody unless switched off by hand. */
    var enabled: Boolean
        get() = storage.decodeBool(KEY_ENABLED, true)
        set(value) {
            storage.encode(KEY_ENABLED, value)
            apply(currentSlot())
        }

    fun onResponse(subId: String, header: (String) -> String?, body: String) {
        val signal = runCatching { RoutingProfiles.fromResponse(header, body) }.getOrElse { RoutingSignal.Invalid("error") }
        pending[subId] = signal
    }

    fun onAccepted(subId: String, slot: SlotId) {
        when (val signal = pending.remove(subId) ?: return) {
            RoutingSignal.Absent -> Unit // the slot keeps what it had
            is RoutingSignal.Invalid -> LogUtil.w(AppConfig.TAG, "Shpun routing of ${slot.key} unreadable: ${signal.reason}")
            RoutingSignal.Off -> store(slot, OFF)
            is RoutingSignal.Profile -> {
                store(slot, signal.json)
                runCatching { ensureGeoFiles(signal.profile) }
                    .onFailure { LogUtil.e(AppConfig.TAG, "Shpun routing: geo files not updated", it) }
            }
        }
        if (currentSlot() == slot) apply(slot)
    }

    private fun store(slot: SlotId, value: String) {
        if (storage.decodeString(slotKey(slot)) != value) {
            storage.encode(slotKey(slot), value)
            LogUtil.i(AppConfig.TAG, "Shpun routing of ${slot.key}: ${if (value == OFF) "off" else "profile"}")
        }
    }

    fun forget(slot: SlotId) {
        storage.removeValueForKey(slotKey(slot))
    }

    private fun slotKey(slot: SlotId) = "profile_${slot.key}"

    private fun profileOf(slot: SlotId?): RoutingProfile? {
        val raw = slot?.let { storage.decodeString(slotKey(it)) } ?: return null
        if (raw == OFF) return null
        return RoutingProfiles.parse(raw)
    }

    /** Slot of the server the tunnel will use. */
    fun currentSlot(): SlotId? {
        val guid = MmkvManager.getSelectServer() ?: return null
        val subId = MmkvManager.decodeServerConfig(guid)?.subscriptionId ?: return null
        return EasyStore.slotOfGuid(subId)
    }

    /**
     * Writes the rules and DNS of [slot]'s profile into the settings the core reads at start. Called on start-up,
     * whenever the selected server moves to another slot and when a new profile arrives.
     */
    fun apply(slot: SlotId?) {
        val profile = if (enabled) profileOf(slot) else null
        val dir = File(Utils.userAssetPath(AngApplication.application))
        val hasGeoIp = File(dir, AppConfig.GEOIP_DAT).isOwnedGeo(KEY_GEO_IP_URL, profile?.geoipUrl)
        val hasGeoSite = File(dir, AppConfig.GEOSITE_DAT).isOwnedGeo(KEY_GEO_SITE_URL, profile?.geositeUrl)
        // As in Happ, a profile becomes active once its geo files are in place.
        val ready = profile != null && (!profile.needsGeoIp || hasGeoIp) && (!profile.needsGeoSite || hasGeoSite)
        val rules = if (ready) RoutingRules.of(profile!!, hasGeoIp, hasGeoSite) else RoutingRules.global()

        MmkvManager.encodeRoutingRulesets(rules.map { it.toRulesetItem() }.toMutableList())
        MmkvManager.encodeSettings(AppConfig.PREF_ROUTING_DOMAIN_STRATEGY, if (ready) profile!!.domainStrategy else "AsIs")
        MmkvManager.encodeSettings(AppConfig.PREF_REMOTE_DNS, profile?.remoteDns.takeIf { ready } ?: DEFAULT_REMOTE_DNS)
        MmkvManager.encodeSettings(AppConfig.PREF_DOMESTIC_DNS, profile?.domesticDns.takeIf { ready } ?: DEFAULT_DOMESTIC_DNS)
        MmkvManager.encodeSettings(
            AppConfig.PREF_DNS_HOSTS,
            if (ready) profile!!.dnsHosts.entries.joinToString(",") { "${it.key}:${it.value}" } else "",
        )
        LogUtil.i(AppConfig.TAG, "Shpun routing applied: ${if (ready) "profile, ${rules.size} rules" else "global"} (${slot?.key ?: "-"})")
    }

    private fun RoutingRule.toRulesetItem() = RulesetItem(
        id = remarks.lowercase().replace(' ', '-').let { if (it.startsWith("shpun")) it else "shpun-$it" },
        remarks = remarks,
        outboundTag = when (outbound) {
            RoutingProfile.Outbound.PROXY -> AppConfig.TAG_PROXY
            RoutingProfile.Outbound.DIRECT -> AppConfig.TAG_DIRECT
            RoutingProfile.Outbound.BLOCK -> AppConfig.TAG_BLOCKED
        },
        domain = domain.takeIf { it.isNotEmpty() },
        ip = ip.takeIf { it.isNotEmpty() },
        port = port,
        enabled = true,
        locked = false,
    )

    /**
     * Start-up: removes upstream's China file, and the upstream geoip/geosite copies an earlier version put in the
     * user asset folder (files Shpun did not download itself), then applies the current slot's routing.
     */
    fun startUp(context: Context) {
        val dir = File(Utils.userAssetPath(context))
        LEGACY_GEO.forEach { File(dir, it).takeIf { f -> f.exists() }?.delete() }
        if (storage.decodeString(KEY_GEO_IP_URL).isNullOrEmpty()) File(dir, AppConfig.GEOIP_DAT).delete()
        if (storage.decodeString(KEY_GEO_SITE_URL).isNullOrEmpty()) File(dir, AppConfig.GEOSITE_DAT).delete()
        apply(currentSlot())
    }

    /** A geo file counts only if Shpun downloaded it from [url], the address the profile names now. */
    private fun File.isOwnedGeo(key: String, url: String?): Boolean =
        url != null && exists() && length() > 0 && storage.decodeString(key) == url

    /**
     * Downloads the profile's geo files when the address changed, the profile's LastUpdated is newer, a file is
     * missing, or the copy is older than a week. Both are staged first and replace the live pair together, so a
     * failure keeps the previous pair.
     */
    private fun ensureGeoFiles(profile: RoutingProfile) {
        val dir = File(Utils.userAssetPath(AngApplication.application)).apply { mkdirs() }
        val now = System.currentTimeMillis()
        val stale = profile.lastUpdated > storage.decodeLong(KEY_GEO_STAMP, 0L) ||
            now - storage.decodeLong(KEY_GEO_TIME, 0L) > GEO_MAX_AGE_MS
        val jobs = listOfNotNull(
            profile.geoipUrl?.takeIf { profile.needsGeoIp }?.let { Triple(it, AppConfig.GEOIP_DAT, KEY_GEO_IP_URL) },
            profile.geositeUrl?.takeIf { profile.needsGeoSite }?.let { Triple(it, AppConfig.GEOSITE_DAT, KEY_GEO_SITE_URL) },
        ).filter { (url, name, key) -> stale || !File(dir, name).isOwnedGeo(key, url) }
        if (jobs.isEmpty()) return

        val deadline = now + GEO_TOTAL_MS
        val temps = jobs.map { (_, name, _) -> File(dir, "$name.shpun-new") }
        try {
            jobs.forEachIndexed { i, (url, _, _) -> download(url, temps[i], deadline) }
            jobs.forEachIndexed { i, (url, name, key) ->
                val live = File(dir, name)
                if (!temps[i].renameTo(live)) {
                    temps[i].copyTo(live, overwrite = true)
                }
                storage.encode(key, url)
            }
        } finally {
            temps.forEach { it.delete() }
        }
        storage.encode(KEY_GEO_STAMP, profile.lastUpdated)
        storage.encode(KEY_GEO_TIME, now)
        LogUtil.i(AppConfig.TAG, "Shpun routing: ${jobs.size} geo file(s) updated")
    }

    private fun download(url: String, target: File, deadline: Long) {
        val left = (deadline - System.currentTimeMillis()).coerceAtLeast(1_000L).toInt()
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = minOf(15_000, left)
            conn.readTimeout = minOf(30_000, left)
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", EasyStore.userAgent)
            check(conn.responseCode == 200) { "geo HTTP ${conn.responseCode}" }
            check(conn.url.protocol == "https") { "geo redirected off https" }
            conn.inputStream.use { input ->
                target.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        check(total <= GEO_MAX_BYTES) { "geo file too large" }
                        check(System.currentTimeMillis() < deadline) { "geo download too slow" }
                        out.write(buf, 0, n)
                    }
                    check(total > 0) { "geo file empty" }
                }
            }
        } catch (e: Exception) {
            target.delete()
            throw e
        } finally {
            conn.disconnect()
        }
    }
}
