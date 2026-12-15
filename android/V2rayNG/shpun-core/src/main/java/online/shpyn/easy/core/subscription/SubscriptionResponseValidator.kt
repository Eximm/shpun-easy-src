package online.shpyn.easy.core.subscription

import java.util.Base64

/**
 * Decides whether a subscription response may replace stored profiles (contracts/routing.md, #8).
 *
 * Remnawave answers some device problems with HTTP 200 and placeholder profiles (0.0.0.0, plain VLESS).
 * Such answers must never be stored as a working slot: HWID headers are checked first, then the body.
 */
object SubscriptionResponseValidator {

    enum class Rejection(val code: String) {
        HWID_NOT_SUPPORTED("hwid_not_supported"),
        DEVICE_LIMIT("device_limit"),
        SERVICE_PROFILE("service_profile"),
    }

    private val PLACEHOLDER_HOSTS = setOf("0.0.0.0", "::", "[::]", "")
    private val URI_LINE = Regex("""^([a-zA-Z][a-zA-Z0-9+.\-]*)://(\S+)$""")
    private val JSON_ADDRESS = Regex(""""address"\s*:\s*"([^"]*)"""")

    /** True for the non-routable addresses Remnawave puts into service (placeholder) profiles. */
    fun isPlaceholderHost(host: String?): Boolean = host.orEmpty().trim().lowercase() in PLACEHOLDER_HOSTS

    /** [header] returns a response header value (case-insensitive lookup) or null. */
    fun check(header: (String) -> String?, body: String): Rejection? {
        if (header("x-hwid-not-supported").isTrue()) return Rejection.HWID_NOT_SUPPORTED
        if (header("x-hwid-max-devices-reached").isTrue() || header("x-hwid-limit").isTrue()) return Rejection.DEVICE_LIMIT
        val hosts = serverHosts(body)
        if (hosts.isNotEmpty() && hosts.all { it in PLACEHOLDER_HOSTS }) return Rejection.SERVICE_PROFILE
        return null
    }

    /** Subscription update interval from `profile-update-interval` (hours), in minutes; null when absent/invalid. */
    fun updateIntervalMinutes(header: (String) -> String?): Long? =
        header("profile-update-interval")?.trim()?.toLongOrNull()?.takeIf { it in 1..24 * 30 }?.times(60)

    /** Server hosts of every profile in a plain, base64 or Xray JSON subscription body. */
    internal fun serverHosts(body: String): List<String> {
        val text = body.trim()
        if (text.startsWith("{") || text.startsWith("[")) {
            return JSON_ADDRESS.findAll(text).map { it.groupValues[1].trim() }.toList()
        }
        val lines = (decodeBase64(text) ?: text).lines().map { it.trim() }.filter { it.isNotEmpty() }
        return lines.mapNotNull { line -> URI_LINE.matchEntire(line)?.let { hostOf(it.groupValues[1].lowercase(), it.groupValues[2]) } }
    }

    private fun hostOf(scheme: String, rest: String): String? {
        if (scheme == "vmess") {
            val json = decodeBase64(rest.substringBefore('#')) ?: return null
            return Regex(""""add"\s*:\s*"([^"]*)"""").find(json)?.groupValues?.get(1)?.trim()
        }
        val authority = rest.substringBefore('#').substringBefore('?').substringBefore('/')
        val hostPort = authority.substringAfterLast('@')
        return if (hostPort.startsWith("[")) hostPort.substringBefore(']') + "]" else hostPort.substringBeforeLast(':', hostPort)
    }

    private fun decodeBase64(s: String): String? {
        val compact = s.filterNot { it.isWhitespace() }
        if (compact.isEmpty() || compact.contains("://")) return null
        val padded = compact.padEnd((compact.length + 3) / 4 * 4, '=')
        for (decoder in listOf(Base64.getDecoder(), Base64.getUrlDecoder())) {
            runCatching { return String(decoder.decode(padded), Charsets.UTF_8) }
        }
        return null
    }

    private fun String?.isTrue() = this?.trim()?.equals("true", ignoreCase = true) == true
}
