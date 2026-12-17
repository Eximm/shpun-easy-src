package online.shpyn.easy

import android.content.Context
import kotlinx.coroutines.launch
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.util.LogUtil
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import online.shpyn.easy.core.account.AuthRequest
import online.shpyn.easy.core.account.CallbackResult
import online.shpyn.easy.core.account.OwnerAuth
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * #33 owner account (contracts/account-api.md, pilot). The session is a separate bearer, sealed with the
 * Keystore like the device token. It is sent only to `<origin>/api/v1/easy/account`: never to subscription
 * servers or their backups, the browser, a URL or a log. Any 401 wipes it; VPN and subscriptions stay.
 */
object EasyAccount {
    private const val PENDING_TTL_MS = 10 * 60_000L
    // serializeNulls: "displayName": null resets a name (#36); Gson drops null fields by default.
    private val gson = GsonBuilder().serializeNulls().create()
    private val json = "application/json; charset=utf-8".toMediaType()

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false).build()
    }

    /** Null: this build has no owner sign-in. */
    fun origin(context: Context): String? =
        context.getString(R.string.easy_account_origin).trim().trimEnd('/').takeIf { it.startsWith("https://") }

    fun signedIn(): Boolean = session() != null

    @Synchronized private fun session(): String? {
        val sealed = EasyStore.accountSession ?: return null
        if (System.currentTimeMillis() >= EasyStore.accountExpiresMs) { wipe(); return null }
        return EasyDeviceKey.open(sealed) ?: run { wipe(); null }
    }

    /** Ends the session on the phone; owner data lives only in memory and is dropped by the caller. */
    @Synchronized fun wipe() {
        EasyStore.accountSession = null
        EasyStore.accountExpiresMs = 0
        EasyStore.accountPending = null
    }

    /** The owner came back without finishing in the browser: the started sign-in is dropped (#45). */
    fun cancelPending() { EasyStore.accountPending = null }

    private data class Pending(val state: String, val verifier: String, val at: Long)

    /** Starts a sign-in: a fresh state/verifier pair kept sealed; returns the cabinet page to open. */
    fun begin(context: Context): String? {
        val origin = origin(context) ?: return null
        val req = OwnerAuth.newRequest()
        EasyStore.accountPending = EasyDeviceKey.seal(gson.toJson(Pending(req.state, req.verifier, System.currentTimeMillis())))
        val url = req.authorizeUrl(origin)
        // Older ShpunApp service workers serve index.html for /easy/* navigations.
        // The pilot forwards this exact API alias to the same PKCE consent handler.
        return if (origin == "https://app.shpun.net") url.replaceFirst("/easy/authorize?", "/api/v1/easy/authorize?") else url
    }

    enum class Outcome { SIGNED_IN, DENIED, IGNORED, EXPIRED_CODE, RATE_LIMITED, UNAVAILABLE }

    /** The browser handed a callback over. The pending request is spent whatever happens (§2.3). */
    fun complete(context: Context, uri: String?): Outcome {
        val origin = origin(context) ?: return Outcome.IGNORED
        val pending = EasyDeviceKey.open(EasyStore.accountPending)?.let { runCatching { gson.fromJson(it, Pending::class.java) }.getOrNull() }
            ?.takeIf { System.currentTimeMillis() - it.at in 0..PENDING_TTL_MS }
        EasyStore.accountPending = null
        val result = OwnerAuth.parseCallback(origin, uri, pending?.let { AuthRequest(it.state, it.verifier) })
        LogUtil.i(AppConfig.TAG, "Shpun account: callback -> ${result.javaClass.simpleName}")
        return when (result) {
            CallbackResult.Invalid -> Outcome.IGNORED
            CallbackResult.Denied -> Outcome.DENIED
            is CallbackResult.Code -> exchange(origin, result.code, pending!!.verifier)
        }
    }

    private fun exchange(origin: String, code: String, verifier: String): Outcome {
        val res = send(origin, "POST", "/token", mapOf("code" to code, "code_verifier" to verifier), null,
            mapOf(OwnerAuth.MAX_AGE_HEADER to OwnerAuth.MAX_LIFETIME_SEC.toString())) ?: return Outcome.UNAVAILABLE
        LogUtil.i(AppConfig.TAG, "Shpun account: token -> ${res.code}")
        return when (res.code) {
            201 -> OwnerAuth.parseGrant(res.body)?.let { g ->
                synchronized(this) {
                    EasyStore.accountSession = EasyDeviceKey.seal(g.session)
                    EasyStore.accountExpiresMs = System.currentTimeMillis() + g.expiresInSec * 1000
                }
                Outcome.SIGNED_IN
            } ?: Outcome.UNAVAILABLE
            400 -> Outcome.EXPIRED_CODE
            429 -> Outcome.RATE_LIMITED
            else -> Outcome.UNAVAILABLE
        }
    }

    /** One answer of the account API; null code = no answer (network). */
    data class Http(val code: Int?, val body: String)

    /** Authorized request; 401 wipes the session here, so every caller sees "signed out" afterwards. */
    fun call(context: Context, method: String, path: String, body: Any? = null): Http {
        val origin = origin(context) ?: return Http(null, "")
        val token = session() ?: return Http(401, "")
        val res = send(origin, method, path, body, token) ?: return Http(null, "")
        if (res.code == 401) synchronized(this) { if (session() == token) wipe() }
        // Only the first path segment: news ids and service numbers stay out of the log.
        if (res.code !in 200..299) LogUtil.w(AppConfig.TAG, "Shpun account: $method /${path.split('/').getOrNull(1).orEmpty().substringBefore('?')} -> ${res.code}")
        return res
    }

    /** POST /logout as a courtesy; the phone forgets the session even without network (§2.6). */
    fun signOut(context: Context, scope: kotlinx.coroutines.CoroutineScope) {
        // Forget locally before leaving Main. A delayed logout must never use a new session.
        val old = synchronized(this) { session().also { wipe() } } ?: return
        val url = origin(context) ?: return
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { send(url, "POST", "/logout", null, old) }
        }
    }

    fun segment(id: String): String = URLEncoder.encode(id, "UTF-8").replace("+", "%20")

    private fun send(origin: String, method: String, path: String, body: Any?, token: String?, extra: Map<String, String> = emptyMap()): Http? {
        val req = Request.Builder().url("$origin/api/v1/easy/account$path").header("Accept", "application/json").apply {
            token?.let { header("Authorization", "Bearer $it") }
            extra.forEach { (k, v) -> header(k, v) }
            when (method) {
                "GET" -> get()
                "PUT" -> put(gson.toJson(body ?: emptyMap<String, Any>()).toRequestBody(json))
                else -> post(gson.toJson(body ?: emptyMap<String, Any>()).toRequestBody(json))
            }
        }.build()
        return runCatching { http.newCall(req).execute().use { Http(it.code, it.body?.string().orEmpty()) } }
            .onFailure { LogUtil.w(AppConfig.TAG, "Shpun account: unreachable (${it.javaClass.simpleName})") }.getOrNull()
    }
}
