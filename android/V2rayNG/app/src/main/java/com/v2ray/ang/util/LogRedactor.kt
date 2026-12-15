package com.v2ray.ang.util

// SHPUN-PATCH: redact URLs and credentials from every log line (Shpun Easy #10).
// Subscription URLs and proxy links carry access tokens/UUIDs; logcat is readable by bug reports and
// other tools, so no full URL may reach it. Kept as a pure function so it is JVM-testable.
object LogRedactor {
    private val URL = Regex("""\b([a-zA-Z][a-zA-Z0-9+.\-]{1,15})://[^\s"'<>]+""")
    private val UUID = Regex("""\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\b""")
    private val HTTP_SCHEMES = setOf("http", "https")

    fun redact(text: String): String {
        if (text.isEmpty()) return text
        val noUrls = URL.replace(text) { m ->
            val scheme = m.groupValues[1].lowercase()
            if (scheme in HTTP_SCHEMES) "$scheme://${hostOf(m.value)}/<redacted>" else "$scheme://<redacted>"
        }
        return UUID.replace(noUrls, "<uuid>")
    }

    /** Host of an http(s) URL without userinfo, port, path or query; "<host>" when unclear. */
    private fun hostOf(url: String): String {
        val afterScheme = url.substringAfter("://")
        val authority = afterScheme.takeWhile { it != '/' && it != '?' && it != '#' }
        val host = authority.substringAfterLast('@').substringBefore(':')
        return if (host.isNotEmpty() && host.all { it.isLetterOrDigit() || it == '.' || it == '-' }) host else "<host>"
    }
}
