package online.shpyn.easy.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import online.shpyn.easy.core.bundle.BundleSummary
import online.shpyn.easy.core.bundle.Traffic
import online.shpyn.easy.core.slots.SlotId
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * #37: traffic of the mode in use on Home, as in Happ: the running profile while connected (with Auto that is
 * the profile actually chosen for the current network or the fallback), the next connection's profile before.
 * Figures come from this profile's last panel headers only; the two modes are never summed. Only the selected mode is displayed.
 */
@Composable
internal fun ModeTraffic(slot: SlotId, bundle: BundleSummary, modifier: Modifier = Modifier) {
    val traffic = if (slot == SlotId.WIFI) bundle.main else bundle.mobile
    val mode = stringResource(if (slot == SlotId.WIFI) R.string.easy_traffic_mode_main else R.string.easy_traffic_mode_mobile)
    val refill = if (slot == SlotId.MOBILE) bundle.refillAt else null
    Column(modifier.fillMaxWidth().animateContentSize(motion<androidx.compose.ui.unit.IntSize>(200)), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when (traffic) {
            null, Traffic.Unknown -> Text(stringResource(R.string.easy_traffic_mode_unknown, mode), color = ShpunColors.Muted, fontSize = 17.sp)
            is Traffic.Unlimited -> {
                val line = traffic.usedBytes?.let {
                    stringResource(R.string.easy_traffic_mode_used, mode, formatBytes(it), "∞")
                } ?: stringResource(R.string.easy_traffic_mode_unlimited, mode)
                Text(line, color = ShpunColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                // A full accent strip denotes unlimited service. Never announce 100% used.
                androidx.compose.runtime.key(slot, "unlimited") { UsageBar(null) }
            }
            is Traffic.Limited -> {
                Text(stringResource(R.string.easy_traffic_mode_used, mode, formatBytes(traffic.usedBytes), formatBytes(traffic.totalBytes)),
                    color = ShpunColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                androidx.compose.runtime.key(slot, "metered") { UsageBar(traffic.fraction) }
                val over = traffic.usedBytes >= traffic.totalBytes
                val left = if (over) stringResource(R.string.easy_traffic_exhausted)
                    else stringResource(R.string.easy_traffic_left, formatBytes(traffic.remainingBytes))
                val line = refill?.let { left + " · " + stringResource(R.string.easy_traffic_refill, shortDate(it)) } ?: left
                Text(line, color = if (over) ShpunColors.Warn else ShpunColors.Muted, fontSize = 16.sp)
            }
        }
    }
}

@Composable
private fun UsageBar(fraction: Float?) {
    val f = fraction?.coerceIn(0f, 1f) ?: 1f
    val shown by animateFloatAsState(f, motion(250), label = "usage")
    val description = if (fraction == null) stringResource(R.string.easy_traffic_unlimited)
        else stringResource(R.string.easy_traffic_percent, (f * 100).toInt())
    val shape = RoundedCornerShape(6.dp)
    Box(
        Modifier.fillMaxWidth().height(10.dp).clip(shape).background(Color.White.copy(alpha = 0.10f))
            .semantics {
                contentDescription = description
                if (fraction != null) progressBarRangeInfo = ProgressBarRangeInfo(f, 0f..1f)
            },
    ) {
        val warn = fraction != null && f >= 1f
        val still = motionMs(100) == 0
        val sweep = androidx.compose.animation.core.rememberInfiniteTransition(label = "sweep")
        // A rare light sweep along the bar, as on ShpunApp's service bar: 3.2 s period, moving only the last 40%.
        val t by sweep.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(3200)), label = "t")
        Box(
            Modifier.fillMaxHeight().fillMaxWidth(shown).clip(shape).background(if (warn) WarnBrush else BrandBrush)
                .drawWithContent {
                    drawContent()
                    if (!still && !warn && t > 0.6f) {
                        val x = (-1.2f + 2.4f * ((t - 0.6f) / 0.4f).coerceAtMost(1f)) * size.width
                        drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.4f), Color.Transparent),
                            startX = x, endX = x + size.width), topLeft = androidx.compose.ui.geometry.Offset(x, 0f),
                            size = androidx.compose.ui.geometry.Size(size.width, size.height))
                    }
                },
        )
    }
}

private val WarnBrush = androidx.compose.ui.graphics.SolidColor(ShpunColors.Warn)

/** "15.12" this year, "15.12.2027" otherwise. */
internal fun shortDate(epochSec: Long): String {
    val d = Date(epochSec * 1000)
    val sameYear = Calendar.getInstance().get(Calendar.YEAR) == Calendar.getInstance().apply { time = d }.get(Calendar.YEAR)
    return SimpleDateFormat(if (sameYear) "dd.MM" else "dd.MM.yyyy", Locale.getDefault()).format(d)
}
