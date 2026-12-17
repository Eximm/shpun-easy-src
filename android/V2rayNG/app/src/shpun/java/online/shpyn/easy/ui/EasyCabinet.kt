package online.shpyn.easy.ui

import kotlinx.coroutines.flow.first
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import kotlinx.coroutines.launch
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
    onTopUp: (() -> Unit)? = null,
    onOpenNews: (NewsItem) -> Unit = {},
) {
    val scroll = rememberScrollState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // "Подписки" brings the subscriptions section to the top of the screen.
    var subsY by remember { mutableStateOf(0) }
    val scrollSpec = motion<Float>(350)
    var subsOpen by rememberSaveable { mutableStateOf(false) }
    // "Подписки": opens the folded list and brings it to the top.
    val toSubscriptions: () -> Unit = {
        subsOpen = true
        scope.launch {
            // The list is still opening: wait until the screen can scroll that far, then bring it to the top.
            kotlinx.coroutines.withTimeoutOrNull(1_000) { androidx.compose.runtime.snapshotFlow { scroll.maxValue }.first { it >= subsY } }
            scroll.animateScrollTo(subsY.coerceAtMost(scroll.maxValue), scrollSpec)
        }
    }
    TopBar(stringResource(R.string.easy_cabinet_title), showLogo = false, onBack = onBack)
    // The result of an action stays in sight under the title, wherever in the list the action was.
    ui.messageRes?.let { LiveNotice(stringResource(it), ui.messageKind, Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) }
    Column(
        Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val signIn = if (ui.enabled) onSignIn else onOpenShpunApp
        val signInText = stringResource(if (ui.enabled) R.string.easy_cabinet_sign_in else R.string.easy_open_cabinet)
        // One soft change between "sign in", "checking", "loading" and the data; instant with animations off.
        val stage = when {
            ui.signIn == SignInStep.CHECKING -> "checking"
            ui.state is CabinetState.Loading -> "loading"
            ui.state is CabinetState.SignedOut -> "out"
            ui.state is CabinetState.SessionEnded -> "ended"
            else -> "data"
        }
        Crossfade(stage, animationSpec = motion(220), label = "cabinet") { key ->
            Column(Modifier.fillMaxWidth().animateContentSize(motion(220)), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (key) {
                    "checking" -> ProgressCard(stringResource(R.string.easy_cabinet_checking), stringResource(R.string.easy_cabinet_checking_text))
                    "loading" -> ProgressCard(stringResource(R.string.easy_cabinet_loading_title), stringResource(R.string.easy_cabinet_loading_text))
                    "out" -> SignInCard(
                        stringResource(R.string.easy_cabinet_signed_out_title),
                        stringResource(if (ui.enabled) R.string.easy_cabinet_sign_in_text else R.string.easy_cabinet_signed_out_text),
                        signInText, !ui.busy, signIn,
                    )
                    "ended" -> SignInCard(
                        stringResource(R.string.easy_cabinet_ended_title), stringResource(R.string.easy_cabinet_ended_text), signInText, !ui.busy, signIn,
                    )
                    else -> when (val state = ui.state) {
                        is CabinetState.Unavailable -> {
                            Notice(stringResource(R.string.easy_cabinet_unavailable), NoticeKind.WARNING)
                            MoneyCard(ui.balance, state.last?.forecast ?: Forecast.Unknown, onTopUp, toSubscriptions)
                            state.last?.let { NewsBlock(it.news, onOpenNews) }
                            WideButton(stringResource(R.string.easy_update), enabled = !ui.busy, onClick = onRetry)
                        }
                        is CabinetState.Ready -> {
                            MoneyCard(ui.balance, state.forecast, onTopUp, toSubscriptions)
                            NewsBlock(state.news, onOpenNews)
                        }
                        else -> {}
                    }
                }
            }
        }
        if (ui.state is CabinetState.Ready || ui.state is CabinetState.Unavailable) {
            Box(Modifier.onGloballyPositioned { subsY = it.positionInParent().y.toInt() }) {
                SubscriptionsBlock(ui, subsOpen, { subsOpen = !subsOpen }, onRename, onDevices, onAddToPhone)
            }
            ui.prefs?.let { PrefsCard(it, onPrefs) }
            WideButton(stringResource(R.string.easy_cabinet_sign_out), enabled = !ui.busy, onClick = onSignOut)
            Notice(stringResource(R.string.easy_cabinet_sign_out_hint), NoticeKind.INFO, announce = false)
        }
    }
}

/** #45: the way in — a title, one short line in a frame and one button. */
@Composable
private fun SignInCard(title: String, text: String, action: String, enabled: Boolean, onAction: () -> Unit) {
    Card(border = ShpunColors.Accent2.copy(alpha = 0.40f)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(ShpunIcon.WALLET, strong = true)
                Spacer(Modifier.width(14.dp))
                Text(title, color = ShpunColors.Text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.weight(1f).semantics { heading() })
            }
            Notice(text, NoticeKind.INFO, announce = false)
            WideButton(action, primary = true, enabled = enabled, onClick = onAction)
        }
    }
}

/** Visible progress: a spinner, or a still mark when the system turned animations off. */
@Composable
private fun ProgressCard(title: String, text: String) {
    Card {
        Row(
            Modifier.fillMaxWidth().padding(18.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                if (motionMs(1) > 0) CircularProgressIndicator(Modifier.size(40.dp), color = ShpunColors.Accent2, strokeWidth = 4.dp)
                else ShpunIconView(ShpunIcon.REFRESH, ShpunColors.Accent2, size = 32.dp)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, color = ShpunColors.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(text, color = ShpunColors.Muted, fontSize = 17.sp)
            }
        }
    }
}

/**
 * #51: balance, forecast, top-up and the way to the subscriptions in one compact card, so that on a Mi 9 with the
 * usual font the main actions are in sight without scrolling. No made-up numbers: a missing balance or forecast
 * says so. Topping up opens ShpunApp's payments; Easy has no payment screen.
 */
@Composable
private fun MoneyCard(view: BalanceView, forecast: Forecast, onTopUp: (() -> Unit)?, onSubscriptions: () -> Unit) {
    val debt = (view as? BalanceView.Loaded)?.balance?.amount?.signum() == -1
    val needsMoney = debt || forecast is Forecast.TopUp
    val accent = if (needsMoney) ShpunColors.Warn else ShpunColors.Accent2
    Card(border = accent.copy(alpha = 0.40f)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(ShpunIcon.WALLET, accent, size = 48)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(if (view == BalanceView.Hidden) R.string.easy_cabinet_forecast else R.string.easy_cabinet_balance),
                        color = ShpunColors.Muted, fontSize = 17.sp)
                    when (view) {
                        BalanceView.Hidden -> {}
                        is BalanceView.Loaded -> Text(formatMoney(view.balance.amount, view.balance.currency),
                            color = if (debt) ShpunColors.Warn else ShpunColors.Text, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        else -> Text(stringResource(R.string.easy_cabinet_balance_unknown), color = ShpunColors.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                    when (forecast) {
                        is Forecast.Covered -> StatusChip(stringResource(R.string.easy_cabinet_covered), ShpunColors.Ok, dot = true)
                        is Forecast.TopUp -> StatusChip(stringResource(R.string.easy_cabinet_top_up_needed), ShpunColors.Warn, dot = true)
                        Forecast.Unknown -> {}
                    }
                }
            }
            if (forecast !is Forecast.Covered || forecast.date != null) InfoPanel {
                when (forecast) {
                    Forecast.Unknown -> InfoRow(stringResource(R.string.easy_cabinet_forecast), stringResource(R.string.easy_cabinet_forecast_unknown), ShpunColors.Muted)
                    is Forecast.Covered -> InfoRow(stringResource(R.string.easy_cabinet_next_payment), displayDate(forecast.date!!), ShpunColors.Text)
                    is Forecast.TopUp -> {
                        InfoRow(stringResource(R.string.easy_cabinet_amount), formatMoney(forecast), ShpunColors.Warn)
                        InfoDivider()
                        InfoRow(stringResource(R.string.easy_cabinet_pay_by), displayDate(forecast.date), ShpunColors.Text)
                    }
                }
            }
            when {
                view == BalanceView.Unavailable -> Notice(stringResource(R.string.easy_cabinet_balance_unavailable), NoticeKind.WARNING, announce = false)
                debt -> Notice(stringResource(R.string.easy_cabinet_balance_debt), NoticeKind.WARNING, announce = false)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                onTopUp?.let { WideButton(stringResource(R.string.easy_cabinet_top_up_short), Modifier.weight(1f), primary = true, onClick = it) }
                WideButton(stringResource(R.string.easy_cabinet_subs_short), Modifier.weight(1f), onClick = onSubscriptions)
            }
        }
    }
}

/**
 * #51: news in one row under the main actions, folded by default. The whole row opens and closes the list; an
 * update of the data never opens it. Nothing here changes what is read: only opening one message marks it.
 */
@Composable
private fun NewsBlock(news: List<NewsItem>, onOpen: (NewsItem) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var openIds by rememberSaveable { mutableStateOf(listOf<String>()) }
    val fresh = news.count { it.unread }
    FoldCard(
        ShpunIcon.NEWS, ShpunColors.Info, stringResource(R.string.easy_cabinet_news), expanded, { expanded = !expanded },
        enabled = news.isNotEmpty(),
        border = (if (fresh > 0) ShpunColors.Accent2 else Color.White).copy(alpha = if (fresh > 0) 0.45f else 0.10f),
        summary = {
            when {
                news.isEmpty() -> Text(stringResource(R.string.easy_cabinet_news_empty), color = ShpunColors.Muted, fontSize = 16.sp)
                fresh > 0 -> StatusChip(pluralStringResource(R.plurals.easy_cabinet_news_new, fresh, fresh), ShpunColors.Accent2, dot = true)
            }
        },
    ) {
        news.forEach { item ->
            val open = item.id in openIds
            NewsCard(item, open) {
                openIds = if (open) openIds - item.id else openIds + item.id
                if (!open && item.unread) onOpen(item)
            }
        }
    }
}

/**
 * #51 follow-up: a big block folded into one row — icon, title, a short summary and an arrow. The whole row opens
 * and closes it with a short animation (instant with animations off); [enabled] false: nothing to open, no arrow.
 */
@Composable
private fun FoldCard(
    icon: ShpunIcon, tint: Color, title: String, expanded: Boolean, onToggle: () -> Unit,
    enabled: Boolean = true, border: Color = Color.White.copy(alpha = 0.10f), titleSize: Int = 20,
    summary: @Composable ColumnScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit,
) {
    val turn by animateFloatAsState(if (expanded) 270f else 90f, motion(220), label = "chevron")
    val shown = stringResource(if (expanded) R.string.easy_state_expanded else R.string.easy_state_collapsed)
    Card(border = border) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 72.dp)
                .then(if (!enabled) Modifier else Modifier.clickable(role = Role.Button, onClick = onToggle).semantics { stateDescription = shown })
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBadge(icon, tint, size = 48)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, color = ShpunColors.Text, fontSize = titleSize.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                summary()
            }
            if (enabled) ShpunIconView(ShpunIcon.CHEVRON, ShpunColors.Muted, size = 28.dp, modifier = Modifier.rotate(turn))
        }
        AnimatedVisibility(
            visible = expanded && enabled,
            enter = expandVertically(motion(220)) + fadeIn(motion(220)),
            exit = shrinkVertically(motion(200)) + fadeOut(motion(160)),
        ) {
            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        }
    }
}

@Composable
private fun SectionTitle(text: String) =
    Text(text, color = ShpunColors.Muted, fontSize = 18.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 4.dp, start = 4.dp).semantics { heading() })

/**
 * #36: the owner's Flex subscriptions; a name is only a label, the plan and number stay visible next to it.
 * Folded into one row (#51 follow-up); "Подписки" in the money card opens it.
 */
@Composable
private fun SubscriptionsBlock(
    ui: CabinetUi, expanded: Boolean, onToggle: () -> Unit,
    onRename: (FlexSubscription, String) -> Unit, onDevices: (Long) -> Unit, onAddToPhone: ((Long) -> Unit)?,
) {
    val list = ui.subscriptions
    val active = list?.count { it.status.equals("active", ignoreCase = true) } ?: 0
    var editing by remember { mutableStateOf<FlexSubscription?>(null) }
    var adding by remember { mutableStateOf<FlexSubscription?>(null) }
    FoldCard(
        ShpunIcon.SUBS, ShpunColors.Accent2, stringResource(R.string.easy_cabinet_subscriptions), expanded, onToggle,
        border = (if (ui.subscriptionsError) ShpunColors.Warn else Color.White).copy(alpha = if (ui.subscriptionsError) 0.45f else 0.10f),
        summary = {
            when {
                list == null && ui.subscriptionsError -> StatusChip(stringResource(R.string.easy_cabinet_subs_short_error), ShpunColors.Warn, dot = true)
                list == null -> Text(stringResource(R.string.easy_cabinet_loading), color = ShpunColors.Muted, fontSize = 16.sp)
                list.isEmpty() -> Text(stringResource(R.string.easy_cabinet_subs_none), color = ShpunColors.Muted, fontSize = 16.sp)
                else -> StatusChip(stringResource(R.string.easy_cabinet_subs_active, active, list.size),
                    if (active > 0) ShpunColors.Ok else ShpunColors.Warn, dot = true, wrap = true)
            }
        },
    ) {
        when {
            list == null && ui.subscriptionsError -> Notice(stringResource(R.string.easy_cabinet_subs_unavailable), NoticeKind.WARNING)
            list == null -> Notice(stringResource(R.string.easy_cabinet_loading), NoticeKind.INFO, announce = false)
            list.isEmpty() -> Notice(stringResource(R.string.easy_cabinet_subs_empty), NoticeKind.INFO, announce = false)
            else -> {
                if (ui.subscriptionsError) Notice(stringResource(R.string.easy_cabinet_subs_stale), NoticeKind.WARNING)
                list.forEach { sub ->
                    FlexCard(sub, ui.devices[sub.usi], ui.busy, single = list.size == 1, onEdit = { editing = sub },
                        onDevices = { onDevices(sub.usi) }, onAdd = onAddToPhone?.let { { adding = sub } })
                }
            }
        }
    }
    editing?.let { sub -> RenameDialog(sub, onSave = { onRename(sub, it); editing = null }, onDismiss = { editing = null }) }
    adding?.let { sub -> AddToPhoneDialog(sub, onAdd = { onAddToPhone?.invoke(sub.usi); adding = null }, onDismiss = { adding = null }) }
}

/** One subscription: name, status and term in one row; a tap shows its actions. The only one is shown open. */
@Composable
private fun FlexCard(
    sub: FlexSubscription, devices: DevicesView?, busy: Boolean, single: Boolean,
    onEdit: () -> Unit, onDevices: () -> Unit, onAdd: (() -> Unit)?,
) {
    val plan = stringResource(R.string.easy_cabinet_plan_number, sub.title.ifBlank { stringResource(R.string.easy_cabinet_plan_unknown) }, sub.usi.toString())
    val active = sub.status.equals("active", ignoreCase = true)
    var open by rememberSaveable(sub.usi) { mutableStateOf(single) }
    FoldCard(
        ShpunIcon.SUBS, if (active) ShpunColors.Ok else ShpunColors.Warn, sub.displayName ?: plan, open, { open = !open },
        border = Color.White.copy(alpha = 0.08f), titleSize = 19,
        summary = {
            if (sub.displayName != null) Text(plan, color = ShpunColors.Muted, fontSize = 16.sp, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            val status = stringResource(if (active) R.string.easy_status_active else R.string.easy_status_inactive)
            StatusChip(sub.expireAt?.let { stringResource(R.string.easy_cabinet_status_until, status, displayDate(it)) } ?: status,
                if (active) ShpunColors.Ok else ShpunColors.Warn, dot = true, wrap = true)
        },
    ) {
        // #39: an explicit action for this subscription only; nothing is added by itself.
        onAdd?.let { WideButton(stringResource(R.string.easy_import_button), primary = true, enabled = !busy, onClick = it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WideButton(stringResource(if (devices == null) R.string.easy_devices_show else R.string.easy_devices_hide),
                modifier = Modifier.weight(1f), onClick = onDevices)
            WideButton(stringResource(R.string.easy_name_edit_short), modifier = Modifier.weight(1f), enabled = !busy, onClick = onEdit)
        }
        when (devices) {
            null -> {}
            DevicesView.Loading -> Notice(stringResource(R.string.easy_cabinet_loading), NoticeKind.INFO, announce = false)
            DevicesView.Unavailable -> Notice(stringResource(R.string.easy_devices_unavailable), NoticeKind.WARNING)
            is DevicesView.Loaded -> DevicesList(devices.list)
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
    var expanded by rememberSaveable { mutableStateOf(false) }
    val on = listOf(p.news, p.renewal).count { it }
    FoldCard(
        ShpunIcon.SLIDERS, ShpunColors.Muted, stringResource(R.string.easy_prefs_title), expanded, { expanded = !expanded },
        summary = { Text(stringResource(R.string.easy_prefs_summary, on), color = ShpunColors.Muted, fontSize = 16.sp) },
    ) {
        Column(Modifier.padding(horizontal = 4.dp)) {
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

@Composable
private fun NewsCard(item: NewsItem, open: Boolean, onToggle: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val accent = if (item.unread) ShpunColors.Accent2 else ShpunColors.Info
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(shape).background(Color.White.copy(alpha = if (item.unread) 0.08f else 0.05f))
            .border(1.dp, accent.copy(alpha = if (item.unread) 0.60f else 0.35f), shape)
            .clickable(role = Role.Button, onClick = onToggle).animateContentSize(motion(200)),
    ) {
        Box(Modifier.width(5.dp).fillMaxHeight().background(accent))
        Row(Modifier.padding(14.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (item.unread) StatusChip(stringResource(R.string.easy_cabinet_news_unread), ShpunColors.Accent2, dot = true)
                    StatusChip(SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date(item.ts * 1000)), ShpunColors.Info, dot = false)
                }
                if (item.title.isNotBlank()) Text(item.title, color = ShpunColors.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold,
                    maxLines = if (open) Int.MAX_VALUE else 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (item.message.isNotBlank()) Text(item.message, color = ShpunColors.Text, fontSize = 17.sp,
                    maxLines = if (open) Int.MAX_VALUE else 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (!open && item.message.length > 80) Text(stringResource(R.string.easy_cabinet_news_read_more), color = ShpunColors.Accent2, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** "300 ₽", "149,90 ₽": exact amount, no rounding up or down beyond the server's two decimals. */
internal fun formatMoney(f: Forecast.TopUp): String = formatMoney(f.amount, f.currency)

/** "0 ₽", "1 200 ₽", "−150,50 ₽": a debt keeps a real minus sign, which TalkBack reads as "минус". */
internal fun formatMoney(value: java.math.BigDecimal, currency: String): String {
    val ru = Locale.forLanguageTag("ru-RU")
    val amount = value.abs().setScale(2, RoundingMode.UNNECESSARY.takeIf { value.scale() <= 2 } ?: RoundingMode.HALF_UP)
    val pattern = if (amount.stripTrailingZeros().scale() <= 0) "#,##0" else "#,##0.00"
    val number = DecimalFormat(pattern, DecimalFormatSymbols(ru)).format(amount)
    val symbol = runCatching { Currency.getInstance(currency).getSymbol(ru) }.getOrDefault(currency)
    return (if (value.signum() < 0) "\u2212" else "") + "$number $symbol"
}

/** "2027-01-05" or "2027-01-05 11:00:00" -> "05.01.2027". */
internal fun displayDate(date: String): String = date.take(10).split('-').let { if (it.size == 3) "${it[2]}.${it[1]}.${it[0]}" else date }
