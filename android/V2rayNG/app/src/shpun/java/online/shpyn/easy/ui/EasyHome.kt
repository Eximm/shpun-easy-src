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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloat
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
import androidx.compose.foundation.layout.widthIn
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
enum class EasyTab { HOME, SERVERS, SETTINGS, SUBSCRIPTIONS, CABINET, ADVANCED, SPLIT }

internal val CardShape = RoundedCornerShape(22.dp)
internal val CardBrush = Brush.verticalGradient(listOf(ShpunColors.S2, ShpunColors.S1))
internal val CardBorder = ShpunColors.Line
internal val AccentBrush = Brush.linearGradient(listOf(ShpunColors.Accent, ShpunColors.Accent2))
internal val OnAccent = Color(0xFF050A14)

/**
 * Background of the redesign: deep base, violet glow top-left, cyan bottom-right and a few still sparkles as on
 * the app icon. When protected a green glow fades in from the top.
 */
@Composable
fun ShpunBackground(protected: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val green by androidx.compose.animation.core.animateFloatAsState(if (protected) 1f else 0f, motion(600), label = "bg")
    Column(
        Modifier
            .fillMaxSize()
            .background(ShpunColors.Base)
            .drawBehind {
                val w = size.width
                val h = size.height
                drawRect(Brush.radialGradient(listOf(ShpunColors.BrandViolet.copy(alpha = 0.20f - 0.06f * green), Color.Transparent),
                    center = androidx.compose.ui.geometry.Offset(0f, 0f), radius = w * 0.95f))
                drawRect(Brush.radialGradient(listOf(ShpunColors.BrandCyan.copy(alpha = 0.12f * (1f - green)), Color.Transparent),
                    center = androidx.compose.ui.geometry.Offset(w, h), radius = w * 0.95f))
                if (green > 0f) drawRect(Brush.radialGradient(listOf(ShpunColors.Green.copy(alpha = 0.18f * green), Color.Transparent),
                    center = androidx.compose.ui.geometry.Offset(w / 2, -h * 0.08f), radius = w * 0.9f))
                Sparkles.forEach { (x, y, r, c) -> drawCircle(c, r * density, androidx.compose.ui.geometry.Offset(w * x, h * y)) }
            },
        content = content,
    )
}

private data class Sparkle(val x: Float, val y: Float, val r: Float, val c: Color)
private val Sparkles = listOf(
    Sparkle(0.18f, 0.22f, 1.1f, Color.White.copy(alpha = 0.45f)),
    Sparkle(0.82f, 0.14f, 0.9f, Color(0x99B4DCFF)),
    Sparkle(0.70f, 0.48f, 0.9f, Color(0x73DCBEFF)),
    Sparkle(0.12f, 0.63f, 1.1f, Color(0x7396E6FF)),
    Sparkle(0.90f, 0.76f, 0.9f, Color.White.copy(alpha = 0.35f)),
)

@Composable
fun EasyShell(tab: EasyTab, onTab: (EasyTab) -> Unit, protected: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    ShpunBackground(protected) {
        Column(Modifier.weight(1f).fillMaxWidth().statusBarsPadding(), content = content)
        NavBar(tab, onTab)
    }
}

/** Floating bottom menu; the tinted plate slides to the chosen tab. */
@Composable
private fun NavBar(tab: EasyTab, onTab: (EasyTab) -> Unit) {
    val tabs = listOf(
        Triple(EasyTab.HOME, ShpunIcon.HOME, R.string.easy_nav_home),
        Triple(EasyTab.SERVERS, ShpunIcon.LIST, R.string.easy_nav_servers),
        Triple(EasyTab.SETTINGS, ShpunIcon.GEAR, R.string.easy_settings),
    )
    val index = when (tab) {
        EasyTab.HOME -> 0
        EasyTab.SERVERS -> 1
        else -> 2
    }
    val shape = RoundedCornerShape(26.dp)
    BoxWithConstraints(
        Modifier
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp)
            .fillMaxWidth()
            .shadow(14.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(shape)
            .background(Color(0xF0182337))
            .border(1.dp, CardBorder, shape)
            .padding(6.dp),
    ) {
        val cell = maxWidth / 3
        val x by androidx.compose.animation.core.animateDpAsState(cell * index, motion(380), label = "nav")
        Box(
            Modifier.offset(x = x).width(cell).height(64.dp).clip(RoundedCornerShape(20.dp)).background(BrandTintBrush)
                .border(1.dp, ShpunColors.LineStrong, RoundedCornerShape(20.dp)),
        )
        Row(Modifier.fillMaxWidth()) {
            tabs.forEach { (t, icon, label) ->
                val on = tabs.indexOfFirst { it.first == t } == index
                val tint by androidx.compose.animation.animateColorAsState(if (on) Color(0xFFEDE6FF) else ShpunColors.Muted, motion(300), label = "navc")
                Column(
                    Modifier
                        .weight(1f)
                        .height(64.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(role = Role.Tab) { onTab(t) }
                        .semantics { selected = on },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    ShpunIconView(icon, tint, 26.dp)
                    Spacer(Modifier.height(3.dp))
                    Text(stringResource(label), fontSize = 15.sp, color = tint, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
    }
}

@Composable
internal fun TopBar(title: String, showLogo: Boolean, onBack: (() -> Unit)? = null, logo: LogoState? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        onBack?.let { IconButton(ShpunIcon.BACK, stringResource(R.string.easy_back), it); Spacer(Modifier.width(10.dp)) }
        if (logo != null) {
            BrandLogo(logo)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) { BrandTitle() }
        } else {
            if (showLogo) {
                Image(painterResource(R.drawable.shpun_shield), null, Modifier.size(32.dp))
                Spacer(Modifier.width(8.dp))
            }
            // A long title ("Раздельное туннелирование") goes on to a second line instead of being cut.
            Text(title, Modifier.weight(1f), color = ShpunColors.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions)
    }
}

@Composable
internal fun IconButton(icon: ShpunIcon, description: String, onClick: () -> Unit) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(
        Modifier
            .size(52.dp)
            .pressFeedback(source)
            .shadow(6.dp, RoundedCornerShape(16.dp), ambientColor = Color.Black, spotColor = Color.Black)
            .clip(RoundedCornerShape(16.dp))
            .background(ShpunColors.S2)
            .border(1.dp, CardBorder, RoundedCornerShape(16.dp))
            .clickable(interactionSource = source, indication = androidx.compose.material3.ripple(), role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { ShpunIconView(icon, ShpunColors.Text, 26.dp) }
}

@Composable
internal fun Card(modifier: Modifier = Modifier, border: Color = CardBorder, shape: Shape = CardShape, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().shadow(10.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(shape).background(CardBrush).border(1.dp, border, shape),
        content = content,
    )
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
    onCheckConnection: () -> Unit = {},
) {
    val logo = when {
        state.running -> LogoState.ON
        state.busy -> LogoState.CONNECTING
        else -> LogoState.OFF
    }
    TopBar(stringResource(R.string.app_name), showLogo = true, logo = logo) {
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
        // The usual screen: subscription on top, server and mode at the bottom always in sight; the button takes
        // what height is left (from 120 to 196 dp). Very short screens, huge fonts and the recovery card scroll.
        if (anySlot && !state.needsRecovery && !state.deviceRejected && maxHeight >= 470.dp) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.riseIn(0)) { SubscriptionCard(state, onSubscriptions) }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().riseIn(1)) {
                    // Under the button: 10 gap + 46 status + 32 timer + 8 air.
                    val button = (maxHeight - 96.dp).coerceIn(120.dp, 196.dp)
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        PowerButton(state, onToggle, button)
                        Spacer(Modifier.height(10.dp))
                        StatusChip(state)
                        SessionLine(state)
                        state.messageRes?.let { res ->
                            LiveNotice(stringResource(res, state.messageSlot?.let { slotName(it) } ?: ""), messageKind(res), Modifier.padding(top = 8.dp))
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 8.dp).riseIn(2)) {
                    ServerCard(state, onServers, onCheckConnection)
                    ModeSelector(state.mode, onMode)
                }
            }
            return@BoxWithConstraints
        }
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
            Box(Modifier.riseIn(0)) { SubscriptionCard(state, onSubscriptions) }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = 4.dp).riseIn(1)) {
                // Short screens scroll: keep the button small so the mode is one short swipe away.
                PowerButton(state, onToggle, if (minHeight < 600.dp) 130.dp else 196.dp)
                Spacer(Modifier.height(10.dp))
                StatusChip(state)
                SessionLine(state)
                state.messageRes?.takeIf { !state.deviceRejected }?.let { res ->
                    LiveNotice(stringResource(res, state.messageSlot?.let { slotName(it) } ?: ""), messageKind(res), Modifier.padding(top = 12.dp))
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 8.dp).riseIn(2)) {
                when {
                    state.deviceRejected -> DeviceRejectedCard(state)
                    // Every subscription expired or empty: show the code, keep the slots (contract "Восстановление").
                    state.needsRecovery -> RecoveryCard(state, stringResource(R.string.easy_no_working_title), onSendCode, onDeviceRefresh, null, null, onCabinet)
                    else -> ServerCard(state, onServers, onCheckConnection)
                }
                ModeSelector(state.mode, onMode)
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
    // #38: one block per subscription: name and term on top, the traffic of the mode in use in an inner plate.
    Card(Modifier.clickable(role = Role.Button, onClick = onClick)) {
        Row(Modifier.padding(start = 16.dp, end = 14.dp, top = 12.dp, bottom = 2.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = ShpunColors.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(line, color = color, fontSize = 16.sp)
            }
            Pill(stringResource(R.string.easy_change), fg = Color(0xFFE4DCFF), border = Color(0x80AA96FF), bg = null, brush = BrandTintBrush)
        }
        val slot = state.displaySlot
        if (bundle != null && slot != null) {
            val plate = RoundedCornerShape(16.dp)
            Box(
                Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 12.dp).fillMaxWidth().clip(plate)
                    .background(Color.White.copy(alpha = 0.035f)).border(1.dp, CardBorder, plate),
            ) { ModeTraffic(slot, bundle, Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) }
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
internal fun Pill(text: String, fg: Color = ShpunColors.Text, border: Color = CardBorder, bg: Color? = Color.White.copy(alpha = 0.05f), brush: Brush? = null) {
    Text(
        text, color = fg, fontSize = 16.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.heightIn(min = 36.dp).clip(CircleShape)
            .then(if (brush != null) Modifier.background(brush) else if (bg != null) Modifier.background(bg) else Modifier)
            .border(1.dp, border, CircleShape).padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

/**
 * The big button: a raised dark disc inside a ring. Off: ring in the brand gradient. Connecting: a violet→cyan arc
 * runs round. Protected: green ring and glow. A short ripple answers the press.
 */
@Composable
private fun PowerButton(state: EasyUiState, onToggle: () -> Unit, size: androidx.compose.ui.unit.Dp = 196.dp) {
    val k = size.value / 196f
    val desc = stringResource(if (state.running) R.string.easy_power_off_desc else R.string.easy_power_on_desc)
    val still = motionMs(100) == 0
    val tint by androidx.compose.animation.animateColorAsState(
        when {
            state.running -> ShpunColors.Green
            state.busy -> ShpunColors.Live
            state.deviceRejected -> ShpunColors.Danger
            else -> Color(0xFFC9D3E0)
        }, motion(400), label = "powerTint",
    )
    val glowOn by androidx.compose.animation.core.animateFloatAsState(if (state.running) 1f else 0f, motion(600), label = "glow")
    val glowBusy by androidx.compose.animation.core.animateFloatAsState(if (state.busy) 1f else 0f, motion(400), label = "glowBusy")
    val spin = androidx.compose.animation.core.rememberInfiniteTransition(label = "spin")
    val angle by spin.animateFloat(0f, 360f, androidx.compose.animation.core.infiniteRepeatable(
        androidx.compose.animation.core.tween(1100, easing = androidx.compose.animation.core.LinearEasing)), label = "angle")
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by androidx.compose.animation.core.animateFloatAsState(if (pressed) 0.95f else 1f, motion(160), label = "press")
    val ripple = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(pressed) { if (pressed && !still) { ripple.snapTo(0f); ripple.animateTo(1f, androidx.compose.animation.core.tween(500)) } }

    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(size).drawBehind {
        val c = center
        val glowR = 100.dp.toPx() * k * (1f + 0.08f * glowOn)
        if (glowOn > 0f) drawCircle(Brush.radialGradient(listOf(ShpunColors.Green.copy(alpha = 0.38f * glowOn), Color.Transparent), c, glowR), glowR, c)
        if (glowBusy > 0f) drawCircle(Brush.radialGradient(listOf(ShpunColors.Live.copy(alpha = 0.28f * glowBusy), Color.Transparent), c, glowR), glowR, c)
        val stroke = 5.dp.toPx()
        val r = 90.dp.toPx() * k - stroke / 2
        val ringStyle = androidx.compose.ui.graphics.drawscope.Stroke(stroke)
        when {
            state.running -> drawCircle(Brush.sweepGradient(listOf(ShpunColors.Green, Color(0xFF7FF0BE), ShpunColors.Green), c), r, c, style = ringStyle)
            state.busy -> {
                drawCircle(Color.White.copy(alpha = 0.08f), r, c, style = ringStyle)
                rotate(if (still) 0f else angle, c) {
                    drawArc(Brush.sweepGradient(listOf(Color.Transparent, Color.Transparent, ShpunColors.BrandViolet, ShpunColors.BrandCyan, Color.Transparent),
                        c), 0f, 300f, false, androidx.compose.ui.geometry.Offset(c.x - r, c.y - r), androidx.compose.ui.geometry.Size(r * 2, r * 2),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                }
            }
            state.deviceRejected -> drawCircle(ShpunColors.Danger.copy(alpha = 0.55f), r, c, style = ringStyle)
            else -> drawCircle(Brush.sweepGradient(listOf(ShpunColors.BrandViolet.copy(alpha = 0.55f), ShpunColors.BrandBlue.copy(alpha = 0.45f),
                ShpunColors.BrandCyan.copy(alpha = 0.55f), ShpunColors.BrandViolet.copy(alpha = 0.55f)), c), r, c, style = ringStyle)
        }
        if (ripple.value in 0.001f..0.999f) {
            drawCircle(ShpunColors.Accent.copy(alpha = 0.5f * (1f - ripple.value)), (75.dp.toPx() + 26.dp.toPx() * ripple.value) * k, c,
                style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
        }
    }) {
        Box(
            Modifier.size(150.dp * k).graphicsLayer { scaleX = press; scaleY = press }
                .shadow(18.dp, CircleShape, ambientColor = Color.Black, spotColor = Color.Black)
                .clip(CircleShape)
                .drawBehind {
                    // Light from the upper left: a raised disc.
                    drawRect(Brush.radialGradient(listOf(Color(0xFF2B3A55), Color(0xFF182337), Color(0xFF0E1524)),
                        center = androidx.compose.ui.geometry.Offset(this.size.width * 0.3f, this.size.height * 0.2f), radius = this.size.width * 1.2f))
                }
                .border(1.dp, Color.White.copy(alpha = 0.08f), CircleShape)
                .clickable(interactionSource = source, indication = null, enabled = !state.busy, role = Role.Button, onClick = onToggle)
                .semantics { contentDescription = desc },
            contentAlignment = Alignment.Center,
        ) { ShpunIconView(ShpunIcon.POWER, tint, 60.dp * k, 2.2f) }
    }
}

@Composable
private fun StatusChip(state: EasyUiState) {
    val (res, color) = when {
        state.busy -> R.string.easy_chip_wait to ShpunColors.Live
        state.running -> R.string.easy_chip_on to ShpunColors.Green
        state.deviceRejected -> R.string.easy_chip_rejected to ShpunColors.Danger
        else -> R.string.easy_chip_off to Color(0xFF8494A9)
    }
    val dot by androidx.compose.animation.animateColorAsState(color, motion(400), label = "dot")
    val on = state.running
    Row(
        Modifier.heightIn(min = 46.dp).shadow(6.dp, CircleShape, ambientColor = Color.Black, spotColor = Color.Black).clip(CircleShape)
            .then(if (on) Modifier.background(Brush.verticalGradient(listOf(ShpunColors.Green.copy(alpha = 0.16f), ShpunColors.Green.copy(alpha = 0.06f))))
                else Modifier.background(ShpunColors.S2))
            .border(1.dp, if (on) ShpunColors.Green.copy(alpha = 0.4f) else if (state.deviceRejected) color.copy(alpha = 0.45f) else CardBorder, CircleShape)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(if (on) 18.dp else 10.dp), contentAlignment = Alignment.Center) {
            if (on) Box(Modifier.size(18.dp).clip(CircleShape).background(ShpunColors.Green.copy(alpha = 0.18f)))
            Box(Modifier.size(10.dp).clip(CircleShape).background(dot))
        }
        Spacer(Modifier.width(10.dp))
        Text(stringResource(res), color = if (state.deviceRejected) color else ShpunColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}

/** "Работает 12 мин 34 с": how long protection has been on, in words. */
@Composable
private fun SessionLine(state: EasyUiState) {
    Box(Modifier.heightIn(min = 28.dp).padding(top = 4.dp), contentAlignment = Alignment.Center) {
        if (!state.running || state.connectedSince <= 0) return@Box
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(state.connectedSince) {
            while (true) { now = System.currentTimeMillis(); delay(1000) }
        }
        val sec = ((now - state.connectedSince) / 1000).coerceAtLeast(0)
        val h = sec / 3600
        val m = sec / 60 % 60
        val c = sec % 60
        val value = when {
            h > 0 -> stringResource(R.string.easy_duration_h, h.toInt(), "%02d".format(m))
            m > 0 -> stringResource(R.string.easy_duration_m, m.toInt(), c.toInt())
            else -> stringResource(R.string.easy_duration_s, c.toInt())
        }
        val label = stringResource(R.string.easy_running)
        Text(
            androidx.compose.ui.text.buildAnnotatedString {
                append(label); append(" ")
                pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold, color = ShpunColors.OkSoft)); append(value); pop()
            },
            color = ShpunColors.Text, fontSize = 18.sp,
        )
    }
}

@Composable
private fun ServerCard(state: EasyUiState, onClick: () -> Unit, onCheckConnection: () -> Unit = {}) {
    // #32: the name of the server, never "Автовыбор": the running profile while connected, the one for the next
    // connection otherwise. An automatic recommendation is never presented as the active connection.
    val name = state.currentServerName
    val row = state.servers.firstOrNull { it.id == state.currentServerId }
    val auto = state.manualServer == null
    Card(Modifier.clickable(role = Role.Button, onClick = onClick)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(BrandTintBrush)
                    .border(1.dp, Color(0x73AA96FF), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) { ShpunIconView(ShpunIcon.BOLT, Color(0xFFB9A8FF), 22.dp) }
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
            if (state.running) {
                // Like Happ: the response time of the live connection; a tap measures it again (its own 48 dp target).
                val desc = stringResource(R.string.easy_live_delay_check)
                Box(
                    Modifier.heightIn(min = 48.dp).widthIn(min = 64.dp).clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = !state.liveDelayPending, role = Role.Button, onClick = onCheckConnection)
                        .semantics { contentDescription = desc },
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    when {
                        state.liveDelayPending -> PingText(0, pending = true)
                        state.liveDelay != null -> PingText(state.liveDelay)
                        else -> Text(stringResource(R.string.easy_live_delay_tap), color = ShpunColors.Accent2, fontSize = 16.sp,
                            fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            } else row?.let { PingText(it.delayMs, it.id in state.pingPending, it.id in state.pingUnmeasured) }
            ShpunIconView(ShpunIcon.CHEVRON, ShpunColors.Muted, 22.dp, 2.4f, Modifier.padding(start = 6.dp))
        }
    }
}

@Composable
internal fun PingText(delayMs: Long, pending: Boolean = false, unmeasured: Boolean = false) {
    val (text, color) = when {
        pending -> stringResource(R.string.easy_ping_checking) to ShpunColors.Muted
        // #57: the check stopped before this server got a result; not the same as a server that did not answer.
        unmeasured -> stringResource(R.string.easy_ping_unmeasured) to ShpunColors.Muted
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

/** "Авто / Wi‑Fi / Мобильный": the deep brand plate slides under the chosen mode. */
@Composable
private fun ModeSelector(mode: ConnectionMode, onMode: (ConnectionMode) -> Unit) {
    val modes = listOf(
        ConnectionMode.AUTO to R.string.easy_mode_auto,
        ConnectionMode.WIFI to R.string.easy_mode_wifi,
        ConnectionMode.MOBILE to R.string.easy_mode_mobile,
    )
    val index = modes.indexOfFirst { it.first == mode }.coerceAtLeast(0)
    val outer = RoundedCornerShape(18.dp)
    BoxWithConstraints(
        Modifier.fillMaxWidth().clip(outer).background(Color.Black.copy(alpha = 0.28f)).border(1.dp, CardBorder, outer).padding(5.dp),
    ) {
        val gap = 6.dp
        val cell = (maxWidth - gap * 2) / 3
        val x by androidx.compose.animation.core.animateDpAsState((cell + gap) * index, motion(320), label = "seg")
        Box(
            Modifier.offset(x = x).width(cell).height(56.dp)
                .shadow(8.dp, RoundedCornerShape(14.dp), ambientColor = ShpunColors.BrandBlue, spotColor = ShpunColors.BrandBlue)
                .clip(RoundedCornerShape(14.dp)).background(BrandDeepBrush),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
            modes.forEachIndexed { i, (m, res) ->
                val on = i == index
                Box(
                    Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(14.dp))
                        .clickable(role = Role.RadioButton) { onMode(m) }
                        .semantics { selected = on },
                    contentAlignment = Alignment.Center,
                ) {
                    // Large system fonts: the word gets smaller (down to 13 sp) instead of being cut ("Мобильн").
                    androidx.compose.foundation.text.BasicText(
                        stringResource(res), Modifier.padding(horizontal = 4.dp), maxLines = 1,
                        style = androidx.compose.ui.text.TextStyle(color = if (on) Color.White else ShpunColors.Text,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, textAlign = TextAlign.Center),
                        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 13.sp, maxFontSize = 18.sp, stepSize = 0.5.sp),
                    )
                }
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
            if (slot != null) Pill(state.slotTitle?.takeIf { it.isNotBlank() } ?: slotName(slot), border = Color(0x73AA96FF), bg = ShpunColors.S2)
        }
        if (state.servers.isNotEmpty()) item {
            // What is chosen, in one framed line: the subscription's own choice, or a server picked by hand.
            // No separate "automatic" item: the subscription already has one; tapping it returns to automatic.
            val manual = state.servers.firstOrNull { it.id == state.manualServer }
            StatusChip(
                if (manual == null) stringResource(R.string.easy_choice_auto)
                else stringResource(R.string.easy_choice_manual, manual.name),
                if (manual == null) ShpunColors.Green else ShpunColors.Accent2, dot = true, wrap = true,
            )
        }
        if (state.servers.isEmpty()) {
            item {
                // No subscription at all is a different situation from an empty one: say what to do instead.
                if (state.slots.values.none { it.configured })
                    Notice(stringResource(R.string.easy_no_servers_no_sub), NoticeKind.INFO, title = stringResource(R.string.easy_no_servers_no_sub_title), announce = false)
                else Notice(stringResource(R.string.easy_no_servers), NoticeKind.INFO, announce = false)
            }
        } else {
            items(state.servers, key = { it.id }) { row ->
                Card {
                    val live = state.running && row.id == state.runningServerId
                    ServerChoiceRow(row.name, if (live) stringResource(R.string.easy_server_live) else row.detail, row.delayMs,
                        selected = state.chosenServer == row.id, pending = row.id in state.pingPending,
                        unmeasured = row.id in state.pingUnmeasured) { onChoose(row.id) }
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

/** One choice; the selected one gets a green frame, a tinted background and a check. */
@Composable
private fun ServerChoiceRow(title: String, subtitle: String, delayMs: Long?, selected: Boolean, pending: Boolean = false,
                            unmeasured: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val sel by androidx.compose.animation.core.animateFloatAsState(if (selected) 1f else 0f, motion(250), label = "sel")
    Row(
        Modifier.fillMaxWidth().padding(5.dp).clip(shape)
            .background(Brush.verticalGradient(listOf(ShpunColors.Green.copy(alpha = 0.14f * sel), ShpunColors.Green.copy(alpha = 0.05f * sel))))
            .border(1.5.dp, ShpunColors.Green.copy(alpha = 0.55f * sel), shape)
            .heightIn(min = 66.dp).clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }.padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(26.dp).clip(CircleShape)
                .then(if (selected) Modifier.background(ShpunColors.Green) else Modifier.border(2.dp, Color(0xFF8494A9), CircleShape)),
            contentAlignment = Alignment.Center,
        ) { if (selected) ShpunIconView(ShpunIcon.CHECK, Color(0xFF06281A), 16.dp, 3.2f) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = ShpunColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, color = ShpunColors.Muted, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        delayMs?.let { PingText(it, pending, unmeasured) }
    }
}
