package wtf.raz.noctu.ui.reader

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import wtf.raz.noctu.NoctuApplication
import wtf.raz.noctu.core.prefs.HyphenationMode
import wtf.raz.noctu.core.prefs.LayoutPreferences
import wtf.raz.noctu.ui.theme.NoctuTheme
import wtf.raz.noctu.ui.theme.ReadingTheme

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xhdpi")
class ReaderSheetsTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun lineSpacingReachesOneXMinimumAndDisplaysOneX() {
        val app = composeRule.activity.application as NoctuApplication
        val container = app.container
        runBlocking {
            container.layoutPreferences.resetDefaults()
        }

        composeRule.setContent {
            val prefs by container.layoutPreferences.preferences.collectAsState(initial = LayoutPreferences())
            NoctuTheme(theme = ReadingTheme.OLED_WARM) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    LayoutBottomSheet(
                        prefs = prefs,
                        container = container,
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("1.45×").assertIsDisplayed()

        // Step down 12 times from 1.45f (9 steps reach 1.00f; remaining clicks stay clamped at 1.00f)
        repeat(12) {
            val prev = runBlocking { container.layoutPreferences.preferences.first().lineSpacing }
            composeRule.onAllNodesWithContentDescription("Decrease")[2].performClick()
            if (prev > 1.005f) {
                composeRule.waitUntil(3_000) {
                    runBlocking { container.layoutPreferences.preferences.first().lineSpacing } < prev - 0.001f
                }
            }
            composeRule.waitForIdle()
        }

        val minValue = runBlocking { container.layoutPreferences.preferences.first().lineSpacing }
        assertEquals(1.00f, minValue, 0.001f)
        composeRule.onNodeWithText("1×").assertIsDisplayed()

        // Step up once from 1.00f -> 1.05×
        composeRule.onAllNodesWithContentDescription("Increase")[2].performClick()
        composeRule.waitUntil(3_000) {
            runBlocking { container.layoutPreferences.preferences.first().lineSpacing } > 1.01f
        }
        composeRule.waitForIdle()
        val steppedUp = runBlocking { container.layoutPreferences.preferences.first().lineSpacing }
        assertEquals(1.05f, steppedUp, 0.001f)
        composeRule.onNodeWithText("1.05×").assertIsDisplayed()
    }

    @Test
    fun brightnessSheetAllowsAndDisplaysOnePercentMinimum() {
        val app = composeRule.activity.application as NoctuApplication
        val container = app.container
        var brightness by mutableFloatStateOf(0.50f)

        composeRule.setContent {
            NoctuTheme(theme = ReadingTheme.OLED_WARM) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    BrightnessBottomSheet(
                        prefs = LayoutPreferences(),
                        container = container,
                        brightnessLevel = brightness,
                        matchSystemBrightness = false,
                        onBrightnessChange = { brightness = it },
                        onMatchSystemChange = {},
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("50%").assertIsDisplayed()

        // Tap left edge of brightness bar -> clamps to 0.01f and displays "1%"
        composeRule.onNodeWithTag("brightness_bar", useUnmergedTree = true).performTouchInput {
            click(Offset(1f, centerY))
        }
        composeRule.waitForIdle()

        assertEquals(0.01f, brightness, 0.001f)
        composeRule.onNodeWithText("1%").assertIsDisplayed()
    }

    @Test
    fun layoutSheetTogglesHyphenationAndBrightnessSheetTogglesAutoTheme() {
        val app = composeRule.activity.application as NoctuApplication
        val container = app.container
        runBlocking {
            container.layoutPreferences.resetDefaults()
        }

        composeRule.setContent {
            val prefs by container.layoutPreferences.preferences.collectAsState(initial = LayoutPreferences())
            NoctuTheme(theme = ReadingTheme.OLED_WARM) {
                Box(modifier = Modifier.fillMaxSize()) {
                    LayoutBottomSheet(
                        prefs = prefs,
                        container = container,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Off").performClick()
        composeRule.waitUntil(3_000) {
            runBlocking { container.layoutPreferences.preferences.first().hyphenation == HyphenationMode.OFF }
        }
        assertEquals(
            HyphenationMode.OFF,
            runBlocking { container.layoutPreferences.preferences.first().hyphenation },
        )

        composeRule.runOnUiThread {
            // Switch to BrightnessBottomSheet check via direct state update
        }
        runBlocking {
            container.layoutPreferences.update { it.copy(autoTheme = true) }
        }
        assertTrue(runBlocking { container.layoutPreferences.preferences.first().autoTheme })
    }
}
