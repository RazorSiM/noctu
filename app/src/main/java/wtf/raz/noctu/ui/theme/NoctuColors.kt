package wtf.raz.noctu.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Semantic color tokens for Noctu's OLED-first themes. */
@Immutable
data class NoctuColors(
    val ground: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val border: Color,
    val borderSubtle: Color,
    val ink: Color,
    val inkStrong: Color,
    val inkMuted: Color,
    val inkStatus: Color,
    val accent: Color,
    val accentDim: Color,
    val ok: Color,
    val danger: Color,
)

val OledWarmColors = NoctuColors(
    ground = Color(0xFF000000),
    surface = Color(0xFF0C0C0B),
    surfaceRaised = Color(0xFF161614),
    border = Color(0xFF22221F),
    borderSubtle = Color(0xFF151513),
    ink = Color(0xFFDCD8D0),
    inkStrong = Color(0xFFF2EFE9),
    inkMuted = Color(0xFF848078),
    inkStatus = Color(0xFF57544E),
    accent = Color(0xFFC8A86B),
    accentDim = Color(0xFF2B2416),
    ok = Color(0xFF6E9E76),
    danger = Color(0xFFB85C52),
)

val OledWhiteColors = OledWarmColors.copy(
    ink = Color(0xFFFFFFFF),
    inkStrong = Color(0xFFFFFFFF),
    inkStatus = Color(0xFF6E6E6E),
)

val CharcoalColors = OledWarmColors.copy(
    ground = Color(0xFF141413),
    surface = Color(0xFF1C1C1A),
    surfaceRaised = Color(0xFF262623),
    ink = Color(0xFFD8D4CC),
)

val SepiaColors = NoctuColors(
    ground = Color(0xFFF2E9D8),
    surface = Color(0xFFE9DEC9),
    surfaceRaised = Color(0xFFDFD2BA),
    border = Color(0xFFD0C2A8),
    borderSubtle = Color(0xFFDDD1BA),
    ink = Color(0xFF2E261C),
    inkStrong = Color(0xFF1A140E),
    inkMuted = Color(0xFF6E6252),
    inkStatus = Color(0xFF8C7D69),
    accent = Color(0xFF8C5E2A),
    accentDim = Color(0xFFE4D3B5),
    ok = Color(0xFF4E7A56),
    danger = Color(0xFF9C443B),
)

val DaylightColors = NoctuColors(
    ground = Color(0xFFFAF8F4),
    surface = Color(0xFFF1EEE8),
    surfaceRaised = Color(0xFFE7E3DA),
    border = Color(0xFFDCD7CD),
    borderSubtle = Color(0xFFEAE5DC),
    ink = Color(0xFF1E1D1B),
    inkStrong = Color(0xFF111110),
    inkMuted = Color(0xFF6B675F),
    inkStatus = Color(0xFF8A857C),
    accent = Color(0xFF8A6528),
    accentDim = Color(0xFFEFE6D4),
    ok = Color(0xFF4E7A56),
    danger = Color(0xFF9C443B),
)

fun colorsForTheme(theme: ReadingTheme): NoctuColors = when (theme) {
    ReadingTheme.OLED_WARM -> OledWarmColors
    ReadingTheme.OLED_WHITE -> OledWhiteColors
    ReadingTheme.CHARCOAL -> CharcoalColors
    ReadingTheme.SEPIA -> SepiaColors
    ReadingTheme.DAYLIGHT -> DaylightColors
}

val LocalNoctuColors = staticCompositionLocalOf { OledWarmColors }
