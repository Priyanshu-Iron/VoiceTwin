package com.voicetwin.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.voicetwin.R
import com.voicetwin.engine.api.Lang

/**
 * VoiceTwin's palette. The app is a dark "stage" for the voice; the two accents are not decoration:
 * marigold always means Hindi and lagoon always means English (lines, waveform, engine labels).
 *
 * The stage is true black: on an OLED panel those pixels are off, which saves battery and makes the
 * accents glow. Cards sit one cool step above it (Deck), and edges and dialogs one more (Rim).
 */
object Twin {
    val Ink = Color(0xFF000000)
    val Deck = Color(0xFF13151C)
    val Rim = Color(0xFF262A36)
    val Paper = Color(0xFFF2EEE6)
    val Mist = Color(0xFF9AA3BF)
    val Marigold = Color(0xFFF4A63A)
    val Lagoon = Color(0xFF3FC1AE)
    val Rose = Color(0xFFFF7A85)

    fun of(lang: Lang): Color = if (lang == Lang.HI) Marigold else Lagoon
}

private val scheme = darkColorScheme(
    primary = Twin.Paper,
    onPrimary = Twin.Ink,
    primaryContainer = Twin.Rim,
    onPrimaryContainer = Twin.Paper,
    secondary = Twin.Lagoon,
    onSecondary = Twin.Ink,
    secondaryContainer = Color(0xFF1F4A47),
    onSecondaryContainer = Twin.Paper,
    tertiary = Twin.Marigold,
    onTertiary = Twin.Ink,
    tertiaryContainer = Color(0xFF5A3F1A),
    onTertiaryContainer = Twin.Paper,
    background = Twin.Ink,
    onBackground = Twin.Paper,
    surface = Twin.Ink,
    onSurface = Twin.Paper,
    surfaceVariant = Twin.Deck,
    onSurfaceVariant = Twin.Mist,
    surfaceContainerLowest = Twin.Ink,
    surfaceContainerLow = Twin.Deck,
    surfaceContainer = Twin.Deck,
    surfaceContainerHigh = Twin.Rim,
    surfaceContainerHighest = Twin.Rim,
    outline = Color(0xFF474D60),
    outlineVariant = Twin.Rim,
    error = Twin.Rose,
    onError = Twin.Ink,
)

/** Mukta (Ek Type, SIL OFL 1.1): one family drawn for Devanagari and Latin together, so Hinglish reads as one voice. */
val Mukta = FontFamily(
    Font(R.font.mukta_regular, FontWeight.Normal),
    Font(R.font.mukta_medium, FontWeight.Medium),
    Font(R.font.mukta_semibold, FontWeight.SemiBold),
    Font(R.font.mukta_bold, FontWeight.Bold),
    Font(R.font.mukta_extrabold, FontWeight.ExtraBold),
)

private val base = Typography()

private fun TextStyle.m(weight: FontWeight? = null, size: Int? = null, line: Int? = null, track: Double? = null) = copy(
    fontFamily = Mukta,
    fontWeight = weight ?: fontWeight,
    fontSize = size?.sp ?: fontSize,
    lineHeight = line?.sp ?: lineHeight,
    letterSpacing = track?.em ?: letterSpacing,
)

/** Heavy, tight display for names; calm reading sizes with room for Devanagari's matras. */
private val type = Typography(
    displayLarge = base.displayLarge.m(FontWeight.ExtraBold, 54, 56, -0.02),
    displayMedium = base.displayMedium.m(FontWeight.ExtraBold, track = -0.02),
    displaySmall = base.displaySmall.m(FontWeight.Bold, 34, 40, -0.01),
    headlineLarge = base.headlineLarge.m(FontWeight.Bold),
    headlineMedium = base.headlineMedium.m(FontWeight.Bold),
    headlineSmall = base.headlineSmall.m(FontWeight.SemiBold),
    titleLarge = base.titleLarge.m(FontWeight.SemiBold, 22, 30),
    titleMedium = base.titleMedium.m(FontWeight.SemiBold, line = 22),
    titleSmall = base.titleSmall.m(FontWeight.SemiBold),
    bodyLarge = base.bodyLarge.m(size = 17, line = 24),
    bodyMedium = base.bodyMedium.m(size = 15, line = 21),
    bodySmall = base.bodySmall.m(size = 13, line = 18),
    labelLarge = base.labelLarge.m(FontWeight.SemiBold, 15, track = 0.01),
    labelMedium = base.labelMedium.m(FontWeight.Medium, 13),
    labelSmall = base.labelSmall.m(FontWeight.Medium),
)

/** The line being spoken on the Speak screen: large enough to read from across a table. */
val SpokenNow = TextStyle(fontFamily = Mukta, fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold)

@Composable
fun VoiceTwinTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = type, content = content)
}
