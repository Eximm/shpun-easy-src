package online.shpyn.easy

import androidx.annotation.Keep
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import com.v2ray.ang.AngApplication
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.compose.Brand

/**
 * Shpun look for the upstream (advanced) screens, resolved by name from the manifest (A-018, #17).
 * Colours: branding/README.md (ShpunApp tokens). Upstream-only drawer entries are hidden:
 * the promotion link is an advertisement and the update check offers v2rayNG releases.
 */
@Keep
object EasyBrand : Brand.Spec {
    private val Bg = Color(0xFF0B0F17)
    private val Surface = Color(0xFF131925)
    private val SurfaceHigh = Color(0xFF1B2230)
    private val Accent = Color(0xFF7C5CFF)
    private val Accent2 = Color(0xFF4DD7FF)
    private val Text = Color(0xF0FFFFFF)
    private val Muted = Color(0xC0FFFFFF)

    override val colorScheme = darkColorScheme(
        primary = Accent2,
        onPrimary = Color(0xFF050A14),
        primaryContainer = Color(0xFF2A2260),
        onPrimaryContainer = Text,
        secondary = Accent,
        onSecondary = Color.White,
        secondaryContainer = Color(0xFF2A2260),
        onSecondaryContainer = Text,
        tertiary = Color(0xFF2BE38F),
        onTertiary = Color(0xFF00210F),
        error = Color(0xFFFF4D6D),
        onError = Color.White,
        errorContainer = Color(0xFF5C1020),
        onErrorContainer = Color(0xFFFFDAD6),
        background = Bg,
        onBackground = Text,
        surface = Bg,
        onSurface = Text,
        surfaceVariant = SurfaceHigh,
        onSurfaceVariant = Muted,
        outline = Color(0x52FFFFFF),
        outlineVariant = Color(0x1FFFFFFF),
        inverseSurface = Text,
        inverseOnSurface = Bg,
        inversePrimary = Accent,
        scrim = Color.Black,
        surfaceTint = Accent,
        surfaceContainerLowest = Color(0xFF070A10),
        surfaceContainerLow = Color(0xFF0F141E),
        surfaceContainer = Surface,
        surfaceContainerHigh = SurfaceHigh,
        surfaceContainerHighest = Color(0xFF232B3B),
    )
    override val accent = Accent
    override val pingGood = Color(0xFF2BE38F)
    override val pingBad = Color(0xFFFF4D6D)
    override val hiddenDrawerItems = setOf("Promotion", "CheckUpdate")

    private fun str(id: Int) = AngApplication.application.getString(id)
    override val sourceCodeUrl: String get() = str(R.string.easy_source_url)
    override val feedbackUrl: String? get() = EasyStore.supportLink() ?: str(R.string.easy_support_url).takeIf { it.isNotBlank() }
    override val telegramUrl: String? = null
    // Shpun privacy policy is an owner decision; v2rayNG's policy does not describe this product.
    override val privacyPolicyUrl: String? = null
    override val upstreamNotice: String get() = str(R.string.easy_upstream_notice)
}
