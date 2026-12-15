package online.shpyn.easy.ui

import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext

/**
 * #38: short, single-shot motion (150–250 ms) for opening a form, changing mode or server, filling a bar and
 * button feedback. Nothing loops. When the system turns animations off (animator scale 0, an accessibility
 * setting) every duration is 0, so changes appear at once.
 */
@Composable
internal fun motionMs(ms: Int): Int {
    val context = LocalContext.current
    val scale = remember(context) {
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f)
    }
    return if (scale <= 0f) 0 else ms
}

@Composable
internal fun <T> motion(ms: Int): androidx.compose.animation.core.FiniteAnimationSpec<T> = tween(motionMs(ms), easing = FastOutSlowInEasing)

/** Slight press-down feedback for a large button; [source] is the one passed to its clickable. */
@Composable
internal fun Modifier.pressFeedback(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, motion(150), label = "press")
    return graphicsLayer { scaleX = scale; scaleY = scale }
}
