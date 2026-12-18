package online.shpyn.easy.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import online.shpyn.easy.core.bundle.BundleSummary
import online.shpyn.easy.core.bundle.Traffic
import online.shpyn.easy.core.slots.SlotId
import online.shpyn.easy.core.slots.SlotProblem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ------------------------------------------------------------------ shared rows

@Composable
private fun GroupTitle(text: String) {
    Text(text, color = ShpunColors.Muted, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 6.dp, top = 10.dp, bottom = 2.dp))
}

@Composable
private fun SettingsRow(icon: ShpunIcon, title: String, subtitle: String? = null, tint: Color = ShpunColors.Accent2, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.13f))
                .border(1.dp, tint.copy(alpha = 0.4f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) { ShpunIconView(icon, tint, 24.dp) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = ShpunColors.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            subtitle?.let { Text(it, color = ShpunColors.Muted, fontSize = 16.sp) }
        }
        ShpunIconView(ShpunIcon.CHEVRON, ShpunColors.Muted, 22.dp, 2.4f)
    }
}

/** #4: an on/off setting; the whole row toggles, as a switch for TalkBack. */
@Composable
private fun SwitchRow(title: String, subtitle: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).toggleable(value = on, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(ShpunColors.Accent.copy(alpha = 0.13f))
                .border(1.dp, ShpunColors.Accent.copy(alpha = 0.4f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) { ShpunIconView(ShpunIcon.LIST, ShpunColors.Accent, 24.dp) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = ShpunColors.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = ShpunColors.Muted, fontSize = 16.sp)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = on, onCheckedChange = null)
    }
}

@Composable
private fun RowDivider() = Box(Modifier.fillMaxWidth().padding(start = 74.dp).height(1.dp).background(Color.White.copy(alpha = 0.07f)))

// ------------------------------------------------------------------ Settings

@Composable
fun SettingsScreen(
    state: EasyUiState,
    onSubscriptions: () -> Unit,
    onRefresh: () -> Unit,
    onCabinet: () -> Unit,
    onSupport: () -> Unit,
    onAdvanced: () -> Unit,
    onCheckUpdate: (() -> Unit)?,
    onLicenses: () -> Unit,
    onSourceCode: () -> Unit,
) {
    TopBar(stringResource(R.string.easy_settings), showLogo = false)
    // Pinned under the title: the result stays in sight wherever the list is scrolled.
    state.messageRes?.let { res ->
        LiveNotice(stringResource(res, state.messageSlot?.let { slotName(it) } ?: ""), messageKind(res), Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp))
    }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        GroupTitle(stringResource(R.string.easy_group_subs))
        Card {
            val subtitle = state.bundle?.let { it.title ?: stringResource(R.string.easy_bundle_default_title) }
                ?: stringResource(R.string.easy_no_subs_title)
            SettingsRow(ShpunIcon.SUBS, stringResource(R.string.easy_subs_manage), subtitle, onClick = onSubscriptions)
            RowDivider()
            SettingsRow(ShpunIcon.REFRESH, stringResource(R.string.easy_refresh), onClick = onRefresh)
        }
        GroupTitle(stringResource(R.string.easy_group_account))
        Card {
            SettingsRow(ShpunIcon.HOME, stringResource(R.string.easy_cabinet_title), stringResource(R.string.easy_cabinet_hint), tint = ShpunColors.Accent, onClick = onCabinet)
        }
        GroupTitle(stringResource(R.string.easy_group_help))
        Card {
            SettingsRow(ShpunIcon.CHAT, stringResource(R.string.easy_support), stringResource(R.string.easy_support_hint), tint = ShpunColors.Ok, onClick = onSupport)
            RowDivider()
            SettingsRow(ShpunIcon.SLIDERS, stringResource(R.string.easy_advanced_settings), stringResource(R.string.easy_advanced_settings_hint), tint = ShpunColors.Accent, onClick = onAdvanced)
        }
        GroupTitle(stringResource(R.string.easy_group_about))
        Card {
            onCheckUpdate?.let {
                SettingsRow(ShpunIcon.REFRESH, stringResource(R.string.easy_update_check), tint = ShpunColors.Info, onClick = it)
                RowDivider()
            }
            SettingsRow(ShpunIcon.INFO, stringResource(R.string.easy_licenses), tint = ShpunColors.Info, onClick = onLicenses)
            RowDivider()
            SettingsRow(ShpunIcon.CODE, stringResource(R.string.easy_source_code), tint = ShpunColors.Info, onClick = onSourceCode)
        }
        Text(stringResource(R.string.easy_version, BuildConfig.VERSION_NAME), color = ShpunColors.Muted, fontSize = 16.sp,
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp), textAlign = TextAlign.Center)
        state.lastExit?.let { ExitChip(it) }
    }
}

/** #57: the last crash of the app, so the owner can tell support when and where it happened. */
@Composable
private fun ExitChip(record: online.shpyn.easy.core.diag.ExitRecord) {
    val time = remember(record.timeMs) {
        java.text.SimpleDateFormat("dd.MM HH:mm", java.util.Locale.getDefault()).format(java.util.Date(record.timeMs))
    }
    val where = stringResource(when (record.process) {
        online.shpyn.easy.core.diag.ExitRecord.Process.APP -> R.string.easy_exit_app
        online.shpyn.easy.core.diag.ExitRecord.Process.VPN -> R.string.easy_exit_vpn
        online.shpyn.easy.core.diag.ExitRecord.Process.TASKS -> R.string.easy_exit_tasks
        online.shpyn.easy.core.diag.ExitRecord.Process.OTHER -> R.string.easy_exit_other
    })
    val what = stringResource(when (record.reason) {
        online.shpyn.easy.core.diag.ExitRecord.CRASH -> R.string.easy_exit_crash
        online.shpyn.easy.core.diag.ExitRecord.CRASH_NATIVE -> R.string.easy_exit_crash_native
        online.shpyn.easy.core.diag.ExitRecord.ANR -> R.string.easy_exit_anr
        else -> R.string.easy_exit_killed
    })
    val text = stringResource(R.string.easy_exit_last, time, where, what) + (record.exception?.let { " · $it" } ?: "")
    Box(Modifier.fillMaxWidth().padding(bottom = 16.dp), contentAlignment = Alignment.Center) {
        StatusChip(text, ShpunColors.Warn, dot = false, wrap = true)
    }
}

// ------------------------------------------------------------------ Advanced

/** "Расширенные настройки": things an ordinary user never needs. Shpun routing (#4) and the v2rayNG screens. */
@Composable
fun AdvancedScreen(state: EasyUiState, onBack: () -> Unit, onRouting: (Boolean) -> Unit, onV2rayNg: () -> Unit, onSplit: () -> Unit = {}) {
    TopBar(stringResource(R.string.easy_advanced_settings), showLogo = false, onBack = onBack)
    state.messageRes?.let { res ->
        LiveNotice(stringResource(res, state.messageSlot?.let { slotName(it) } ?: ""), messageKind(res), Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp))
    }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Notice(stringResource(R.string.easy_advanced_warning), NoticeKind.WARNING, announce = false)
        GroupTitle(stringResource(R.string.easy_group_routing))
        Card {
            SwitchRow(stringResource(R.string.easy_routing), stringResource(if (state.routingOn) R.string.easy_routing_on_hint else R.string.easy_routing_off_hint),
                state.routingOn, onRouting)
            RowDivider()
            // #62: next to routing and available whatever the routing switch says.
            SettingsRow(ShpunIcon.SLIDERS, stringResource(R.string.easy_split_title), splitSummary(state.directApps), onClick = onSplit)
        }
        GroupTitle(stringResource(R.string.easy_group_expert))
        Card {
            SettingsRow(ShpunIcon.CODE, stringResource(R.string.easy_advanced), stringResource(R.string.easy_advanced_hint), tint = ShpunColors.Accent, onClick = onV2rayNg)
        }
        Spacer(Modifier.height(16.dp))
    }
}

// ------------------------------------------------------------------ Subscriptions

@Composable
fun SubscriptionsScreen(
    state: EasyUiState,
    onBack: () -> Unit,
    onImport: (String) -> Unit,
    onScan: () -> Unit,
    onRefresh: () -> Unit,
    onDelete: () -> Unit,
    onSendCode: (String) -> Unit,
    onDeviceRefresh: () -> Unit,
    onCabinet: () -> Unit,
    onSwitch: (String) -> Unit,
    onDeleteOther: (String) -> Unit,
) {
    var importing by rememberSaveable { mutableStateOf(false) }
    var switchTo by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteOther by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    // A-022: on a phone with a subscription the code stays hidden until the user wants to add another one.
    var adding by rememberSaveable { mutableStateOf(false) }
    val bundle = state.bundle
    val collapse = (bundle != null && adding)
    // #32: Back (system or the top arrow) folds an opened "add" form first; the next Back leaves the screen.
    androidx.activity.compose.BackHandler(enabled = collapse) { adding = false }
    TopBar(stringResource(R.string.easy_subs_title), showLogo = false, onBack = { if (collapse) adding = false else onBack() })
    // Pinned under the title: the result stays in sight wherever the list is scrolled.
    state.messageRes?.let { res ->
        LiveNotice(stringResource(res, state.messageSlot?.let { slotName(it) } ?: ""), messageKind(res), Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp))
    }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (bundle != null) {
            BundleCard(state, bundle, onRefresh = onRefresh, onDelete = { deleting = true })
        }
        if (state.others.isNotEmpty()) {
            Text(stringResource(R.string.easy_other_subs), color = ShpunColors.Muted, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 8.dp, start = 4.dp))
            for (other in state.others) {
                OtherBundleCard(state, other, onChoose = { switchTo = other.id }, onDelete = { deleteOther = other.id })
            }
        }
        // #38: opening and folding the add form is a short size change, not a jump.
        Column(Modifier.fillMaxWidth().animateContentSize(motion<androidx.compose.ui.unit.IntSize>(220)), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (bundle == null || adding) {
                RecoveryCard(
                    state,
                    stringResource(if (bundle == null) R.string.easy_no_subs_title else R.string.easy_add_new_sub),
                    onSendCode, onDeviceRefresh, onHelp = null, onOtherWays = null, onCabinet = onCabinet,
                    onCollapse = if (bundle != null) ({ adding = false }) else null,
                )
                // Other ways fill a mode that is not on the phone; a complete subscription has none.
                if (state.slots.values.any { !it.configured }) {
                    WideButton(stringResource(R.string.easy_add_link), onClick = { importing = true })
                    WideButton(stringResource(R.string.easy_add_qr), onClick = onScan)
                }
            } else {
                WideButton(stringResource(R.string.easy_add_new_sub), primary = false, onClick = { adding = true })
            }
        }
        Spacer(Modifier.height(8.dp))
    }
    switchTo?.let { id ->
        ConfirmDialog(
            title = stringResource(R.string.easy_switch_title), text = stringResource(R.string.easy_switch_text),
            confirm = stringResource(R.string.easy_choose), danger = false,
            onConfirm = { onSwitch(id); switchTo = null }, onDismiss = { switchTo = null },
        )
    }
    deleteOther?.let { id ->
        ConfirmDialog(
            title = stringResource(R.string.easy_delete_title), text = stringResource(R.string.easy_delete_other_text),
            confirm = stringResource(R.string.easy_delete), danger = true,
            onConfirm = { onDeleteOther(id); deleteOther = null }, onDismiss = { deleteOther = null },
        )
    }
    if (importing) ImportDialog(onDismiss = { importing = false }) { onImport(it); importing = false }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            containerColor = Color(0xFF161B26),
            title = { Text(stringResource(R.string.easy_delete_title), fontSize = 22.sp, color = ShpunColors.Text, fontWeight = FontWeight.Bold) },
            text = { Notice(stringResource(R.string.easy_delete_text), NoticeKind.WARNING, announce = false) },
            confirmButton = {
                TextButton(onClick = { onDelete(); deleting = false }, modifier = Modifier.heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.easy_delete), fontSize = 19.sp, color = ShpunColors.Danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = false }, modifier = Modifier.heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.easy_cancel), fontSize = 19.sp, color = ShpunColors.Text)
                }
            },
        )
    }
}

/**
 * The subscription in use on this phone (#29). Management view only: name, status and term; traffic lives on
 * the Home screen. No keys or links.
 */
@Composable
private fun BundleCard(state: EasyUiState, bundle: BundleSummary, onRefresh: () -> Unit, onDelete: () -> Unit) {
    val now = System.currentTimeMillis() / 1000
    val configured = state.slots.values.filter { it.configured }
    val notLoaded = configured.isNotEmpty() && configured.none { it.problem(now) == null }
    // #32: the most recent successful update of either mode, with the panel's period.
    val update = state.updates.values.maxByOrNull { it.lastUpdatedMs }
    SubscriptionTile(
        title = bundle.title ?: stringResource(R.string.easy_bundle_default_title),
        status = subStatus(bundle.expiresAt, now, notLoaded),
        expiresAt = bundle.expiresAt, now = now, current = true,
        updated = update?.let { u ->
            val last = if (u.lastUpdatedMs > 0) SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(u.lastUpdatedMs))
                else stringResource(R.string.easy_never_updated)
            val period = if (!u.auto) stringResource(R.string.easy_auto_update_off) else stringResource(R.string.easy_update_period, formatPeriod(u.intervalMinutes))
            last to period
        },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            WideButton(
                stringResource(if (state.busy) R.string.easy_testing_update else R.string.easy_update),
                Modifier.weight(1f), enabled = !state.busy, onClick = onRefresh,
            )
            DangerButton(stringResource(R.string.easy_delete), Modifier.weight(1f), onClick = onDelete)
        }
    }
}

/** A subscription stored on the phone but not in use (#31): name, status and term; choose or delete. */
@Composable
private fun OtherBundleCard(state: EasyUiState, other: OtherBundle, onChoose: () -> Unit, onDelete: () -> Unit) {
    val s = other.summary
    val now = System.currentTimeMillis() / 1000
    SubscriptionTile(
        title = s.title ?: stringResource(R.string.easy_bundle_default_title),
        status = subStatus(s.expiresAt, now, notLoaded = false),
        expiresAt = s.expiresAt, now = now, current = false, updated = null,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            WideButton(
                stringResource(if (state.switching == other.id) R.string.easy_switch_checking else R.string.easy_choose),
                Modifier.weight(1f), primary = true, enabled = !state.busy, onClick = onChoose,
            )
            DangerButton(stringResource(R.string.easy_delete), Modifier.weight(1f), onClick = onDelete)
        }
    }
}

internal fun dayCountRes(n: Int): Int = when {
    n % 10 == 1 && n % 100 != 11 -> R.string.easy_days_one
    n % 10 in 2..4 && n % 100 !in 12..14 -> R.string.easy_days_few
    else -> R.string.easy_days_many
}

internal enum class SubStatus(val res: Int, val color: Color) {
    ACTIVE(R.string.easy_status_active, ShpunColors.Ok),
    ENDING(R.string.easy_status_ending, ShpunColors.Warn),
    EXPIRED(R.string.easy_status_expired, ShpunColors.Danger),
    NOT_LOADED(R.string.easy_status_not_loaded, ShpunColors.Warn),
}

internal fun subStatus(expiresAt: Long?, now: Long, notLoaded: Boolean): SubStatus = when {
    expiresAt != null && expiresAt <= now -> SubStatus.EXPIRED
    notLoaded -> SubStatus.NOT_LOADED
    expiresAt != null && expiresAt - now < 3 * 86_400 -> SubStatus.ENDING
    else -> SubStatus.ACTIVE
}

/**
 * One subscription as a framed tile: an icon badge, the name, status chips, then a framed panel of
 * label/value rows (term, days left, last update) and the actions.
 */
@Composable
private fun SubscriptionTile(
    title: String,
    status: SubStatus,
    expiresAt: Long?,
    now: Long,
    current: Boolean,
    updated: Pair<String, String>?,
    actions: @Composable () -> Unit,
) {
    Card(border = if (current) ShpunColors.Accent2.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.10f)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val badge = RoundedCornerShape(16.dp)
                Box(
                    Modifier.size(52.dp).clip(badge)
                        .background(if (current) AccentBrush else androidx.compose.ui.graphics.SolidColor(Color.White.copy(alpha = 0.06f)))
                        .border(1.dp, Color.White.copy(alpha = if (current) 0f else 0.12f), badge),
                    contentAlignment = Alignment.Center,
                ) { ShpunIconView(ShpunIcon.SUBS, if (current) OnAccent else ShpunColors.Accent2, 28.dp) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(title, color = ShpunColors.Text, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusChip(stringResource(status.res), status.color, dot = true)
                        if (current) StatusChip(stringResource(R.string.easy_on_this_phone), ShpunColors.Accent2, dot = false)
                    }
                }
            }
            val panel = RoundedCornerShape(14.dp)
            Column(
                Modifier.fillMaxWidth().clip(panel).background(Color.White.copy(alpha = 0.04f))
                    .border(1.dp, Color.White.copy(alpha = 0.08f), panel).padding(horizontal = 14.dp, vertical = 4.dp),
            ) {
                val date = expiresAt?.let { SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date(it * 1000)) }
                InfoRow(stringResource(R.string.easy_term_label), date?.let { stringResource(R.string.easy_sub_until, it) } ?: stringResource(R.string.easy_term_unknown),
                    if (status == SubStatus.EXPIRED) ShpunColors.Danger else ShpunColors.Text)
                if (expiresAt != null && expiresAt > now) {
                    val days = ((expiresAt - now) / 86_400).toInt()
                    InfoDivider()
                    InfoRow(stringResource(R.string.easy_left_label), stringResource(dayCountRes(days), days),
                        if (status == SubStatus.ENDING) ShpunColors.Warn else ShpunColors.Text)
                }
                updated?.let { (last, period) ->
                    InfoDivider()
                    InfoRow(stringResource(R.string.easy_updated_label), last, ShpunColors.Text, period)
                }
            }
            actions()
        }
    }
}

@Composable
internal fun StatusChip(text: String, color: Color, dot: Boolean, wrap: Boolean = false) {
    // [wrap]: a longer text (status with a date) goes on to a second line with a large font instead of being cut.
    val shape = if (wrap) RoundedCornerShape(16.dp) else CircleShape
    Row(
        Modifier.clip(shape).background(color.copy(alpha = 0.12f)).border(1.dp, color.copy(alpha = 0.55f), shape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot) { Box(Modifier.size(8.dp).clip(CircleShape).background(color)); Spacer(Modifier.width(6.dp)) }
        Text(text, color = color, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = if (wrap) 3 else 1)
    }
}

@Composable
internal fun InfoRow(label: String, value: String, valueColor: Color, note: String? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        // A short value (date, amount) never breaks in the middle; with a large font the label wraps instead.
        val short = value.length <= 14
        Text(label, Modifier.weight(1f), color = ShpunColors.Muted, fontSize = 17.sp, maxLines = 2)
        Spacer(Modifier.width(12.dp))
        Column(if (short) Modifier else Modifier.weight(1.3f), horizontalAlignment = Alignment.End) {
            Text(value, color = valueColor, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, softWrap = !short, maxLines = if (short) 1 else Int.MAX_VALUE)
            note?.let { Text(it, color = ShpunColors.Muted, fontSize = 15.sp, textAlign = TextAlign.End) }
        }
    }
}

/** Framed panel for label/value rows. */
@Composable
internal fun InfoPanel(content: @Composable ColumnScope.() -> Unit) {
    val panel = RoundedCornerShape(14.dp)
    Column(
        Modifier.fillMaxWidth().clip(panel).background(Color.White.copy(alpha = 0.04f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), panel).padding(horizontal = 14.dp, vertical = 4.dp),
        content = content,
    )
}

/** Rounded icon badge: gradient when [strong], otherwise a quiet tinted square. */
@Composable
internal fun IconBadge(icon: ShpunIcon, tint: Color = ShpunColors.Accent2, strong: Boolean = false, size: Int = 52) {
    val badge = RoundedCornerShape(16.dp)
    Box(
        Modifier.size(size.dp).clip(badge)
            .background(if (strong) AccentBrush else androidx.compose.ui.graphics.SolidColor(tint.copy(alpha = 0.12f)))
            .border(1.dp, if (strong) Color.Transparent else tint.copy(alpha = 0.35f), badge),
        contentAlignment = Alignment.Center,
    ) { ShpunIconView(icon, if (strong) OnAccent else tint, (size * 0.54f).dp) }
}

@Composable
internal fun InfoDivider() = Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.07f)))

@Composable
private fun ConfirmDialog(title: String, text: String, confirm: String, danger: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF161B26),
        title = { Text(title, fontSize = 22.sp, color = ShpunColors.Text, fontWeight = FontWeight.Bold) },
        text = { Notice(text, if (danger) NoticeKind.WARNING else NoticeKind.INFO, announce = false) },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.heightIn(min = 56.dp)) {
                Text(confirm, fontSize = 19.sp, color = if (danger) ShpunColors.Danger else ShpunColors.Accent2, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 56.dp)) {
                Text(stringResource(R.string.easy_cancel), fontSize = 19.sp, color = ShpunColors.Text)
            }
        },
    )
}

/** Term of the whole subscription; a mode that does not work is named only when the other one does. */
@Composable
internal fun bundleTermLine(state: EasyUiState, bundle: BundleSummary, now: Long): Pair<String, Color> {
    val exp = bundle.expiresAt
    if (exp != null && exp <= now) return stringResource(R.string.easy_slot_expired) to ShpunColors.Danger
    val configured = state.slots.values.filter { it.configured }
    if (configured.isNotEmpty() && configured.none { it.problem(now) == null }) return stringResource(R.string.easy_slot_not_loaded) to ShpunColors.Warn
    if (exp == null) return stringResource(R.string.easy_slot_ok) to ShpunColors.Ok
    val days = ((exp - now) / 86_400).toInt().coerceAtLeast(0)
    val date = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date(exp * 1000))
    return (stringResource(R.string.easy_sub_until, date) + " · " + stringResource(daysLeftRes(days), days)) to
        (if (days < 3) ShpunColors.Warn else ShpunColors.Ok)
}

/** Panel period in words: "1 ч", "6 ч", "30 мин", "1 ч 30 мин". */
internal fun formatPeriod(minutes: Long): String {
    val h = minutes / 60
    val m = minutes % 60
    return listOfNotNull(h.takeIf { it > 0 }?.let { "$it ч" }, m.takeIf { it > 0 || h == 0L }?.let { "$it мин" }).joinToString(" ")
}

/** "7,4 МБ", "10 ГБ": binary units with Russian names, one decimal below 10. */
internal fun formatBytes(bytes: Long): String {
    val units = listOf("Б", "КБ", "МБ", "ГБ", "ТБ")
    var v = bytes.toDouble()
    var i = 0
    while (v >= 1024 && i < units.lastIndex) { v /= 1024; i++ }
    val text = if (i == 0) String.format(Locale("ru"), "%.0f", v)
        else String.format(Locale("ru"), "%.1f", v).removeSuffix(",0") // 9,99 -> "10", not "10,0"
    return "$text ${units[i]}"
}

@Composable
private fun DangerButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier.heightIn(min = 64.dp).clip(shape).background(ShpunColors.Danger.copy(alpha = 0.08f))
            .border(1.dp, ShpunColors.Danger.copy(alpha = 0.55f), shape).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        ShpunIconView(ShpunIcon.TRASH, ShpunColors.Danger, 22.dp)
        Spacer(Modifier.width(8.dp))
        Text(text, color = ShpunColors.Danger, fontSize = 19.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ImportDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF161B26),
        title = { Text(stringResource(R.string.easy_add_link), fontSize = 20.sp, color = ShpunColors.Text, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, singleLine = true,
                    label = { Text(stringResource(R.string.easy_link_hint), fontSize = 16.sp) },
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 18.sp, color = ShpunColors.Text),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ShpunColors.Accent2, unfocusedBorderColor = ShpunColors.Muted),
                    modifier = Modifier.fillMaxWidth(),
                )
                WideButton(stringResource(R.string.easy_paste_clipboard)) { clipboard.getText()?.text?.trim()?.let { text = it } }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(text) }, enabled = text.isNotBlank(), modifier = Modifier.heightIn(min = 56.dp)) {
                Text(stringResource(R.string.easy_save), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = ShpunColors.Accent2)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.easy_cancel), fontSize = 19.sp, color = ShpunColors.Text) }
        },
    )
}
