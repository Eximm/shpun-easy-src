package online.shpyn.easy.ui

import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import online.shpyn.easy.core.account.CabinetState
import online.shpyn.easy.core.account.DeviceList
import online.shpyn.easy.core.account.DisplayName
import online.shpyn.easy.core.account.FlexSubscription
import online.shpyn.easy.core.account.NotificationPrefs
import online.shpyn.easy.core.account.Forecast
import online.shpyn.easy.core.account.NewsItem
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Currency
import java.util.Date
import java.util.Locale

/**
 * Owner cabinet (#33, #36), apart from the VPN controls. Signed out it shows only the way in; owner data comes
 * from the account API after the PKCE sign-in (contracts/account-api.md) and lives in [CabinetViewModel] memory.
 */
@Composable
fun CabinetScreen(
    ui: CabinetUi,
    onBack: () -> Unit,
    onSignIn: () -> Unit,
    onOpenShpunApp: () -> Unit,
    onRetry: () -> Unit,
    onRename: (FlexSubscription, String) -> Unit,
    onDevices: (Long) -> Unit,
    onPrefs: (NotificationPrefs) -> Unit,
    onSignOut: () -> Unit,
    onAddToPhone: ((Long) -> Unit)? = null,
) {
    TopBar(stringResource(R.string.easy_cabinet_title), showLogo = false, onBack = onBack)
    // The result of an action stays in sight under the title, wherever in the list the action was.
    ui.messageRes?.let { LiveNotice(stringResource(it), ui.messageKind, Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val signIn = if (ui.enabled) onSignIn else onOpenShpunApp
        val signInText = stringResource(if (ui.enabled) R.string.easy_cabinet_sign_in else R.string.easy_open_cabinet)
        when (val state = ui.state) {
            CabinetState.SignedOut -> InfoCard(
                stringResource(R.string.easy_cabinet_signed_out_title),
                stringResource(if (ui.enabled) R.string.easy_cabinet_sign_in_text else R.string.easy_cabinet_signed_out_text),
                signInText, !ui.busy, signIn,
            )
            CabinetState.SessionEnded -> InfoCard(
                stringResource(R.string.easy_cabinet_ended_title), stringResource(R.string.easy_cabinet_ended_text), signInText, !ui.busy, signIn,
            )
            CabinetState.Loading -> Notice(stringResource(R.string.easy_cabinet_loading), NoticeKind.INFO, announce = false)
            is CabinetState.Unavailable -> {
                Notice(stringResource(R.string.easy_cabinet_unavailable), NoticeKind.WARNING)
                state.last?.let { ReadyContent(it) }
                WideButton(stringResource(R.string.easy_update), enabled = !ui.busy, onClick = onRetry)
            }
            is CabinetState.Ready -> ReadyContent(state)
        }
        if (ui.state is CabinetState.Ready || ui.state is CabinetState.Unavailable) {
            SubscriptionsBlock(ui, onRename, onDevices, onAddToPhone)
            ui.prefs?.let { PrefsCard(it, onPrefs) }
            WideButton(stringResource(R.string.easy_cabinet_sign_out), enabled = !ui.busy, onClick = onSignOut)
            Notice(stringResource(R.string.easy_cabinet_sign_out_hint), NoticeKind.INFO, announce = false)
        }
    }
}

@Composable
private fun InfoCard(title: String, text: String, action: String, enabled: Boolean, onAction: () -> Unit) {
    Card {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, color = ShpunColors.Text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            Notice(text, NoticeKind.INFO, announce = false)
            WideButton(action, primary = true, enabled = enabled, onClick = onAction)
        }
    }
}

@Composable
private fun ReadyContent(state: CabinetState.Ready) {
    ForecastCard(state.forecast)
    if (state.news.isNotEmpty()) {
        SectionTitle(stringResource(R.string.easy_cabinet_news))
        state.news.forEach { NewsCard(it) }
    }
}

@Composable
private fun SectionTitle(text: String) =
    Text(text, color = ShpunColors.Muted, fontSize = 18.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 4.dp, start = 4.dp).semantics { heading() })

/** #36: the owner's Flex subscriptions; a name is only a label, the plan and number stay visible next to it. */
@Composable
private fun SubscriptionsBlock(ui: CabinetUi, onRename: (FlexSubscription, String) -> Unit, onDevices: (Long) -> Unit, onAddToPhone: ((Long) -> Unit)?) {
    SectionTitle(stringResource(R.string.easy_cabinet_subscriptions))
    val list = ui.subscriptions
    when {
        list == null && ui.subscriptionsError -> Notice(stringResource(R.string.easy_cabinet_subs_unavailable), NoticeKind.WARNING)
        list == null -> Notice(stringResource(R.string.easy_cabinet_loading), NoticeKind.INFO, announce = false)
        list.isEmpty() -> Notice(stringResource(R.string.easy_cabinet_subs_empty), NoticeKind.INFO, announce = false)
        else -> {
            if (ui.subscriptionsError) Notice(stringResource(R.string.easy_cabinet_subs_stale), NoticeKind.WARNING)
            var editing by remember { mutableStateOf<FlexSubscription?>(null) }
            var adding by remember { mutableStateOf<FlexSubscription?>(null) }
            list.forEach { sub ->
                FlexCard(sub, ui.devices[sub.usi], ui.busy, onEdit = { editing = sub }, onDevices = { onDevices(sub.usi) },
                    onAdd = onAddToPhone?.let { { adding = sub } })
            }
            editing?.let { sub -> RenameDialog(sub, onSave = { onRename(sub, it); editing = null }, onDismiss = { editing = null }) }
            adding?.let { sub -> AddToPhoneDialog(sub, onAdd = { onAddToPhone?.invoke(sub.usi); adding = null }, onDismiss = { adding = null }) }
        }
    }
}

@Composable
private fun FlexCard(sub: FlexSubscription, devices: DevicesView?, busy: Boolean, onEdit: () -> Unit, onDevices: () -> Unit, onAdd: (() -> Unit)?) {
    val plan = stringResource(R.string.easy_cabinet_plan_number, sub.title.ifBlank { stringResource(R.string.easy_cabinet_plan_unknown) }, sub.usi.toString())
    val active = sub.status.equals("active", ignoreCase = true)
    Card(border = Color.White.copy(alpha = 0.10f)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(ShpunIcon.SUBS)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(sub.displayName ?: plan, color = ShpunColors.Text, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold,
                        maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    if (sub.displayName != null) Text(plan, color = ShpunColors.Muted, fontSize = 16.sp)
                    StatusChip(stringResource(if (active) R.string.easy_status_active else R.string.easy_status_inactive),
                        if (active) ShpunColors.Ok else ShpunColors.Warn, dot = true)
                }
                val editLabel = stringResource(R.string.easy_name_edit)
                val shape = RoundedCornerShape(14.dp)
                Box(
                    Modifier.size(56.dp).clip(shape).background(ShpunColors.Accent2.copy(alpha = 0.10f))
                        .border(1.dp, ShpunColors.Accent2.copy(alpha = 0.40f), shape)
                        .clickable(enabled = !busy, role = Role.Button, onClick = onEdit)
                        .semantics { contentDescription = editLabel },
                    contentAlignment = Alignment.Center,
                ) { ShpunIconView(ShpunIcon.PENCIL, ShpunColors.Accent2, size = 26.dp) }
            }
            sub.expireAt?.let { InfoPanel { InfoRow(stringResource(R.string.easy_cabinet_paid_until_label), displayDate(it), ShpunColors.Text) } }
            // #39: an explicit action for this subscription only; nothing is added by itself.
            onAdd?.let { WideButton(stringResource(R.string.easy_import_button), primary = true, enabled = !busy, onClick = it) }
            WideButton(stringResource(if (devices == null) R.string.easy_devices_show else R.string.easy_devices_hide), onClick = onDevices)
            when (devices) {
                null -> {}
                DevicesView.Loading -> Notice(stringResource(R.string.easy_cabinet_loading), NoticeKind.INFO, announce = false)
                DevicesView.Unavailable -> Notice(stringResource(R.string.easy_devices_unavailable), NoticeKind.WARNING)
                is DevicesView.Loaded -> DevicesList(devices.list)
            }
        }
    }
}

@Composable
private fun DevicesList(d: DeviceList) {
    val limit = d.limit
    val count = if (limit != null) stringResource(R.string.easy_devices_count_limit, d.devices.size, limit)
        else stringResource(R.string.easy_devices_count, d.devices.size)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(count, color = ShpunColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp))
        if (d.devices.isEmpty()) Notice(stringResource(R.string.easy_devices_empty), NoticeKind.INFO, announce = false)
        d.devices.forEach { dev ->
            val shape = RoundedCornerShape(14.dp)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(shape).background(Color.White.copy(alpha = 0.04f))
                    .border(1.dp, Color.White.copy(alpha = 0.09f), shape).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ShpunIconView(ShpunIcon.PHONE, ShpunColors.Accent2, 24.dp)
                Spacer(Modifier.width(12.dp))
                Text(dev.model ?: stringResource(R.string.easy_devices_unknown_model), color = ShpunColors.Text, fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                dev.platform?.let { StatusChip(it, ShpunColors.Muted, dot = false) }
            }
        }
        if (d.partial) Notice(stringResource(R.string.easy_devices_partial), NoticeKind.WARNING, announce = false)
    }
}

/** Name, plan and number once more before anything happens; the working connection is not changed. */
@Composable
private fun AddToPhoneDialog(sub: FlexSubscription, onAdd: () -> Unit, onDismiss: () -> Unit) {
    val plan = stringResource(R.string.easy_cabinet_plan_number, sub.title.ifBlank { stringResource(R.string.easy_cabinet_plan_unknown) }, sub.usi.toString())
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ShpunColors.Surface,
        title = { Text(stringResource(R.string.easy_import_title), color = ShpunColors.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                InfoPanel {
                    Text(sub.displayName ?: plan, color = ShpunColors.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    if (sub.displayName != null) Text(plan, color = ShpunColors.Muted, fontSize = 16.sp)
                }
                Notice(stringResource(R.string.easy_import_text), NoticeKind.INFO, announce = false)
            }
        },
        confirmButton = { TextButton(onClick = onAdd, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.easy_import_confirm), fontSize = 18.sp, color = ShpunColors.Accent2, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.easy_cancel), fontSize = 18.sp, color = ShpunColors.Text) } },
    )
}

@Composable
private fun RenameDialog(sub: FlexSubscription, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(sub.displayName.orEmpty()) }
    val tooLong = DisplayName.normalize(text).isFailure
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ShpunColors.Surface,
        title = { Text(stringResource(R.string.easy_name_title), color = ShpunColors.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Notice(stringResource(R.string.easy_name_hint, sub.title, sub.usi.toString()), NoticeKind.INFO, announce = false)
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 19.sp, color = ShpunColors.Text),
                    isError = tooLong, modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ShpunColors.Accent2, unfocusedBorderColor = ShpunColors.Muted),
                )
                val n = text.trim().let { it.codePointCount(0, it.length) }
                Text(stringResource(R.string.easy_name_counter, n, DisplayName.MAX), color = if (tooLong) ShpunColors.Warn else ShpunColors.Muted, fontSize = 16.sp)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text) }, enabled = !tooLong, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.easy_name_save), fontSize = 18.sp, color = ShpunColors.Accent2) } },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.easy_cancel), fontSize = 18.sp, color = ShpunColors.Text) } },
    )
}

/** Optional notices only; service messages about the subscription cannot be switched off. */
@Composable
private fun PrefsCard(p: NotificationPrefs, onPrefs: (NotificationPrefs) -> Unit) {
    SectionTitle(stringResource(R.string.easy_prefs_title))
    Card {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            PrefRow(stringResource(R.string.easy_prefs_news), p.news) { onPrefs(p.copy(news = it)) }
            PrefRow(stringResource(R.string.easy_prefs_renewal), p.renewal) { onPrefs(p.copy(renewal = it)) }
            Notice(stringResource(R.string.easy_prefs_hint), NoticeKind.INFO, Modifier.padding(vertical = 8.dp), announce = false)
        }
    }
}

@Composable
private fun PrefRow(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).toggleable(value = on, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = ShpunColors.Text, fontSize = 18.sp, modifier = Modifier.weight(1f))
        Switch(checked = on, onCheckedChange = null)
    }
}

/** The account forecast; its date is the payment date, never the subscription term or the traffic reset. */
@Composable
private fun ForecastCard(f: Forecast) {
    val (color, chip) = when (f) {
        Forecast.Unknown -> ShpunColors.Muted to R.string.easy_cabinet_forecast_unknown
        is Forecast.Covered -> ShpunColors.Ok to R.string.easy_cabinet_covered
        is Forecast.TopUp -> ShpunColors.Warn to R.string.easy_cabinet_top_up_needed
    }
    Card(border = color.copy(alpha = 0.40f)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(ShpunIcon.WALLET, color)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.easy_cabinet_forecast), color = ShpunColors.Text, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold)
                    StatusChip(stringResource(chip), color, dot = true)
                }
            }
            if (f is Forecast.TopUp) InfoPanel {
                InfoRow(stringResource(R.string.easy_cabinet_amount), formatMoney(f), ShpunColors.Warn)
                InfoDivider()
                InfoRow(stringResource(R.string.easy_cabinet_pay_by), displayDate(f.date), ShpunColors.Text)
            }
            (f as? Forecast.Covered)?.date?.let { date -> InfoPanel {
                InfoRow(stringResource(R.string.easy_cabinet_next_payment), displayDate(date), ShpunColors.Text)
            } }
        }
    }
}

/** A news item or service message: plain text, never markup. */
@Composable
private fun NewsCard(item: NewsItem) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(shape).background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, ShpunColors.Info.copy(alpha = 0.35f), shape),
    ) {
        Box(Modifier.width(5.dp).fillMaxHeight().background(ShpunColors.Info))
        Row(Modifier.padding(14.dp)) {
            IconBadge(ShpunIcon.NEWS, ShpunColors.Info, size = 44)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusChip(SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date(item.ts * 1000)), ShpunColors.Info, dot = false)
                if (item.title.isNotBlank()) Text(item.title, color = ShpunColors.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                if (item.message.isNotBlank()) Text(item.message, color = ShpunColors.Text, fontSize = 17.sp)
            }
        }
    }
}

/** "300 ₽", "149,90 ₽": exact amount, no rounding up or down beyond the server's two decimals. */
internal fun formatMoney(f: Forecast.TopUp): String {
    val ru = Locale.forLanguageTag("ru-RU")
    val amount = f.amount.setScale(2, RoundingMode.UNNECESSARY.takeIf { f.amount.scale() <= 2 } ?: RoundingMode.HALF_UP)
    val pattern = if (amount.stripTrailingZeros().scale() <= 0) "#,##0" else "#,##0.00"
    val number = DecimalFormat(pattern, DecimalFormatSymbols(ru)).format(amount)
    val symbol = runCatching { Currency.getInstance(f.currency).getSymbol(ru) }.getOrDefault(f.currency)
    return "$number $symbol"
}

/** "2027-01-05" or "2027-01-05 11:00:00" -> "05.01.2027". */
internal fun displayDate(date: String): String = date.take(10).split('-').let { if (it.size == 3) "${it[2]}.${it[1]}.${it[0]}" else date }
