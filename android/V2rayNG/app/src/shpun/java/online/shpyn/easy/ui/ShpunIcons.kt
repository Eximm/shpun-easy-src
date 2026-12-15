package online.shpyn.easy.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Own line icons on a 24-unit grid (no icon library in the app; Shpun look, not Material). */
enum class ShpunIcon { POWER, REFRESH, HELP, HOME, LIST, GEAR, BACK, CHEVRON, BOLT, SUBS, CHAT, CODE, INFO, TRASH, QR, LINK, SLIDERS, PLUS, PENCIL, CHECK, ALERT, ERROR, PHONE, WALLET, NEWS, CLOSE }

@Composable
fun ShpunIconView(icon: ShpunIcon, tint: Color, size: Dp = 24.dp, stroke: Float = 2f, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val u = this.size.minDimension / 24f
        val st = Stroke(width = stroke * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun p(vararg pts: Float) = Path().apply {
            moveTo(pts[0] * u, pts[1] * u)
            var i = 2
            while (i < pts.size) { lineTo(pts[i] * u, pts[i + 1] * u); i += 2 }
        }
        fun line(vararg pts: Float) = drawPath(p(*pts), tint, style = st)
        fun arc(cx: Float, cy: Float, r: Float, start: Float, sweep: Float) =
            drawArc(tint, start, sweep, false, Offset((cx - r) * u, (cy - r) * u), Size(2 * r * u, 2 * r * u), style = st)
        when (icon) {
            ShpunIcon.PHONE -> { line(7f, 3f, 17f, 3f, 17f, 21f, 7f, 21f, 7f, 3f); line(10.5f, 18f, 13.5f, 18f) }
            ShpunIcon.WALLET -> { line(3f, 7f, 19f, 7f, 19f, 19f, 3f, 19f, 3f, 7f); line(3f, 7f, 15f, 4f, 16f, 7f); line(15f, 13f, 21f, 13f) }
            ShpunIcon.NEWS -> { line(4f, 5f, 20f, 5f, 20f, 19f, 4f, 19f, 4f, 5f); line(7.5f, 9f, 16.5f, 9f); line(7.5f, 12.5f, 16.5f, 12.5f); line(7.5f, 16f, 12.5f, 16f) }
            ShpunIcon.CHECK -> line(6f, 12.5f, 10.2f, 16.5f, 18f, 8f)
            ShpunIcon.ALERT -> { line(12f, 3.5f, 21.5f, 20f, 2.5f, 20f, 12f, 3.5f); line(12f, 9.5f, 12f, 14f); drawCircle(tint, 1.1f * u, Offset(12f * u, 17f * u)) }
            ShpunIcon.ERROR, ShpunIcon.CLOSE -> { line(7f, 7f, 17f, 17f); line(17f, 7f, 7f, 17f) }
            ShpunIcon.PENCIL -> { line(4f, 20f, 4.5f, 16f, 15.5f, 5f, 19f, 8.5f, 8f, 19.5f, 4f, 20f); line(13f, 7.5f, 16.5f, 11f) }
            ShpunIcon.POWER -> { line(12f, 3f, 12f, 11f); arc(12f, 13f, 8f, 305f, 290f) }
            ShpunIcon.REFRESH -> {
                arc(12f, 12f, 8f, 200f, 140f); line(4.5f, 5f, 4.5f, 9.3f, 8.8f, 9.3f)
                arc(12f, 12f, 8f, 20f, 140f); line(19.5f, 19f, 19.5f, 14.7f, 15.2f, 14.7f)
            }
            ShpunIcon.HELP -> {
                drawCircle(tint, 9f * u, Offset(12f * u, 12f * u), style = st)
                arc(12f, 9.5f, 2.6f, 180f, 250f); line(12.9f, 12f, 12f, 12.8f, 12f, 14f)
                drawCircle(tint, 1.1f * u, Offset(12f * u, 17.2f * u))
            }
            ShpunIcon.HOME -> { line(3f, 11f, 12f, 4f, 21f, 11f); line(5f, 10f, 5f, 20f, 19f, 20f, 19f, 10f) }
            ShpunIcon.LIST -> {
                for (y in listOf(6f, 12f, 18f)) { line(8f, y, 21f, y); drawCircle(tint, 1.2f * u, Offset(4f * u, y * u)) }
            }
            ShpunIcon.GEAR -> {
                drawCircle(tint, 3.2f * u, Offset(12f * u, 12f * u), style = st)
                drawCircle(tint, 7f * u, Offset(12f * u, 12f * u), style = st)
                for (k in 0 until 8) {
                    val a = Math.toRadians(k * 45.0)
                    val c = kotlin.math.cos(a).toFloat(); val s = kotlin.math.sin(a).toFloat()
                    line(12f + 7f * c, 12f + 7f * s, 12f + 9.6f * c, 12f + 9.6f * s)
                }
            }
            ShpunIcon.BACK -> line(15f, 5f, 8f, 12f, 15f, 19f)
            ShpunIcon.CHEVRON -> line(9f, 5f, 16f, 12f, 9f, 19f)
            ShpunIcon.SUBS -> {
                drawRoundRect(tint, Offset(4f * u, 9f * u), Size(16f * u, 11f * u), androidx.compose.ui.geometry.CornerRadius(2f * u), style = st)
                line(6f, 6.5f, 18f, 6.5f); line(8f, 4f, 16f, 4f)
            }
            ShpunIcon.CHAT -> {
                drawPath(p(4f, 5f, 20f, 5f, 20f, 16f, 11f, 16f, 7f, 20f, 7f, 16f, 4f, 16f).apply { close() }, tint, style = st)
                line(8f, 9.5f, 16f, 9.5f); line(8f, 12.5f, 13f, 12.5f)
            }
            ShpunIcon.CODE -> { line(8f, 7f, 3f, 12f, 8f, 17f); line(16f, 7f, 21f, 12f, 16f, 17f); line(13.5f, 5f, 10.5f, 19f) }
            ShpunIcon.INFO -> {
                drawCircle(tint, 9f * u, Offset(12f * u, 12f * u), style = st)
                line(12f, 11f, 12f, 16.5f); drawCircle(tint, 1.1f * u, Offset(12f * u, 7.8f * u))
            }
            ShpunIcon.TRASH -> {
                line(4f, 6.5f, 20f, 6.5f); line(9.5f, 6.5f, 9.5f, 4f, 14.5f, 4f, 14.5f, 6.5f)
                line(6f, 6.5f, 7f, 20f, 17f, 20f, 18f, 6.5f); line(10f, 10f, 10f, 16.5f); line(14f, 10f, 14f, 16.5f)
            }
            ShpunIcon.QR -> {
                for ((x, y) in listOf(4f to 4f, 14f to 4f, 4f to 14f)) {
                    drawRoundRect(tint, Offset(x * u, y * u), Size(6f * u, 6f * u), androidx.compose.ui.geometry.CornerRadius(1f * u), style = st)
                }
                line(14f, 14f, 14f, 20f); line(17f, 14f, 20f, 14f); line(17f, 17f, 17f, 20f, 20f, 20f)
            }
            ShpunIcon.LINK -> {
                arc(8.5f, 15.5f, 3.6f, 45f, 270f); arc(15.5f, 8.5f, 3.6f, 225f, 270f); line(9.5f, 14.5f, 14.5f, 9.5f)
            }
            ShpunIcon.SLIDERS -> {
                line(4f, 7f, 20f, 7f); line(4f, 17f, 20f, 17f)
                drawCircle(tint, 2.2f * u, Offset(9f * u, 7f * u)); drawCircle(tint, 2.2f * u, Offset(15f * u, 17f * u))
            }
            ShpunIcon.PLUS -> { line(12f, 5f, 12f, 19f); line(5f, 12f, 19f, 12f) }
            ShpunIcon.BOLT -> drawPath(p(13f, 2f, 4f, 14f, 11f, 14f, 10f, 22f, 19f, 10f, 12f, 10f).apply { close() }, tint, style = st)
        }
    }
}

