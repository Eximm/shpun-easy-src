package online.shpyn.easy.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** What the header logo shows: the tunnel's state. */
enum class LogoState { OFF, CONNECTING, ON }

// The Shpun shield-and-bolt in a 40×40 box: the same vector as the app icon (branding/source/shpun-easy-mark.svg, #7).
private const val MARK = "M 34.50,9.68 Q 20.04,2.06 5.64,9.54 C 5.50,15.88 8.56,24.08 13.41,29.28 L 18.82,21.58 L 14.12,25.29 C 11.27,21.58 9.13,16.59 8.85,11.68 Q 17.68,7.55 26.88,9.47 L 20.82,15.38 L 24.60,15.31 L 29.65,10.89 L 31.22,11.46 C 31.22,19.09 27.09,26.93 20.04,30.49 L 17.68,28.78 L 27.73,17.09 L 17.83,16.10 L 22.17,11.11 L 12.70,17.95 L 22.03,19.30 L 15.05,30.63 Q 17.26,33.20 20.11,34.76 C 27.09,30.85 33.64,21.94 34.50,9.68Z"

/**
 * Animated brand mark of the header. On opening the shield is drawn and the bolt pops in; while connecting a
 * shine runs over it; when protected a green ring lights up and the bolt flashes. Every few seconds the bolt
 * "charges" (as on ShpunApp's login screen). With system animations off everything is drawn at once and still.
 */
@Composable
fun BrandLogo(state: LogoState, size: Dp = 40.dp) {
    val still = motionMs(100) == 0
    val mark = remember { PathParser().parsePathString(MARK).toPath() }
    val markLen = remember { PathMeasure().apply { setPath(mark, true) }.length }

    val draw = remember { Animatable(if (still) 1f else 0f) }
    val pop = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (still) return@LaunchedEffect
        delay(150); draw.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
    }
    LaunchedEffect(Unit) {
        if (still) return@LaunchedEffect
        delay(800); pop.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
    }
    // Flash once when protection turns on.
    val flash = remember { Animatable(1f) }
    LaunchedEffect(state) {
        if (state == LogoState.ON && !still) {
            flash.animateTo(1.25f, tween(240)); flash.animateTo(1f, tween(360))
        }
    }
    // Periodic "charge" of the bolt, every 7 s.
    val charge = remember { Animatable(0f) }
    LaunchedEffect(still) {
        if (still) return@LaunchedEffect
        delay(2000)
        while (true) {
            charge.animateTo(1f, tween(450)); charge.animateTo(0f, tween(550)); delay(6000)
        }
    }
    val loop = rememberInfiniteTransition(label = "logo")
    val shine by loop.animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "shine")
    val pulse by loop.animateFloat(1f, 0.55f, infiniteRepeatable(tween(550), RepeatMode.Reverse), label = "pulse")
    val ring by animateFloatAsState(if (state == LogoState.ON) 1f else 0f, motion(500), label = "ring")

    Box(Modifier.size(size).drawBehind {
        if (ring > 0f) {
            val r = CornerRadius(14.dp.toPx())
            drawRoundRect(ShpunColors.Green.copy(alpha = 0.35f * ring), Offset(-5.dp.toPx(), -5.dp.toPx()),
                Size(this.size.width + 10.dp.toPx(), this.size.height + 10.dp.toPx()), CornerRadius(17.dp.toPx()))
            drawRoundRect(ShpunColors.Green.copy(alpha = 0.6f * ring), Offset(-3.dp.toPx(), -3.dp.toPx()),
                Size(this.size.width + 6.dp.toPx(), this.size.height + 6.dp.toPx()), r, style = Stroke(3.dp.toPx()))
        }
    }) {
        Canvas(Modifier.size(size)) {
            val k = this.size.width / 40f
            val corner = CornerRadius(12f * k)
            val tile = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, this@Canvas.size.width, this@Canvas.size.height, corner)) }
            clipPath(tile) {
                drawRect(Brush.linearGradient(listOf(ShpunColors.BrandViolet, ShpunColors.BrandBlue, ShpunColors.BrandCyan),
                    Offset.Zero, Offset(this.size.width, this.size.height)))
                scale(k, k, Offset.Zero) {
                    val markScale = (0.92f + 0.08f * pop.value) * flash.value * (1f + 0.06f * charge.value)
                    val fillAlpha = pop.value * (if (state == LogoState.CONNECTING && !still) pulse else 1f)
                    withTransform({ scale(markScale, markScale, Offset(20f, 20.3f)) }) {
                        // Opening: the outline is drawn from start to end, then the mark fills in.
                        if (draw.value < 1f || pop.value < 1f) {
                            val part = Path().also { PathMeasure().apply { setPath(mark, true) }.getSegment(0f, markLen * draw.value, it, true) }
                            drawPath(part, Color.White, style = Stroke(1.2f, join = StrokeJoin.Round))
                        }
                        if (charge.value > 0f) drawPath(mark, ShpunColors.Accent2.copy(alpha = 0.6f * charge.value), style = Stroke(2.2f, join = StrokeJoin.Round))
                        drawPath(mark, Color.White.copy(alpha = fillAlpha))
                    }
                    if (state == LogoState.CONNECTING && !still) {
                        rotate(20f, Offset.Zero) {
                            drawRect(Color.White.copy(alpha = 0.45f), Offset(-30f + 80f * shine, -10f), Size(14f, 60f))
                        }
                    }
                }
            }
        }
    }
}

/** "Shpun" in the brand gradient, "Easy" in white. */
@Composable
fun BrandTitle() {
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(brush = BrandBrush)) { append("Shpun") }
            append(" Easy")
        },
        color = ShpunColors.Text, fontSize = 23.sp, fontWeight = FontWeight.Bold, maxLines = 1,
    )
}
