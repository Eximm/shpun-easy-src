package online.shpyn.easy.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import online.shpyn.easy.core.network.ConnectionMode
import online.shpyn.easy.core.slots.SlotId
import online.shpyn.easy.core.slots.SlotProblem
import online.shpyn.easy.core.slots.SlotStatus
import java.text.DateFormat
import java.util.Date

/** Shpun brand tokens, see branding/README.md (from shpun-app web/src/index.css). */
object ShpunColors {
    val Bg = Color(0xFF0B0F17)
    val Surface = Color(0xFF161B26)
    val Accent = Color(0xFF7C5CFF)
    val Accent2 = Color(0xFF4DD7FF)
    val Ok = Color(0xFF2BE38F)
    val Warn = Color(0xFFF59E0B)
    val Danger = Color(0xFFFF4D6D)
    val Info = Color(0xFF60A5FA)
    val Text = Color(0xEBFFFFFF)
    val Muted = Color(0xC0FFFFFF) // >= 0.75 alpha: readable for elderly users

    // 2026-12 redesign (docs/design/2026-12-16-easy-redesign-mockup.html): deeper base, two surface tones,
    // violet-tinted frames and the gradient of the app icon.
    val Base = Color(0xFF070C16)
    val S1 = Color(0xFF111A2A)
    val S2 = Color(0xFF182337)
    val Line = Color(0x2B9696FF)
    val LineStrong = Color(0x61A096FF)
    val OkSoft = Color(0xFFA3F0CB)
    val BrandViolet = Color(0xFFC04DFF)
    val BrandBlue = Color(0xFF5C5CFF)
    val BrandCyan = Color(0xFF33D1FF)
    val Live = Color(0xFF3CC8E8)
    val Green = Color(0xFF3DDC97)
}

/** The icon's gradient: violet → blue → cyan. */
val BrandBrush = androidx.compose.ui.graphics.Brush.linearGradient(listOf(ShpunColors.BrandViolet, ShpunColors.BrandBlue, ShpunColors.BrandCyan))
val BrandDeepBrush = androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF7B3FE4), Color(0xFF3F53E6)))
val BrandTintBrush = androidx.compose.ui.graphics.Brush.linearGradient(listOf(ShpunColors.BrandViolet.copy(alpha = 0.22f), ShpunColors.BrandCyan.copy(alpha = 0.14f)))

@Composable
fun ShpunTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = ShpunColors.Accent,
            secondary = ShpunColors.Accent2,
            background = ShpunColors.Base,
            surface = ShpunColors.Surface,
            onPrimary = Color.White,
            onBackground = ShpunColors.Text,
            onSurface = ShpunColors.Text,
            error = ShpunColors.Danger,
        ),
        content = content,
    )
}

@Composable
fun slotName(slot: SlotId): String = stringResource(
    when (slot) {
        SlotId.WIFI -> R.string.easy_slot_wifi
        SlotId.MOBILE -> R.string.easy_slot_mobile
    }
)
