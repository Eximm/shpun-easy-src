package online.shpyn.easy.core.bundle

import java.net.URLDecoder
import java.util.Base64

/**
 * Panel data of one slot, from the headers of a verified subscription response (contracts/routing.md,
 * tests/contracts/device/panel-metadata.json). Every field is nullable: an absent or malformed header means
 * "unknown", never zero, and never clears the last good value (see [merge]).
 */
data class PanelMeta(
    val upload: Long? = null,
    val download: Long? = null,
    /** Bytes; 0 explicitly means unlimited. */
    val total: Long? = null,
    /** Unix seconds; 0 means no expiry. */
    val expire: Long? = null,
    /** Next traffic refill, Unix seconds. Not an expiry date. */
    val refillAt: Long? = null,
    val title: String? = null,
    val announce: String? = null,
    /** Service fields: stored, never shown as user information. */
    val providerId: String? = null,
    val hwidActive: Boolean? = null,
) {
    /** Fields present in [next] replace ours; absent ones keep the last good value. */
    fun merge(next: PanelMeta): PanelMeta = PanelMeta(
        upload = next.upload ?: upload,
        download = next.download ?: download,
        total = next.total ?: total,
        expire = next.expire ?: expire,
        refillAt = next.refillAt ?: refillAt,
        title = next.title ?: title,
        announce = next.announce ?: announce,
        providerId = next.providerId ?: providerId,
        hwidActive = next.hwidActive ?: hwidActive,
    )

    /** upload + download of this mode only; unknown when either part never arrived. */
    val usedBytes: Long? get() = if (upload != null && download != null && upload <= Long.MAX_VALUE - download) upload + download else null

    val traffic: Traffic
        get() = when (val t = total) {
            null -> Traffic.Unknown
            0L -> Traffic.Unlimited(usedBytes)
            else -> usedBytes?.let { Traffic.Limited(it, t, (t - it).coerceAtLeast(0)) } ?: Traffic.Unknown
        }

    companion object {
        private const val MILLIS_THRESHOLD = 100_000_000_000L
        private const val MAX_TEXT = 200

        /** Parses the response headers; [header] is case-insensitive like OkHttp's. */
        fun parse(header: (String) -> String?): PanelMeta {
            val info = userInfo(header("subscription-userinfo"))
            return PanelMeta(
                upload = info["upload"],
                download = info["download"],
                total = info["total"],
                expire = info["expire"]?.let(::normalize),
                refillAt = header("subscription-refill-date")?.trim()?.toLongOrNull()?.takeIf { it > 0 }?.let(::normalize),
                title = text(header("profile-title")),
                announce = text(header("announce")),
                providerId = header("providerid")?.trim()?.takeIf { it.isNotEmpty() && it.length <= 64 && it.all { c -> c in ' '..'~' } },
                hwidActive = when (header("x-hwid-active")?.trim()?.lowercase()) {
                    "true", "1" -> true
                    "false", "0" -> false
                    else -> null
                },
            )
        }

        private fun normalize(v: Long) = if (v >= MILLIS_THRESHOLD) v / 1000 else v

        private fun userInfo(header: String?): Map<String, Long> {
            if (header.isNullOrBlank()) return emptyMap()
            val out = HashMap<String, Long>()
            for (part in header.split(';')) {
                val eq = part.indexOf('=')
                if (eq <= 0) continue
                val key = part.substring(0, eq).trim().lowercase()
                val n = part.substring(eq + 1).trim().toLongOrNull() ?: continue // malformed = absent
                if (n >= 0 && key in setOf("upload", "download", "total", "expire")) out[key] = n
            }
            return out
        }

        /** Display text: base64:/percent-decoded, control characters removed, no markup interpreted. */
        private fun text(raw: String?): String? {
            val v = raw?.trim().orEmpty()
            if (v.isEmpty()) return null
            val decoded = when {
                v.startsWith("base64:", ignoreCase = true) ->
                    runCatching { String(Base64.getDecoder().decode(v.substring(7).trim()), Charsets.UTF_8) }.getOrNull() ?: return null
                v.contains('%') -> runCatching { URLDecoder.decode(v, "UTF-8") }.getOrDefault(v)
                else -> v
            }
            return entities(decoded).filter { !it.isISOControl() || it == '\n' }.trim().take(MAX_TEXT).ifEmpty { null }
        }

        /**
         * Panels encode line breaks as "&#10;". Character references and the five XML entities become the
         * characters they name; nothing else of HTML is interpreted, tags stay visible text.
         */
        private val ENTITY = Regex("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|amp|lt|gt|quot|apos);")

        internal fun entities(s: String): String = ENTITY.replace(s) { m ->
            when (val e = m.groupValues[1]) {
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "quot" -> "\""
                "apos" -> "'"
                else -> {
                    val code = if (e[1] == 'x' || e[1] == 'X') e.substring(2).toIntOrNull(16) else e.substring(1).toIntOrNull()
                    if (code != null && Character.isValidCodePoint(code) && code != 0) String(Character.toChars(code)) else m.value
                }
            }
        }

        private val MODE_SUFFIX = Regex("""\s*[/|·,–—-]?\s*(wi-?fi|mobile|lte|мобильн\p{L}*|основн\p{L}*)\s*$""", RegexOption.IGNORE_CASE)

        /**
         * Common name of a bundle from the titles of its modes: their shared beginning, or a title without a
         * trailing mode name ("Shpun / Wi-Fi" -> "Shpun"). Null when nothing sensible is left.
         */
        fun bundleTitle(wifi: String?, mobile: String?): String? {
            fun clean(t: String) = t.replace(MODE_SUFFIX, "").trim().trimEnd('/', '|', '·', '-', ',').trim()
            if (wifi != null && mobile != null) {
                val prefix = wifi.commonPrefixWith(mobile, ignoreCase = true)
                clean(prefix).takeIf { it.length >= 2 }?.let { return it }
            }
            return listOfNotNull(wifi, mobile).map(::clean).firstOrNull { it.length >= 2 }
        }
    }
}

sealed class Traffic {
    data object Unknown : Traffic()
    data class Unlimited(val usedBytes: Long?) : Traffic()
    data class Limited(val usedBytes: Long, val totalBytes: Long, val remainingBytes: Long) : Traffic() {
        val fraction: Float get() = (usedBytes.toDouble() / totalBytes).coerceIn(0.0, 1.0).toFloat()
    }
}

/**
 * What the single "Shpun" card shows for one bundle (#29): one term, the main (Wi-Fi) and mobile traffic
 * separately, and the mobile refill date. Traffic of the two modes is never summed.
 */
data class BundleSummary(
    /** Common name of the bundle, without a mode name. */
    val title: String?,
    /** Term of the bundle: the main profile's expiry, else the mobile one's. Null = no term known. */
    val expiresAt: Long?,
    val main: Traffic?,
    val mobile: Traffic?,
    val refillAt: Long?,
    /** Announcements belong to the mode that sent them. */
    val mainAnnounce: String?,
    val mobileAnnounce: String?,
) {
    companion object {
        /** [wifi]/[mobile]: null when the mode is not on the phone. */
        fun of(wifi: PanelMeta?, mobile: PanelMeta?): BundleSummary = BundleSummary(
            title = PanelMeta.bundleTitle(wifi?.title, mobile?.title),
            expiresAt = wifi?.expire?.takeIf { it > 0 } ?: mobile?.expire?.takeIf { it > 0 },
            main = wifi?.traffic,
            mobile = mobile?.traffic,
            refillAt = mobile?.refillAt,
            mainAnnounce = wifi?.announce,
            mobileAnnounce = mobile?.announce,
        )
    }
}
