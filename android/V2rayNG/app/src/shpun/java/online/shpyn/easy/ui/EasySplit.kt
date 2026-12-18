package online.shpyn.easy.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import online.shpyn.easy.core.split.SplitApps

/** #62: apps sent straight to the network, without the VPN; kept on the phone only. */
object EasySplit {
    fun direct(): Set<String> = MmkvManager.decodeSettingsStringSet(AppConfig.PREF_SHPUN_DIRECT_APPS).orEmpty().toSet()

    fun save(apps: Set<String>) {
        MmkvManager.encodeSettings(AppConfig.PREF_SHPUN_DIRECT_APPS, apps.toMutableSet())
    }

    /**
     * Android blocks traffic outside the VPN ("Блокировать соединения без VPN"): an app sent direct then has
     * no internet at all. The VPN service records it when it starts; the system setting is read as well, as it
     * may be switched on while the VPN runs. Android 12+ refuses that read to apps (SecurityException, checked on
     * API 35): there the record decides, so a change made while the VPN runs shows after the next reconnect.
     */
    fun lockdown(context: android.content.Context): Boolean {
        if (MmkvManager.decodeSettingsBool(AppConfig.PREF_SHPUN_VPN_LOCKDOWN)) return true
        return runCatching {
            val cr = context.contentResolver
            Settings.Secure.getInt(cr, "always_on_vpn_lockdown", 0) == 1 &&
                Settings.Secure.getString(cr, "always_on_vpn_app") == context.packageName
        }.getOrDefault(false)
    }

    fun load(pm: PackageManager, direct: Set<String>): List<SplitApps.App> {
        val self = BuildConfig.APPLICATION_ID
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val launchable = pm.queryIntentActivities(launcher, 0).map { it.activityInfo.applicationInfo }
        val installedDirect = direct.mapNotNull { pkg -> runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() }
        fun app(info: android.content.pm.ApplicationInfo) = SplitApps.App(info.packageName, info.loadLabel(pm).toString())
        return SplitApps.candidates(launchable.map(::app), installedDirect.map(::app), self)
    }
}

/** Russian plural for "N приложений", chosen in code like the day counts. */
private fun appCountRes(n: Int): Int = when {
    n % 10 == 1 && n % 100 != 11 -> R.string.easy_split_apps_one
    n % 10 in 2..4 && n % 100 !in 12..14 -> R.string.easy_split_apps_few
    else -> R.string.easy_split_apps_many
}

@Composable
internal fun splitSummary(count: Int): String =
    if (count == 0) stringResource(R.string.easy_split_hint) else stringResource(R.string.easy_split_count, stringResource(appCountRes(count), count))

/**
 * #62 Настройки → Расширенные настройки → Раздельное туннелирование. The switches change a draft; one
 * "Сохранить" stores it and reconnects the running VPN once. Back with unsaved changes asks first.
 */
@Composable
fun ColumnScope.SplitTunnelScreen(running: Boolean, onBack: () -> Unit, onSave: (Set<String>) -> Unit) {
    val context = LocalContext.current
    var saved by remember { mutableStateOf(EasySplit.direct()) }
    var draft by rememberSaveable { mutableStateOf(ArrayList(saved)) }
    val draftSet = draft.toSet()
    val dirty = draftSet != saved
    val conflict = remember(draftSet) {
        com.v2ray.ang.util.PerAppPlan.plan(
            BuildConfig.APPLICATION_ID,
            MmkvManager.decodeSettingsBool(AppConfig.PREF_PER_APP_PROXY),
            MmkvManager.decodeSettingsBool(AppConfig.PREF_BYPASS_APPS),
            MmkvManager.decodeSettingsStringSet(AppConfig.PREF_PER_APP_PROXY_SET).orEmpty(),
            draftSet,
        ).conflict
    }
    var query by rememberSaveable { mutableStateOf("") }
    var result by remember { mutableStateOf<Int?>(null) }
    var asking by rememberSaveable { mutableStateOf(false) }
    val pinned = remember { saved }
    val apps by produceState<List<SplitApps.App>?>(null) {
        value = withContext(Dispatchers.IO) { EasySplit.load(context.packageManager, saved) }
    }
    val lockdown = remember { EasySplit.lockdown(context) }
    val save = {
        val installed = apps?.map { it.pkg }?.toSet() ?: draftSet
        val clean = SplitApps.cleaned(draftSet, installed, BuildConfig.APPLICATION_ID)
        onSave(clean)
        saved = clean
        draft = ArrayList(clean)
        result = if (running) R.string.easy_split_saved_reconnect else R.string.easy_split_saved
    }

    BackHandler(enabled = dirty) { asking = true }
    TopBar(stringResource(R.string.easy_split_title), showLogo = false, onBack = { if (dirty) asking = true else onBack() })
    result?.let { LiveNotice(stringResource(it), NoticeKind.SUCCESS, Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Notice(stringResource(R.string.easy_split_hint), NoticeKind.INFO, announce = false)
        if (conflict) Notice(stringResource(R.string.easy_split_conflict), NoticeKind.WARNING)
        if (lockdown && draftSet.isNotEmpty()) {
            Notice(stringResource(R.string.easy_split_lockdown), NoticeKind.WARNING, announce = false,
                title = stringResource(R.string.easy_split_lockdown_title))
            WideButton(stringResource(R.string.easy_split_open_vpn_settings)) {
                runCatching { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            label = { Text(stringResource(R.string.easy_split_search), fontSize = 16.sp) },
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 18.sp, color = ShpunColors.Text),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ShpunColors.Accent2, unfocusedBorderColor = ShpunColors.Muted),
            modifier = Modifier.fillMaxWidth(),
        )
        StatusChip(splitSummary(draftSet.size).takeIf { draftSet.isNotEmpty() } ?: stringResource(R.string.easy_split_none),
            if (draftSet.isEmpty()) ShpunColors.Green else ShpunColors.Accent2, dot = true, wrap = true)
    }
    val list = apps
    if (list == null) {
        Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp)) {
            Notice(stringResource(R.string.easy_split_loading), NoticeKind.INFO, announce = false)
        }
    } else {
        val shown = remember(list, query) { SplitApps.visible(list, query, pinned) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (shown.isEmpty()) item { Notice(stringResource(R.string.easy_split_nothing_found), NoticeKind.INFO, announce = false) }
            items(shown, key = { it.pkg }) { app ->
                val direct = app.pkg in draftSet
                AppRow(app, direct) { on ->
                    draft = ArrayList(if (on) draftSet + app.pkg else draftSet - app.pkg)
                    result = null
                }
            }
        }
    }
    // Shown only with something to save: a highlighted button that does nothing would confuse.
    if (dirty && list != null) Row(Modifier.fillMaxWidth().padding(16.dp)) {
        WideButton(stringResource(if (running) R.string.easy_split_save_reconnect else R.string.easy_save), primary = true, enabled = !conflict, onClick = save)
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            containerColor = androidx.compose.ui.graphics.Color(0xFF161B26),
            title = { Text(stringResource(R.string.easy_split_unsaved_title), fontSize = 22.sp, color = ShpunColors.Text, fontWeight = FontWeight.Bold) },
            text = { Notice(stringResource(R.string.easy_split_unsaved), NoticeKind.INFO, announce = false) },
            confirmButton = {
                TextButton(enabled = !conflict, onClick = { asking = false; save(); onBack() }, modifier = Modifier.heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.easy_save), fontSize = 19.sp, color = ShpunColors.Accent2, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { asking = false; draft = ArrayList(saved); onBack() }, modifier = Modifier.heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.easy_split_discard), fontSize = 19.sp, color = ShpunColors.Text)
                }
            },
        )
    }
}

/** One app; the whole row is a switch for TalkBack. On = the app goes without the VPN. */
@Composable
private fun AppRow(app: SplitApps.App, direct: Boolean, onChange: (Boolean) -> Unit) {
    Card {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 72.dp).toggleable(value = direct, role = Role.Switch, onValueChange = onChange)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(app.pkg)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(app.label, color = ShpunColors.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(stringResource(if (direct) R.string.easy_split_row_direct else R.string.easy_split_row_vpn),
                    color = if (direct) ShpunColors.Accent2 else ShpunColors.Muted, fontSize = 16.sp)
            }
            Spacer(Modifier.width(8.dp))
            Switch(checked = direct, onCheckedChange = null)
        }
    }
}

@Composable
private fun AppIcon(pkg: String) {
    val context = LocalContext.current
    val icon by produceState<ImageBitmap?>(null, pkg) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull()
        }
    }
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(ShpunColors.S2), contentAlignment = Alignment.Center) {
        icon?.let { Image(it, contentDescription = null, modifier = Modifier.size(40.dp)) }
    }
}
