package wtf.raz.noctu.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import wtf.raz.noctu.ui.components.CoverTone
import wtf.raz.noctu.ui.components.buildBookMonogram

class NoctuThemeTokensTest {
    @Test
    fun oledThemesUsePureBlackGroundAndGiltAccent() {
        val warm = colorsForTheme(ReadingTheme.OLED_WARM)
        val pureWhite = colorsForTheme(ReadingTheme.OLED_WHITE)

        assertEquals(Color(0xFF000000), warm.ground)
        assertEquals(Color(0xFF000000), pureWhite.ground)
        assertEquals(Color(0xFFDCD8D0), warm.ink)
        assertEquals(Color(0xFFFFFFFF), pureWhite.ink)
        assertEquals(Color(0xFFC8A86B), warm.accent)
        assertTrue(ReadingTheme.OLED_WARM.isDark)
        assertFalse(ReadingTheme.DAYLIGHT.isDark)
    }

    @Test
    fun coverToneFromSeedIsDeterministic() {
        assertEquals(
            CoverTone.fromSeed("The Left Hand of Darkness"),
            CoverTone.fromSeed("The Left Hand of Darkness"),
        )
        // hashCode() == Int.MIN_VALUE must not throw IndexOutOfBoundsException
        CoverTone.fromSeed("polygenelubricants")
    }

    @Test
    fun bookMonogramExtractsInitialsCleanly() {
        assertEquals("LH", buildBookMonogram("The Left Hand of Darkness"))
        assertEquals("FM", buildBookMonogram("Frankenstein; or, The Modern Prometheus"))
        assertEquals("PI", buildBookMonogram("Piranesi"))
        assertEquals("TH", buildBookMonogram("The"))
    }
}
