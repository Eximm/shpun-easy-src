package online.shpyn.easy.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import kotlinx.coroutines.delay
import online.shpyn.easy.core.network.ConnectionMode
import online.shpyn.easy.core.slots.SlotProblem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Main-screen tabs of A-018 variant A (Happ-like layout, Shpun look). */
enum class EasyTab { HOME, SERVERS, SETTINGS, SUBSCRIPTIONS, CABINET }

internal val CardShape = RoundedCornerShape(18.dp)
internal val CardBrush = Brush.linearGradient(listOf(Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.035f)))
internal val CardBorder = Color.White.copy(alpha = 0.12f)
internal val AccentBrush = Brush.linearGradient(listOf(ShpunColors.Accent, ShpunColors.Accent2))
internal val OnAccent = Color(0xFF050A14)

/** Background of ShpunApp: dark base with violet and cyan glows. */
@Composable
fun ShpunBackground(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF070A10), ShpunColors.Bg)))
            .background(Brush.radialGradient(listOf(ShpunColors.Accent.copy(alpha = 0.20f), Color.Transparent), radius = 900f, center = androidx.compose.ui.geometry.Offset(900f, -60f)))
            .background(Brush.radialGradient(listOf(ShpunColors.Accent2.copy(alpha = 0.12f), Color.Transparent), radius = 700f, center = androidx.compose.ui.geometry.Offset(40f, 0f))),
        content = content,
    )
}

@Composable
fun EasyShell(tab: EasyTab, onTab: (EasyTab) -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ShpunBackground {
        Column(Modifier.weight(1f).fillMaxWidth().statusBarsPadding(), content = content)
        NavBar(tab, onTab)
    }
}

@Composable
private fun NavBar(tab: EasyTab, onTab: (EasyTab) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Color(0xD9070A10))
            .border(BorderStroke(1.dp, CardBorder))
            .navigationBarsPadding()
            .heightIn(min = 76.dp),
    ) {
        listOf(
            Triple(EasyTab.HOME, ShpunIcon.HOME, R.string.easy_nav_home),
            Triple(EasyTab.SERVERS, ShpunIcon.LIST, R.string.easy_nav_servers),
            Triple(EasyTab.SETTINGS, ShpunIcon.GEAR, R.string.easy_settings),
        ).forEach { (t, icon, label) ->
            val on = t == tab || (t == EasyTab.SETTINGS && tab == EasyTab.SUBSCRIPTIONS)
            Column(
                Modifier
                    .weight(1f)
                    .heightIn(min = 76.dp)
                    .clickable(role = Role.Tab) { onTab(t) }
                    .semantics { selected = on }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                ShpunIconView(icon, if (on) ShpunColors.Accent2 else ShpunColors.Muted, 28.dp)
                Spacer(Modifier.height(4.dp))
                Text(stringResource(label), fontSize = 16.sp, color = if (on) ShpunColors.Text else ShpunColors.Muted,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun TopBar(title: String, showLogo: Boolean, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        onBack?.let { IconButton(ShpunIcon.BACK, stringResource(R.string.easy_back), it); Spacer(Modifier.width(10.dp)) }
        if (showLogo) {
            Image(painterResource(R.drawable.shpun_shield), null, Modifier.size(32.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(title, Modifier.weight(1f), color = ShpunColors.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions)
    }
}

@Composable
internal fun IconButton(icon: ShpunIcon, description: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, CardBorder, RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { ShpunIconView(icon, ShpunColors.Text, 26.dp) }
}

@Composable
internal fun Card(modifier: Modifier = Modifier, border: Color = CardBorder, shape: Shape = CardShape, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(shape).background(CardBrush).border(1.dp, border, shape), content = content)
}

// ------------------------------------------------------------------ Home

@Composable
fun ColumnScope.HomeScreen(
    state: EasyUiState,
    onToggle: () -> Unit,
    onMode: (ConnectionMode) -> Unit,
    onRefresh: () -> Unit,
    onHelp: () -> Unit,
    onServers: () -> Unit,
    onSubscriptions: () -> Unit,
    onSendCode: (String) -> Unit,
    onDeviceRefresh: () -> Unit,
    onCabinet: () -> Unit,
) {
    TopBar(stringResource(R.string.app_name), showLogo = true) {
        IconButton(ShpunIcon.REFRESH, stringResource(R.string.easy_refresh), onRefresh)
    }
    val anySlot = state.slots.values.any { it.configured }
    // Without a subscription there is no power button to show the result under: it goes under the title.
    if (!anySlot) state.messageRes?.takeIf { !state.deviceRejected }?.let { res ->
        LiveNotice(stringResource(res, state.messageSlot?.let { slotName(it) } ?: ""), messageKind(res), Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp))
    }
    // Three groups spread over the screen height: subscription on top, the button in the middle,
    // server / mode / support low, near the thumb. Scrolls instead when the system font is large.
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
        val minHeight = maxHeight
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = minHeight)
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            if (!anySlot && state.others.isNotEmpty()) {
                // #31: other subscriptions are stored here; the user picks one, nothing is chosen for them.
                Card {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(R.string.easy_choose_sub_title), color = ShpunColors.Text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                        Notice(stringResource(R.string.easy_choose_sub_text), NoticeKind.INFO, announce = false)
                        WideButton(stringResource(R.string.easy_choose_sub_title), primary = true, onClick = onSubscriptions)
                    }
                }
                SupportCard(onHelp)
                return@Column
            }
            if (!anySlot) {
                // No subscription on the phone: the code is the main way back (owner decision, #11).
                RecoveryCard(state, stringResource(R.string.easy_no_subs_title), onSendCode, onDeviceRefresh, onHelp, onSubscriptions, onCabinet)
                return@Column
            }
            SubscriptionCard(state, onSubscriptions)
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = 20.dp)) {
                PowerButton(state, onToggle)
                Spacer(Modifier.height(16.dp))
                StatusChip(state)
                SessionLine(state)
                state.messageRes?.takeIf { !state.deviceRejected }?.let { res ->
                    LiveNotice(stringResource(res, state.messageSlot?.let { slotName(it) } ?: ""), messageKind(res), Modifier.padding(top = 12.dp))
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                when {
                    state.deviceRejected -> DeviceRejectedCard(state)
                    // Every subscription expired or empty: show the code, keep the slots (contract "Восстановление").
                    state.needsRecovery -> RecoveryCard(state, stringResource(R.string.easy_no_working_title), onSendCode, onDeviceRefresh, null, null, onCabinet)
                    else -> ServerCard(state, onServers)
                }
                ModeSelector(state.mode, onMode)
                SupportCard(onHelp)
            }
        }
    }
}

@Composable
private fun SupportCard(onClick: () -> Unit) {
    Card(Modifier.clickable(role = Role.Button, onClick = onClick)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            ShpunIconView(ShpunIcon.CHAT, ShpunColors.Ok, 26.dp)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.easy_support), Modifier.weight(1f), color = ShpunColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            ShpunIconView(ShpunIcon.CHEVRON, ShpunColors.Muted, 22.dp, 2.4f)
        }
    }
}

@Composable
private fun SubscriptionCard(state: EasyUiState, onClick: () -> Unit) {
    // One subscription per bundle (#29): its title and term, not the key of the current mode.
    val bundle = state.bundle
    val now = System.currentTimeMillis() / 1000
    val title = bundle?.let { it.title ?: stringResource(R.string.easy_bundle_default_title) } ?: stringResource(R.string.easy_slot_missing)
    val (line, color) = if (bundle == null) stringResource(R.string.easy_slot_missing) to ShpunColors.Muted
        else bundleTermLine(state, bundle, now).let { (t, c) -> t to (if (c == ShpunColors.Ok) ShpunColors.Muted else c) }
    // #38: one block per subscription: name and term on top, the traffic of the mode in use below a hairline.
    Card(Modifier.clickable(role = Role.Button, onClick = onClick)) {
        Row(Modifier.padding(start = 18.dp, end = 12.dp, top = 14.dp, bottom = 12.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = ShpunColors.Text, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(line, color = color, fontSize = 16.sp)
            }
            Pill(stringResource(R.string.easy_change))
            ShpunIconView(ShpunIcon.CHEVRON, ShpunColors.Muted, 22.dp, 2.4f, Modifier.padding(start = 6.dp))
        }
        val slot = state.displaySlot
        if (bundle != null && slot != null) {
            Box(Modifier.padding(horizontal = 18.dp).fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.07f)))
            ModeTraffic(slot, bundle, Modifier.padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 16.dp))
        }
    }
}

/** Russian plural rule (one / few / many) independent of the device locale. */
internal fun daysLeftRes(n: Int): Int {
    val m10 = n % 10
    val m100 = n % 100
    return when {
        m10 == 1 && m100 != 11 -> R.string.easy_days_left_one
        m10 in 2..4 && m100 !in 12..14 -> R.string.easy_days_left_few
        else -> R.string.easy_days_left_many
    }
}

@Composable
internal fun Pill(text: String, fg: Color = ShpunColors.Text, border: Color = CardBorder, bg: Color = Color.White.copy(alpha = 0.05f)) {
    Text(
        text, color = fg, fontSize = 16.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(CircleShape).background(bg).border(1.dp, border, CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Composable
private fun PowerButton(state: EasyUiState, onToggle: () -> Unit) {
    val desc = stringResource(if (state.running) R.string.easy_power_off_desc else R.string.easy_power_on_desc)
    val mod = Modifier.size(196.dp).clip(CircleShape)
    val styled = when {
        state.running -> mod.background(AccentBrush)
        state.busy -> mod.background(ShpunColors.Info.copy(alpha = 0.08f)).border(2.dp, ShpunColors.Info.copy(alpha = 0.5f), CircleShape)
        state.deviceRejected -> mod.background(ShpunColors.Danger.copy(alpha = 0.07f)).border(2.dp, ShpunColors.Danger.copy(alpha = 0.55f), CircleShape)
        else -> mod.background(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.03f))))
            .border(2.dp, Color.White.copy(alpha = 0.16f), CircleShape)
    }
    val tint = when {
        state.running -> OnAccent
        state.busy -> ShpunColors.Info
        state.deviceRejected -> ShpunColors.Danger
        else -> ShpunColors.Text
    }
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(212.dp)) {
        if (state.running) Box(Modifier.size(212.dp).clip(CircleShape).background(ShpunColors.Accent.copy(alpha = 0.14f)))
        if (state.busy) CircularProgressIndicator(Modifier.size(208.dp), color = ShpunColors.Accent2, strokeWidth = 4.dp)
        Box(
            styled.clickable(enabled = !state.busy, role = Role.Button, onClick = onToggle).semantics { contentDescription = desc },
            contentAlignment = Alignment.Center,
        ) { ShpunIconView(ShpunIcon.POWER, tint, 76.dp, 2.6f) }
    }
}

@Composable
private fun StatusChip(state: EasyUiState) {
    val (res, color) = when {
        state.busy -> R.string.easy_chip_wait to ShpunColors.Info
        state.running -> R.string.easy_chip_on to ShpunColors.Ok
        state.deviceRejected -> R.string.easy_chip_rejected to ShpunColors.Danger
        else -> R.string.easy_chip_off to ShpunColors.Muted
    }
    Row(
        Modifier.clip(CircleShape).background(color.copy(alpha = 0.09f)).border(1.dp, color.copy(alpha = 0.45f), CircleShape)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(res), color = if (color == ShpunColors.Muted) ShpunColors.Text else color, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SessionLine(state: EasyUiState) {
    if (!state.running || state.connectedSince <= 0) return
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.connectedSince) {
        while (true) { now = System.currentTimeMillis(); delay(1000) }
    }
    val sec = ((now - state.connectedSince) / 1000).coerceAtLeast(0)
    val text = "%02d:%02d:%02d".format(sec / 3600, sec / 60 % 60, sec % 60)
    Text(stringResource(R.string.easy_protected_for, text), color = ShpunColors.Text, fontSize = 18.sp, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun ServerCard(state: EasyUiState, onClick: () -> Unit) {
    // #32: the name of the server, never "Автовыбор": the running profile while connected, the one for the next
    // connection otherwise. An automatic recommendation is never presented as the active connection.
    val name = state.currentServerName
    val row = state.servers.firstOrNull { it.id == state.currentServerId }
    val auto = state.manualServer == null
    Card(Modifier.clickable(role = Role.Button, onClick = onClick)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(ShpunColors.Accent2.copy(alpha = 0.14f))
                    .border(1.dp, ShpunColors.Accent2.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) { ShpunIconView(ShpunIcon.BOLT, ShpunColors.Accent2, 22.dp) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(name ?: stringResource(R.string.easy_pick_server), color = ShpunColors.Text, fontSize = 19.sp,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val how = stringResource(if (auto) R.string.easy_mode_auto_short else R.string.easy_manual_hint)
                val sub = when {
                    name == null -> stringResource(R.string.easy_auto_hint)
                    state.running -> stringResource(R.string.easy_server_connected, how)
                    else -> stringResource(R.string.easy_server_next, how)
                }
                Text(sub, color = ShpunColors.Muted, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            row?.let { PingText(it.delayMs, it.id in state.pingPending) }
            ShpunIconView(ShpunIcon.CHEVRON, ShpunColors.Muted, 22.dp, 2.4f, Modifier.padding(start = 6.dp))
        }
    }
}

@Composable
internal fun PingText(delayMs: Long, pending: Boolean = false) {
    val (text, color) = when {
        pending -> stringResource(R.string.easy_ping_checking) to ShpunColors.Muted
        delayMs == 0L -> stringResource(R.string.easy_ping_unknown) to ShpunColors.Muted
        delayMs < 0L -> stringResource(R.string.easy_ping_none) to ShpunColors.Muted
        else -> stringResource(R.string.easy_ping_ms, delayMs.toInt()) to when {
            delayMs < 150 -> ShpunColors.Ok
            delayMs < 400 -> ShpunColors.Warn
            else -> ShpunColors.Danger
        }
    }
    Text(text, color = color, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.padding(start = 8.dp))
}

@Composable
private fun DeviceRejectedCard(state: EasyUiState) {
    val limit = state.messageRes == R.string.easy_msg_device_limit
    val slot = state.messageSlot?.let { slotName(it) } ?: ""
    Notice(
        stringResource(if (limit) R.string.easy_device_limit_body else R.string.easy_device_rejected_body, slot), NoticeKind.ERROR,
        title = stringResource(if (limit) R.string.easy_device_limit_title else R.string.easy_device_rejected_title),
    )
}

@Composable
private fun ModeSelector(mode: ConnectionMode, onMode: (ConnectionMode) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = 0.25f))
            .border(1.dp, CardBorder, RoundedCornerShape(16.dp)).padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        listOf(
            ConnectionMode.AUTO to R.string.easy_mode_auto,
            ConnectionMode.WIFI to R.string.easy_mode_wifi,
            ConnectionMode.MOBILE to R.string.easy_mode_mobile,
        ).forEach { (m, res) ->
            val on = m == mode
            val fill by androidx.compose.animation.core.animateFloatAsState(if (on) 1f else 0f, motion(200), label = "mode")
            Box(
                Modifier.weight(1f).heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp))
                    .background(AccentBrush, alpha = fill)
                    .clickable(role = Role.RadioButton) { onMode(m) }
                    .semantics { selected = on },
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(res), color = if (on) OnAccent else ShpunColors.Text, fontSize = 18.sp,
                    fontWeight = if (on) FontWeight.ExtraBold else FontWeight.Medium, maxLines = 1, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
fun WideButton(text: String, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(
        modifier.fillMaxWidth().heightIn(min = 64.dp).pressFeedback(source).clip(shape)
            .then(if (primary) Modifier.background(AccentBrush) else Modifier.background(Color.White.copy(alpha = 0.06f)).border(1.dp, CardBorder, shape))
            .clickable(interactionSource = source, indication = androidx.compose.material3.ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (primary) OnAccent else ShpunColors.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

// ------------------------------------------------------------------ Servers

@Composable
fun ColumnScope.ServersScreen(
    state: EasyUiState,
    onBack: () -> Unit,
    onChoose: (String?) -> Unit,
    onPing: () -> Unit,
    onRefresh: () -> Unit,
) {
    TopBar(stringResource(R.string.easy_nav_servers), showLogo = false, onBack = onBack)
    LazyColumn(
        Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            val slot = state.displaySlot
            if (slot != null) Pill(state.slotTitle?.takeIf { it.isNotBlank() } ?: slotName(slot))
        }
        item {
            Card {
                ServerChoiceRow(
                    title = stringResource(R.string.easy_auto_from_sub),
                    subtitle = state.currentServerName?.takeIf { state.manualServer == null }?.let {
                        stringResource(if (state.running) R.string.easy_auto_connected else R.string.easy_auto_using, it)
                    } ?: stringResource(R.string.easy_auto_hint),
                    delayMs = null, selected = state.manualServer == null,
                ) { onChoose(null) }
            }
        }
        if (state.servers.isEmpty()) {
            item {
                // No subscription at all is a different situation from an empty one: say what to do instead.
                if (state.slots.values.none { it.configured })
                    Notice(stringResource(R.string.easy_no_servers_no_sub), NoticeKind.INFO, title = stringResource(R.string.easy_no_servers_no_sub_title), announce = false)
                else Notice(stringResource(R.string.easy_no_servers), NoticeKind.INFO, announce = false)
            }
        } else {
            item { Text(stringResource(R.string.easy_pick_yourself), color = ShpunColors.Muted, fontSize = 17.sp, modifier = Modifier.padding(start = 4.dp, top = 4.dp)) }
            items(state.servers, key = { it.id }) { row ->
                Card {
                    val live = state.running && row.id == state.runningServerId
                    ServerChoiceRow(row.name, if (live) stringResource(R.string.easy_server_live) else row.detail, row.delayMs,
                        selected = state.manualServer == row.id, pending = row.id in state.pingPending) { onChoose(row.id) }
                }
            }
        }
        item { Spacer(Modifier.height(4.dp)) }
    }
    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        WideButton(stringResource(if (state.testing) R.string.easy_testing else R.string.easy_test_ping), Modifier.weight(1f),
            enabled = !state.testing && state.servers.isNotEmpty(), onClick = onPing)
        WideButton(stringResource(R.string.easy_update), Modifier.weight(1f), enabled = !state.busy, onClick = onRefresh)
    }
}

@Composable
private fun ServerChoiceRow(title: String, subtitle: String, delayMs: Long?, selected: Boolean, pending: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(26.dp).clip(CircleShape).border(2.dp, if (selected) ShpunColors.Accent2 else ShpunColors.Muted, CircleShape),
            contentAlignment = Alignment.Center,
        ) { if (selected) Box(Modifier.size(12.dp).clip(CircleShape).background(ShpunColors.Accent2)) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = ShpunColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, color = ShpunColors.Muted, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        delayMs?.let { PingText(it, pending) }
    }
}
