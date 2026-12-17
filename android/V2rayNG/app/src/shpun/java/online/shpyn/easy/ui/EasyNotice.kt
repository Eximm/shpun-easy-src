package online.shpyn.easy.ui

import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.Role
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R

/** What a message means for the user; decides colour and icon, never the wording. */
enum class NoticeKind(val color: Color, val icon: ShpunIcon) {
    SUCCESS(ShpunColors.Ok, ShpunIcon.CHECK),
    INFO(ShpunColors.Info, ShpunIcon.INFO),
    WARNING(ShpunColors.Warn, ShpunIcon.ALERT),
    ERROR(ShpunColors.Danger, ShpunIcon.ERROR),
}

/**
 * A message as a framed banner: tinted panel with an accent stripe, an icon in a round badge, optional bold
 * title and the text. Read out by TalkBack when it appears. Every status or error line goes through here.
 */
@Composable
fun Notice(text: String, kind: NoticeKind, modifier: Modifier = Modifier, title: String? = null, announce: Boolean = true) {
    // Slides in once when it first appears; an error also shakes, so it is noticed.
    val shown = remember { MutableTransitionState(false) }.apply { targetState = true }
    AnimatedVisibility(shown, modifier, enter = noticeEnter) {
        NoticeBody(text, kind, Modifier, title, announce, shake = kind == NoticeKind.ERROR)
    }
}

/**
 * A result of what the user just did ("Подписка обновлена", "Не удалось…"): appears, can be swiped away to either
 * side or closed with the cross, and fades out by itself after a while, with a thin bar showing the time left.
 * Errors stay until the user removes them. Nothing hides by itself while TalkBack runs: the text must be heard.
 */
@Composable
fun LiveNotice(text: String, kind: NoticeKind, modifier: Modifier = Modifier, title: String? = null, onDismiss: () -> Unit = LocalNoticeDismiss.current) {
    val visible = remember(text) { MutableTransitionState(false) }
    var started by remember(text) { mutableStateOf(false) }
    if (!started) { visible.targetState = true; started = true }
    val scope = rememberCoroutineScope()
    val offset = remember(text) { Animatable(0f) }
    val timeLeft = remember(text) { Animatable(1f) }
    var width by remember { mutableIntStateOf(1) }
    var dragging by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val talkBack = remember { (context.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager)?.isTouchExplorationEnabled == true }
    val hideAfter = autoHideMs(kind).takeIf { !talkBack }

    // Gone from the screen (any way): tell the screen once the exit animation has finished.
    LaunchedEffect(visible.currentState, visible.isIdle) { if (started && visible.isIdle && !visible.currentState) onDismiss() }
    // The time on screen is wall time: with animations off (#45) a tween ends at once, so it only draws the bar.
    var remainingMs by remember(text) { mutableLongStateOf(hideAfter ?: 0L) }
    if (hideAfter != null) LaunchedEffect(text, dragging) {
        if (dragging) return@LaunchedEffect
        val start = android.os.SystemClock.uptimeMillis()
        val total = remainingMs
        try {
            launch { timeLeft.animateTo(0f, tween(total.toInt(), easing = LinearEasing)) }
            delay(total)
            visible.targetState = false
        } finally {
            remainingMs = (total - (android.os.SystemClock.uptimeMillis() - start)).coerceAtLeast(0L)
        }
    }
    val close = { visible.targetState = false }
    AnimatedVisibility(
        visible, modifier,
        enter = noticeEnter,
        exit = fadeOut(tween(260)) + scaleOut(tween(260), targetScale = 0.92f) + shrinkVertically(tween(320, delayMillis = 120)),
    ) {
        Box(
            Modifier.onSizeChanged { width = it.width.coerceAtLeast(1) }
                .graphicsLayer {
                    translationX = offset.value
                    alpha = 1f - (abs(offset.value) / width).coerceIn(0f, 1f) * 0.9f
                    rotationZ = offset.value / width * 6f
                }
                .draggable(
                    rememberDraggableState { d -> scope.launch { offset.snapTo(offset.value + d) } },
                    Orientation.Horizontal,
                    onDragStarted = { dragging = true },
                    onDragStopped = { v ->
                        if (abs(offset.value) > width * 0.33f || abs(v) > 1800f) {
                            val side = if (offset.value + v * 0.05f >= 0) 1 else -1
                            offset.animateTo(side * width * 1.3f, tween(220))
                            close()
                        } else {
                            offset.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
                            dragging = false
                        }
                    },
                )
                .semantics { customActions = listOf(CustomAccessibilityAction(context.getString(R.string.easy_notice_close)) { close(); true }) },
        ) {
            NoticeBody(text, kind, Modifier, title, announce = true, shake = kind == NoticeKind.ERROR,
                progress = if (hideAfter != null) timeLeft.value else null, onClose = close)
        }
    }
}

/** Who removes the current result message; provided by the activity for every screen. */
val LocalNoticeDismiss = staticCompositionLocalOf<() -> Unit> { {} }

private fun autoHideMs(kind: NoticeKind): Long? = when (kind) {
    NoticeKind.SUCCESS -> 4_500
    NoticeKind.INFO -> 6_000
    NoticeKind.WARNING -> 9_000
    NoticeKind.ERROR -> null
}

private val noticeEnter = fadeIn(tween(220)) + expandVertically(tween(260)) +
    slideInHorizontally(spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow)) { -it / 3 }

@Composable
private fun NoticeBody(
    text: String, kind: NoticeKind, modifier: Modifier, title: String?, announce: Boolean, shake: Boolean,
    progress: Float? = null, onClose: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(16.dp)
    val c = kind.color
    val pop = remember { Animatable(0.4f) }
    val wobble = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow)) }
        if (shake) { delay(180); wobble.animateTo(0f, keyframes { durationMillis = 420; 10f at 60; -9f at 140; 7f at 220; -4f at 300; 2f at 360 }) }
    }
    Box(modifier.graphicsLayer { translationX = wobble.value * density }) {
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(shape)
            .background(Brush.horizontalGradient(listOf(c.copy(alpha = 0.16f), c.copy(alpha = 0.06f))))
            .border(1.dp, c.copy(alpha = 0.5f), shape)
            .then(if (announce) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(5.dp).fillMaxHeight().background(c)) // accent stripe along the whole banner
        Spacer(Modifier.width(10.dp))
        Box(Modifier.padding(vertical = 12.dp).size(40.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }.clip(CircleShape).background(c.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            ShpunIconView(kind.icon, c, 24.dp, 2.2f)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(vertical = 12.dp).padding(end = if (onClose == null) 14.dp else 0.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            title?.let { Text(it, color = c, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold) }
            Text(text, color = ShpunColors.Text, fontSize = 17.sp, fontWeight = if (title == null) FontWeight.SemiBold else FontWeight.Normal)
        }
        onClose?.let {
            Box(
                Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = stringResource(R.string.easy_notice_close), onClick = it),
                contentAlignment = Alignment.Center,
            ) { ShpunIconView(ShpunIcon.CLOSE, ShpunColors.Muted, 18.dp, 2.4f) }
        }
    }
    // Time left before the message fades away by itself.
    progress?.let {
        Box(Modifier.align(Alignment.BottomStart).padding(horizontal = 12.dp).padding(bottom = 3.dp).fillMaxWidth(it).height(3.dp)
            .clip(CircleShape).background(c.copy(alpha = 0.55f)))
    }
    }
}

/** Kind of an [EasyUiState.messageRes]. */
fun messageKind(res: Int): NoticeKind = when (res) {
    in EasyUiState.SUCCESS_MESSAGES -> NoticeKind.SUCCESS
    R.string.easy_msg_vpn_denied, R.string.easy_msg_slot_occupied, R.string.easy_msg_slot_missing, R.string.easy_msg_bad_link,
    R.string.easy_msg_switch_failed -> NoticeKind.WARNING
    R.string.easy_help_fallback, R.string.easy_msg_nothing_to_update, R.string.easy_update_none,
    R.string.easy_msg_routing_on, R.string.easy_msg_routing_off -> NoticeKind.INFO
    else -> NoticeKind.ERROR
}
