package com.stanaudio.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stanaudio.app.R

/**
 * Design tokens ("sunlit studio on warm paper", docs/DESIGN.md):
 * warm cream canvas, white cards, near-black ink, one amber action colour,
 * lime only for things that make sound, pastel panel tints for tracks.
 */
object Palette {
    val AmberPulse = Color(0xFFF9A916)   // the only fill for primary actions
    val LimeSignal = Color(0xFFA0F32F)   // audio-active elements only
    val LavenderWash = Color(0xFFC4BAE3)
    val MustardField = Color(0xFFE1CA46)
    val SageMist = Color(0xFF9FC2C7)
    val KhakiPaper = Color(0xFFE5DFC8)
    val RoseClay = Color(0xFFE8B4A0)     // fifth track tint, same family as the panels
    val WarmCanvas = Color(0xFFF4F1EC)
    val PurePaper = Color(0xFFFFFFFF)
    val PaleMist = Color(0xFFE2E2E7)
    val Hairline = Color(0xFFD2D1DB)
    val InkStone = Color(0xFF27262B)
    val Charcoal = Color(0xFF000000)
    val Ash = Color(0xFF737170)
    val ClipRed = Color(0xFFE5484D)

    // Dark variant of the same palette.
    val NightCanvas = Color(0xFF1D1C20)
    val NightCard = Color(0xFF27262B)
    val NightMist = Color(0xFF34333A)
    val NightHairline = Color(0xFF3D3B42)
    val NightAsh = Color(0xFFA7A4A0)
}

/** Colours that Material's scheme has no slot for. */
@Immutable
data class StanColors(
    val canvas: Color,
    val card: Color,
    val ink: Color,
    val muted: Color,
    val hairline: Color,
    val laneAlt: Color,
    val action: Color,
    val onAction: Color,
    val audio: Color,
    val clipping: Color,
    /** Waveforms and fade curves are drawn in this on top of the pastel track tints. */
    val waveformInk: Color,
    val trackTints: List<Color>,
)

private val LightStan = StanColors(
    canvas = Palette.WarmCanvas,
    card = Palette.PurePaper,
    ink = Palette.Charcoal,
    muted = Palette.Ash,
    hairline = Palette.Hairline,
    laneAlt = Palette.PurePaper,
    action = Palette.AmberPulse,
    onAction = Palette.Charcoal,
    audio = Palette.LimeSignal,
    clipping = Palette.ClipRed,
    waveformInk = Palette.InkStone,
    trackTints = listOf(Palette.LavenderWash, Palette.MustardField, Palette.SageMist, Palette.KhakiPaper, Palette.RoseClay),
)

private val DarkStan = LightStan.copy(
    canvas = Palette.NightCanvas,
    card = Palette.NightCard,
    ink = Palette.WarmCanvas,
    muted = Palette.NightAsh,
    hairline = Palette.NightHairline,
    laneAlt = Palette.NightCard,
)

val LocalStanColors = staticCompositionLocalOf { LightStan }

private val LightScheme = lightColorScheme(
    primary = Palette.InkStone,
    onPrimary = Palette.PurePaper,
    primaryContainer = Palette.InkStone,
    onPrimaryContainer = Palette.PurePaper,
    secondary = Palette.InkStone,
    onSecondary = Palette.PurePaper,
    secondaryContainer = Palette.PaleMist,
    onSecondaryContainer = Palette.Charcoal,
    tertiary = Palette.AmberPulse,
    onTertiary = Palette.Charcoal,
    background = Palette.WarmCanvas,
    onBackground = Palette.Charcoal,
    surface = Palette.WarmCanvas,
    onSurface = Palette.Charcoal,
    surfaceVariant = Palette.PaleMist,
    onSurfaceVariant = Palette.Ash,
    surfaceContainerLowest = Palette.PurePaper,
    surfaceContainerLow = Palette.PurePaper,
    surfaceContainer = Palette.PurePaper,
    surfaceContainerHigh = Palette.PurePaper,
    surfaceContainerHighest = Palette.PaleMist,
    surfaceBright = Palette.PurePaper,
    outline = Palette.Charcoal,
    outlineVariant = Palette.Hairline,
    error = Palette.ClipRed,
)

private val DarkScheme = darkColorScheme(
    primary = Palette.WarmCanvas,
    onPrimary = Palette.InkStone,
    primaryContainer = Palette.WarmCanvas,
    onPrimaryContainer = Palette.InkStone,
    secondary = Palette.WarmCanvas,
    onSecondary = Palette.InkStone,
    secondaryContainer = Palette.NightMist,
    onSecondaryContainer = Palette.WarmCanvas,
    tertiary = Palette.AmberPulse,
    onTertiary = Palette.Charcoal,
    background = Palette.NightCanvas,
    onBackground = Palette.WarmCanvas,
    surface = Palette.NightCanvas,
    onSurface = Palette.WarmCanvas,
    surfaceVariant = Palette.NightMist,
    onSurfaceVariant = Palette.NightAsh,
    surfaceContainerLowest = Palette.NightCard,
    surfaceContainerLow = Palette.NightCard,
    surfaceContainer = Palette.NightCard,
    surfaceContainerHigh = Palette.NightCard,
    surfaceContainerHighest = Palette.NightMist,
    surfaceBright = Palette.NightCard,
    outline = Palette.WarmCanvas,
    outlineVariant = Palette.NightHairline,
    error = Palette.ClipRed,
)

/** Inter, two weights only: 400 for reading, 700 for everything that speaks up. */
val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_bold, FontWeight.Bold),
)

private fun style(size: Int, line: Int, tracking: Double, bold: Boolean) = TextStyle(
    fontFamily = Inter,
    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = tracking.sp,
)

private val StanTypography = Typography(
    displayLarge = style(40, 46, -0.84, true),
    displayMedium = style(40, 46, -0.84, true),
    displaySmall = style(30, 40, -0.51, true),
    headlineLarge = style(30, 40, -0.51, true),
    headlineMedium = style(30, 40, -0.51, true),
    headlineSmall = style(20, 30, -0.3, true),
    titleLarge = style(20, 30, -0.3, true),
    titleMedium = style(18, 28, -0.2, true),
    titleSmall = style(16, 25, -0.1, true),
    bodyLarge = style(16, 25, -0.1, false),
    bodyMedium = style(14, 20, -0.09, false),
    bodySmall = style(12, 18, -0.07, false),
    labelLarge = style(14, 20, -0.09, true),
    labelMedium = style(12, 18, -0.07, true),
    labelSmall = style(12, 18, -0.07, true),
)

/** Cards, sheets and dialogs are near-sharp (4 dp); buttons and toggles are pills (Material's default). */
private val StanShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(4.dp),
    large = RoundedCornerShape(4.dp),
    extraLarge = RoundedCornerShape(4.dp),
)

/** Light by default (the design is light); follows the system when it asks for dark. */
@Composable
fun StanAudioTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalStanColors provides if (darkTheme) DarkStan else LightStan) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkScheme else LightScheme,
            typography = StanTypography,
            shapes = StanShapes,
            content = content,
        )
    }
}

/** Shortcut: `Stan.colors.action`. */
object Stan {
    val colors: StanColors
        @Composable get() = LocalStanColors.current
}
