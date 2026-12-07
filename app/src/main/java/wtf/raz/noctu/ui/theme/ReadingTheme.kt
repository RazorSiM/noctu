package wtf.raz.noctu.ui.theme

/** Global Layout theme presets for Noctu. */
enum class ReadingTheme(
    val label: String,
    val isDark: Boolean,
) {
    OLED_WARM("OLED Warm", isDark = true),
    OLED_WHITE("OLED Pure", isDark = true),
    CHARCOAL("Charcoal", isDark = true),
    SEPIA("Sepia", isDark = false),
    DAYLIGHT("Daylight", isDark = false),
}
