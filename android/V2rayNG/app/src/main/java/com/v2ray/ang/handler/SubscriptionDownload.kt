package com.v2ray.ang.handler

/** Only use supplied addresses. A non-null result, including an explicit refusal, is final. */
internal object SubscriptionDownload {
    const val DIRECT = "https://sub.netget.online/"
    const val CDN = "https://cdn.netget.online/"

    fun source(url: String) = when {
        url.startsWith(CDN) -> "CDN"
        url.startsWith(DIRECT) -> "direct"
        else -> "configured origin"
    }

    fun <T : Any> fetch(primary: String, fallback: String?, attempt: (String) -> T?): T? {
        if (fallback == null || primary == fallback) return attempt(primary)
        val reverse = primary.startsWith(DIRECT) && fallback.startsWith(CDN)
        if (reverse || (primary.startsWith(CDN) && fallback.startsWith(DIRECT))) {
            val path = primary.removePrefix(if (reverse) DIRECT else CDN)
            if (path.isEmpty() || path != fallback.removePrefix(if (reverse) CDN else DIRECT)) return attempt(primary)
        }
        return if (reverse) attempt(fallback) ?: attempt(primary)
        else attempt(primary) ?: attempt(fallback)
    }
}
