package online.shpyn.easy.ui

import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.*
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.R
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import online.shpyn.easy.core.activation.ApkSigningBlock
import online.shpyn.easy.core.update.Release
import online.shpyn.easy.core.update.UpdatePolicy
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

private val client by lazy {
    OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .callTimeout(5, TimeUnit.MINUTES).build()
}
private val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
/** How often an open app looks for a new version by itself. */
internal const val CHECK_EVERY_S = 21600L

private fun PackageInfo.code() = if (Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong()
private fun PackageInfo.cert(): String {
    val signers = if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners else signatures
    return UpdatePolicy.hex(MessageDigest.getInstance("SHA-256").digest(requireNotNull(signers?.singleOrNull()).toByteArray()))
}

internal class UpdateClient(private val activity: android.content.Context, private val origin: String) {
    private val pm = activity.packageManager
    private val prefs = activity.getSharedPreferences("easy-updates", 0)
    private val current = pm.getPackageInfo(activity.packageName, flags)
    private val keys by lazy { activity.resources.getStringArray(R.array.easy_update_keys).associate {
        val (kid, hex) = it.split(":")
        require(hex.matches(Regex("[0-9a-f]{64}")))
        kid to hex.chunked(2).map { part -> part.toInt(16).toByte() }.toByteArray()
    } }

    fun checkNow(force: Boolean): Release? {
        val cached = File(activity.cacheDir,"easy-update.apk")
        if (cached.exists()) {
            val installed = prefs.getLong("downloaded",0) in 1..current.code()
            // An earlier updater did not record the version it staged.
            if (installed || cached.lastModified() < current.lastUpdateTime) cached.delete()
        }
        val now = System.currentTimeMillis() / 1000
        if (!force && now - prefs.getLong("checked", 0) in 0L until CHECK_EVERY_S) return null
        val release = fetch(now) ?: run {
            prefs.edit().putLong("checked", now).apply()
            return null
        }
        val available = release.available(current.code(), Build.VERSION.SDK_INT)
        val edit = prefs.edit().putLong("sequence",release.sequence).putString("digest",release.digest)
        if (!available) edit.putLong("checked",now)
        check(edit.commit())
        return release.takeIf { available }
    }

    /** Signed manifest, verified against the stored sequence; null when the server has no release (204). Writes nothing. */
    private fun fetch(now: Long): Release? {
        val request = Request.Builder().url("$origin/updates/stable/universal")
            .header("Cache-Control","no-cache").build()
        return client.newCall(request).execute().use { response ->
            if (response.code == 204) return null
            check(response.code == 200)
            val source = requireNotNull(response.body).source()
            check(!source.request(65537))
            requireNotNull(UpdatePolicy.verify(source.readByteArray(), keys, origin, current.cert(), now,
                prefs.getLong("sequence",0),prefs.getString("digest","").orEmpty()))
        }
    }

    /**
     * Background check (the worker, another process): the same verification, but it stores nothing in the
     * updater's state, so the screen's own check stays the only writer. The install path verifies again.
     */
    fun peek(): Release? = fetch(System.currentTimeMillis() / 1000)?.takeIf { it.available(current.code(), Build.VERSION.SDK_INT) }

    fun later() {
        prefs.edit().putLong("checked",System.currentTimeMillis()/1000).apply()
    }

    suspend fun prepare(release: Release): Uri {
        val file = File(activity.cacheDir, "easy-update.apk")
        val tmp = File.createTempFile("verified-", ".apk", activity.cacheDir)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val request = Request.Builder().url(release.url).build()
            client.newCall(request).execute().use { response ->
                check(response.code == 200)
                val body = requireNotNull(response.body)
                check(body.contentLength() == release.size)
                body.byteStream().use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(65536)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buf)
                            if (count == -1) break
                            digest.update(buf,0,count)
                            out.write(buf,0,count)
                        }
                    }
                }
            }
            check(tmp.length() == release.size && UpdatePolicy.hex(digest.digest()) == release.sha256)
            check(ApkSigningBlock.readValue(tmp) == null)
            val apk = requireNotNull(pm.getPackageArchiveInfo(tmp.path, flags))
            check(apk.packageName == current.packageName && apk.cert() == current.cert())
            check(apk.code() == release.version && apk.versionName == release.name)
            check(apk.applicationInfo?.minSdkVersion?.toLong() == release.minSdk)
            // A halt or replacement while downloading invalidates this download.
            check(checkNow(true) == release)
            check(tmp.renameTo(file))
            prefs.edit().putLong("downloaded",release.version).apply()
            return FileProvider.getUriForFile(activity, activity.packageName + ".cache", file)
        } finally { tmp.delete() }
    }
}

@Composable
internal fun EasyMainActivity.UpdatePrompt(blocked: Boolean, request: Int, onMessage: (Int) -> Unit) {
    val origin = getString(R.string.easy_update_origin)
    if (!origin.startsWith("https://") || resources.getStringArray(R.array.easy_update_keys).isEmpty()) return
    val updater = remember { UpdateClient(this, origin) }
    var offer by remember { mutableStateOf<Release?>(null) }
    var busy by remember { mutableStateOf(false) }
    var permission by remember { mutableStateOf(false) }
    // Shown in the dialog once installs from Shpun Easy were asked for and are still not allowed.
    var askedPermission by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val install: () -> Unit = {
        val next = offer
        if (!busy && next != null) {
            busy = true
            scope.launch {
                try {
                    val uri = withContext(Dispatchers.IO) { updater.prepare(next) }
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                        startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    }
                    offer = null
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { offer = null; onMessage(R.string.easy_update_failed) }
                finally { busy = false }
            }
        }
    }
    var consumed by remember { mutableIntStateOf(0) }
    LaunchedEffect(updater, request) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (permission) {
                permission = false
                if (Build.VERSION.SDK_INT < 26 || packageManager.canRequestPackageInstalls()) install()
            } else if (!busy && offer == null) {
                val manual = consumed != request
                consumed = request
                val result = withContext(Dispatchers.IO) { runCatching { updater.checkNow(manual) } }
                offer = result.getOrNull()
                if (manual && offer == null) onMessage(if (result.isSuccess) R.string.easy_update_none else R.string.easy_update_failed)
                // Left open for hours (a phone on a stand): look again now and then, without being asked.
                while (offer == null) {
                    delay(CHECK_EVERY_S * 1000)
                    if (!busy) offer = withContext(Dispatchers.IO) { runCatching { updater.checkNow(false) }.getOrNull() }
                }
            }
        }
    }
    val release = offer ?: return
    if (blocked) return
    val close = { updater.later(); offer = null; askedPermission = false }
    AlertDialog(onDismissRequest = { if (!busy) close() },
        containerColor = Color(0xFF161B26),
        title = { Text(getString(R.string.easy_update_available, release.name), fontSize = 22.sp, color = ShpunColors.Text, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Notice(getString(if (busy) R.string.easy_update_wait else R.string.easy_update_body), NoticeKind.INFO, announce = false)
                if (askedPermission && !busy) Notice(getString(R.string.easy_update_permission), NoticeKind.WARNING)
            }
        },
        confirmButton = { TextButton(enabled = !busy, modifier = Modifier.heightIn(min = 56.dp), onClick = {
            if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
                permission = true
                askedPermission = true
                runCatching { startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:$packageName"))) }
                    .onFailure { permission = false }
            } else install()
        }) { Text(getString(R.string.easy_update_install), fontSize = 19.sp, color = ShpunColors.Ok, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(enabled = !busy, modifier = Modifier.heightIn(min = 56.dp), onClick = close) {
            Text(getString(R.string.easy_update_later), fontSize = 19.sp, color = ShpunColors.Text) } })
}
