package online.shpyn.easy.core.account

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Owner sign-in through the ShpunApp cabinet (contracts/account-api.md §2): Authorization Code + PKCE S256 in the
 * system browser, one exact https callback. Pure; the app keeps [AuthRequest] sealed until the callback.
 */
data class AuthRequest(val state: String, val verifier: String) {
    val challenge: String get() = OwnerAuth.challenge(verifier)

    fun authorizeUrl(origin: String): String = origin + "/easy/authorize?" + listOf(
        "client_id" to OwnerAuth.CLIENT_ID,
        "redirect_uri" to OwnerAuth.callback(origin),
        "code_challenge" to challenge,
        "code_challenge_method" to "S256",
        "state" to state,
    ).joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }
}

sealed class CallbackResult {
    data class Code(val code: String) : CallbackResult()
    /** The owner pressed "Отмена" in the cabinet. */
    data object Denied : CallbackResult()
    /** Not our callback, wrong or spent state, or a broken answer: ignored, never retried. */
    data object Invalid : CallbackResult()
}

data class TokenGrant(val session: String, val expiresInSec: Long)

object OwnerAuth {
    const val CLIENT_ID = "shpun-easy"
    /** Owner asked for the longest session (#45): one year, the ShpunApp web session limit. */
    const val MAX_LIFETIME_SEC = 31_536_000L
    const val MAX_AGE_HEADER = "X-Easy-Session-Max-Age"
    private val TOKEN = Regex("^[A-Za-z0-9_-]{43}$")

    fun callback(origin: String) = "$origin/easy/callback"

    private fun b64(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    /** 32 random bytes each, base64url without padding (43 characters). */
    fun newRequest(random: SecureRandom = SecureRandom()): AuthRequest {
        fun token() = b64(ByteArray(32).also(random::nextBytes))
        return AuthRequest(token(), token())
    }

    fun challenge(verifier: String): String = b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    fun isToken(value: String?) = value != null && TOKEN.matches(value)

    /**
     * The callback the browser handed over. Exact origin and path only; the state must equal the pending one
     * (compared in constant time). The caller spends the pending request whatever this returns.
     */
    fun parseCallback(origin: String, uri: String?, pending: AuthRequest?): CallbackResult = runCatching {
        if (uri == null || pending == null) return CallbackResult.Invalid
        val u = URI(uri)
        val expected = URI(callback(origin))
        if (u.scheme != "https" || u.host != expected.host || u.port != expected.port || u.rawPath != expected.rawPath || u.rawFragment != null)
            return CallbackResult.Invalid
        val q = query(u.rawQuery)
        val state = q["state"] ?: return CallbackResult.Invalid
        if (!MessageDigest.isEqual(state.toByteArray(), pending.state.toByteArray())) return CallbackResult.Invalid
        when {
            q["error"] == "access_denied" && q["code"] == null -> CallbackResult.Denied
            q["error"] == null && isToken(q["code"]) -> CallbackResult.Code(q["code"]!!)
            else -> CallbackResult.Invalid
        }
    }.getOrDefault(CallbackResult.Invalid)

    /** A parameter given twice makes the callback invalid. */
    private fun query(raw: String?): Map<String, String> {
        val out = HashMap<String, String>()
        raw?.split('&')?.filter { it.isNotEmpty() }?.forEach { p ->
            val (k, v) = p.split('=', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            val key = URLDecoder.decode(k, "UTF-8")
            require(out.put(key, URLDecoder.decode(v, "UTF-8")) == null)
        }
        return out
    }

    /** 201 body of POST /token. */
    fun parseGrant(json: String?): TokenGrant? = runCatching {
        val o = JsonParser.parseString(json ?: return null).asJsonObject
        val session = o.get("session")?.asString?.takeIf(::isToken) ?: return null
        val expires = o.get("expiresIn")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asLong
            ?.takeIf { it in 1..MAX_LIFETIME_SEC } ?: return null
        TokenGrant(session, expires)
    }.getOrNull()
}

/** #36: a main Flex service of the owner. [displayName] is for display only, never an identifier. */
data class FlexSubscription(
    val usi: Long,
    val title: String,
    val displayName: String?,
    val nameVersion: Long,
    val expireAt: String?,
    val status: String,
) {
    companion object {
        fun parseList(json: String?): List<FlexSubscription>? = runCatching {
            val o = JsonParser.parseString(json ?: return null).asJsonObject
            val seen = HashSet<Long>()
            o.getAsJsonArray("items").mapNotNull { e ->
                runCatching { parseOne(e.asJsonObject) }.getOrNull()?.takeIf { seen.add(it.usi) }
            }
        }.getOrNull()

        fun parseName(json: String?): Pair<String?, Long>? = runCatching {
            val o = JsonParser.parseString(json ?: return null).asJsonObject
            val v = o.get("nameVersion")?.asLong ?: return null
            DisplayName.fromServer(o) to v
        }.getOrNull()

        private fun parseOne(i: JsonObject): FlexSubscription? {
            val usi = i.get("usi")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asLong?.takeIf { it > 0 } ?: return null
            val version = i.get("nameVersion")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asLong ?: return null
            val title = i.get("title")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            val expire = i.get("expireAt")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { Regex("^\\d{4}-\\d{2}-\\d{2}.*").matches(it) }
            val status = i.get("status")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            return FlexSubscription(usi, title, DisplayName.fromServer(i), version, expire, status)
        }
    }
}

object DisplayName {
    const val MAX = 40

    /** Trimmed; empty means "reset to the plan name" (null). Null when longer than [MAX] characters. */
    fun normalize(input: String): Result<String?> {
        val t = input.trim()
        if (t.codePointCount(0, t.length) > MAX) return Result.failure(IllegalArgumentException("too long"))
        return Result.success(t.ifEmpty { null })
    }

    internal fun fromServer(o: JsonObject): String? =
        o.get("displayName")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString?.trim()?.ifEmpty { null }
            ?.takeIf { it.codePointCount(0, it.length) <= MAX }
}

/** #36: phones of one subscription. Models only, never HWID or keys; equal models stay separate rows. */
data class DeviceList(val devices: List<Device>, val limit: Int?, val partial: Boolean) {
    data class Device(val model: String?, val platform: String?)

    companion object {
        fun parse(json: String?): DeviceList? = runCatching {
            val o = JsonParser.parseString(json ?: return null).asJsonObject
            val devices = o.getAsJsonArray("devices").map { e ->
                val d = e.asJsonObject
                fun text(n: String) = d.get(n)?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.take(100)?.ifEmpty { null }
                Device(text("model"), text("platform"))
            }
            val limit = o.get("limit")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt?.takeIf { it > 0 }
            val partial = o.get("partial")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean ?: true
            DeviceList(devices, limit, partial)
        }.getOrNull()
    }
}

/** GET/PUT /notifications: the two optional categories; service messages cannot be turned off. */
data class NotificationPrefs(val news: Boolean, val renewal: Boolean) {
    companion object {
        fun parse(json: String?): NotificationPrefs? = runCatching {
            val c = JsonParser.parseString(json ?: return null).asJsonObject.getAsJsonObject("categories")
            val news = c.get("news")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean ?: return null
            val renewal = c.get("renewal")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean ?: return null
            NotificationPrefs(news, renewal)
        }.getOrNull()
    }
}
