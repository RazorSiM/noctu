package wtf.raz.noctu.core.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import wtf.raz.noctu.ui.theme.ReadingTheme
import java.io.IOException

enum class BundledFont(
    val displayName: String,
    val category: String,
) {
    LITERATA("Literata", "Serif"),
    SOURCE_SERIF("Source Serif 4", "Serif"),
    DM_SANS("DM Sans", "Sans"),
    CUSTOM("Custom", "Custom"),
}

enum class TextAlignment { JUSTIFIED, LEFT }

enum class HyphenationMode(val label: String) {
    FULL("Full"),
    NORMAL("Normal"),
    OFF("Off"),
}

/** Global typographic and geometric Layout preferences applied across all Books. */
data class LayoutPreferences(
    val theme: ReadingTheme = ReadingTheme.OLED_WARM,
    val lastDarkTheme: ReadingTheme = ReadingTheme.OLED_WARM,
    val lastLightTheme: ReadingTheme = ReadingTheme.SEPIA,
    val autoTheme: Boolean = false,
    val font: BundledFont = BundledFont.LITERATA,
    val customFontPath: String? = null,
    val fontSizeSp: Float = 18f,
    val fontWeight: Int = 450,
    val lineSpacing: Float = 1.45f,
    val horizontalMarginDp: Int = 20,
    val verticalMarginDp: Int = 16,
    val alignment: TextAlignment = TextAlignment.JUSTIFIED,
    val hyphenation: HyphenationMode = HyphenationMode.FULL,
    val publisherIndents: Boolean = true,
)

fun LayoutPreferences.resolvedTheme(isSystemDark: Boolean): ReadingTheme =
    if (autoTheme) (if (isSystemDark) lastDarkTheme else lastLightTheme) else theme

class LayoutPreferencesRepository(
    private val dataStore: DataStore<Preferences>,
) {
    val preferences: Flow<LayoutPreferences> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { fromPreferences(it) }

    suspend fun update(transform: (LayoutPreferences) -> LayoutPreferences) {
        dataStore.edit { prefs ->
            val rawNext = transform(fromPreferences(prefs))
            val next = rawNext.copy(
                lastDarkTheme = if (rawNext.theme.isDark) rawNext.theme else rawNext.lastDarkTheme,
                lastLightTheme = if (!rawNext.theme.isDark) rawNext.theme else rawNext.lastLightTheme,
            )
            prefs[KEY_THEME] = next.theme.name
            prefs[KEY_LAST_DARK_THEME] = next.lastDarkTheme.name
            prefs[KEY_LAST_LIGHT_THEME] = next.lastLightTheme.name
            prefs[KEY_AUTO_THEME] = next.autoTheme
            prefs[KEY_FONT] = next.font.name
            if (next.customFontPath != null) {
                prefs[KEY_CUSTOM_FONT_PATH] = next.customFontPath
            } else {
                prefs.remove(KEY_CUSTOM_FONT_PATH)
            }
            prefs[KEY_FONT_SIZE] = next.fontSizeSp
            prefs[KEY_FONT_WEIGHT] = next.fontWeight
            prefs[KEY_LINE_SPACING] = next.lineSpacing
            prefs[KEY_H_MARGIN] = next.horizontalMarginDp
            prefs[KEY_V_MARGIN] = next.verticalMarginDp
            prefs[KEY_ALIGNMENT] = next.alignment.name
            prefs[KEY_HYPHENATION] = next.hyphenation.name
            prefs[KEY_PUBLISHER_INDENTS] = next.publisherIndents
        }
    }

    suspend fun resetDefaults() {
        dataStore.edit { it.clear() }
    }

    private fun fromPreferences(prefs: Preferences): LayoutPreferences {
        val theme = prefs[KEY_THEME]?.let { runCatching { ReadingTheme.valueOf(it) }.getOrNull() }
            ?: DEFAULT.theme
        val lastDark = prefs[KEY_LAST_DARK_THEME]?.let { runCatching { ReadingTheme.valueOf(it) }.getOrNull() }
            ?.takeIf { it.isDark }
            ?: if (theme.isDark) theme else DEFAULT.lastDarkTheme
        val lastLight = prefs[KEY_LAST_LIGHT_THEME]?.let { runCatching { ReadingTheme.valueOf(it) }.getOrNull() }
            ?.takeIf { !it.isDark }
            ?: if (!theme.isDark) theme else DEFAULT.lastLightTheme
        return LayoutPreferences(
            theme = theme,
            lastDarkTheme = lastDark,
            lastLightTheme = lastLight,
            autoTheme = prefs[KEY_AUTO_THEME] ?: DEFAULT.autoTheme,
            font = prefs[KEY_FONT]?.let { runCatching { BundledFont.valueOf(it) }.getOrNull() }
                ?: DEFAULT.font,
            customFontPath = prefs[KEY_CUSTOM_FONT_PATH],
            fontSizeSp = prefs[KEY_FONT_SIZE] ?: DEFAULT.fontSizeSp,
            fontWeight = prefs[KEY_FONT_WEIGHT] ?: DEFAULT.fontWeight,
            lineSpacing = prefs[KEY_LINE_SPACING] ?: DEFAULT.lineSpacing,
            horizontalMarginDp = prefs[KEY_H_MARGIN] ?: DEFAULT.horizontalMarginDp,
            verticalMarginDp = prefs[KEY_V_MARGIN] ?: DEFAULT.verticalMarginDp,
            alignment = prefs[KEY_ALIGNMENT]?.let { runCatching { TextAlignment.valueOf(it) }.getOrNull() }
                ?: DEFAULT.alignment,
            hyphenation = prefs[KEY_HYPHENATION]?.let { runCatching { HyphenationMode.valueOf(it) }.getOrNull() }
                ?: DEFAULT.hyphenation,
            publisherIndents = prefs[KEY_PUBLISHER_INDENTS] ?: DEFAULT.publisherIndents,
        )
    }

    private companion object {
        val DEFAULT = LayoutPreferences()
        val KEY_THEME = stringPreferencesKey("layout_theme")
        val KEY_LAST_DARK_THEME = stringPreferencesKey("layout_last_dark_theme")
        val KEY_LAST_LIGHT_THEME = stringPreferencesKey("layout_last_light_theme")
        val KEY_AUTO_THEME = booleanPreferencesKey("layout_auto_theme")
        val KEY_FONT = stringPreferencesKey("layout_font")
        val KEY_CUSTOM_FONT_PATH = stringPreferencesKey("layout_custom_font_path")
        val KEY_FONT_SIZE = floatPreferencesKey("layout_font_size_sp")
        val KEY_FONT_WEIGHT = intPreferencesKey("layout_font_weight")
        val KEY_LINE_SPACING = floatPreferencesKey("layout_line_spacing")
        val KEY_H_MARGIN = intPreferencesKey("layout_h_margin_dp")
        val KEY_V_MARGIN = intPreferencesKey("layout_v_margin_dp")
        val KEY_ALIGNMENT = stringPreferencesKey("layout_alignment")
        val KEY_HYPHENATION = stringPreferencesKey("layout_hyphenation")
        val KEY_PUBLISHER_INDENTS = booleanPreferencesKey("layout_publisher_indents")
    }
}
