package wtf.raz.noctu.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

/** Accessor for Noctu's OLED colors and editorial typography tokens. */
object NoctuTheme {
    val colors: NoctuColors
        @Composable get() = LocalNoctuColors.current

    val typography: NoctuTypography
        @Composable get() = LocalNoctuTypography.current
}

/** Provides Noctu's zero-shadow, hairline-separated OLED design tokens to Compose trees. */
@Composable
fun NoctuTheme(
    theme: ReadingTheme = ReadingTheme.OLED_WARM,
    content: @Composable () -> Unit,
) {
    val colors = colorsForTheme(theme)
    val materialScheme = if (theme.isDark) {
        darkColorScheme(
            primary = colors.accent,
            onPrimary = colors.ground,
            background = colors.ground,
            onBackground = colors.ink,
            surface = colors.surface,
            onSurface = colors.ink,
            surfaceVariant = colors.surfaceRaised,
            onSurfaceVariant = colors.inkMuted,
            outline = colors.border,
            error = colors.danger,
        )
    } else {
        lightColorScheme(
            primary = colors.accent,
            onPrimary = colors.ground,
            background = colors.ground,
            onBackground = colors.ink,
            surface = colors.surface,
            onSurface = colors.ink,
            surfaceVariant = colors.surfaceRaised,
            onSurfaceVariant = colors.inkMuted,
            outline = colors.border,
            error = colors.danger,
        )
    }

    MaterialTheme(colorScheme = materialScheme) {
        CompositionLocalProvider(
            LocalNoctuColors provides colors,
            LocalNoctuTypography provides DefaultNoctuTypography,
            LocalContentColor provides colors.ink,
            content = content,
        )
    }
}
