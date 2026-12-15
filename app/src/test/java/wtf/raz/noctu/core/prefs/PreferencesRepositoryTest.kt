package wtf.raz.noctu.core.prefs

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import wtf.raz.noctu.ui.theme.ReadingTheme

class PreferencesRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var testScope: CoroutineScope

    @Before
    fun setUp() {
        testScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun layoutPreferencesPersistUpdatesAndResetDefaults() = runBlocking {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = testScope,
            produceFile = { tempFolder.newFile("layout.preferences_pb") },
        )
        val repo = LayoutPreferencesRepository(dataStore)

        val defaults = repo.preferences.first()
        assertEquals(ReadingTheme.OLED_WARM, defaults.theme)
        assertEquals(ReadingTheme.OLED_WARM, defaults.lastDarkTheme)
        assertEquals(ReadingTheme.SEPIA, defaults.lastLightTheme)
        assertEquals(18f, defaults.fontSizeSp)
        assertEquals(1.45f, defaults.lineSpacing)
        assertEquals(20, defaults.horizontalMarginDp)

        repo.update {
            it.copy(
                theme = ReadingTheme.DAYLIGHT,
                fontSizeSp = 21f,
                alignment = TextAlignment.LEFT,
                publisherIndents = false,
            )
        }
        val updated = repo.preferences.first()
        assertEquals(ReadingTheme.DAYLIGHT, updated.theme)
        assertEquals(ReadingTheme.OLED_WARM, updated.lastDarkTheme)
        assertEquals(ReadingTheme.DAYLIGHT, updated.lastLightTheme)
        assertEquals(21f, updated.fontSizeSp)
        assertEquals(TextAlignment.LEFT, updated.alignment)
        assertFalse(updated.publisherIndents)

        repo.update { it.copy(theme = ReadingTheme.CHARCOAL) }
        val switchedDark = repo.preferences.first()
        assertEquals(ReadingTheme.CHARCOAL, switchedDark.lastDarkTheme)
        assertEquals(ReadingTheme.DAYLIGHT, switchedDark.lastLightTheme)

        repo.resetDefaults()
        assertEquals(defaults, repo.preferences.first())

        repo.update { it.copy(autoTheme = true, hyphenation = HyphenationMode.OFF) }
        val autoPrefs = repo.preferences.first()
        assertTrue(autoPrefs.autoTheme)
        assertEquals(HyphenationMode.OFF, autoPrefs.hyphenation)
        assertEquals(ReadingTheme.OLED_WARM, autoPrefs.resolvedTheme(isSystemDark = true))
        assertEquals(ReadingTheme.SEPIA, autoPrefs.resolvedTheme(isSystemDark = false))
    }

    @Test
    fun appPreferencesPersistStatusAndKoSyncSettings() = runBlocking {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = testScope,
            produceFile = { tempFolder.newFile("app.preferences_pb") },
        )
        val repo = AppPreferencesRepository(dataStore)

        val initial = repo.preferences.first()
        assertTrue(initial.statusLineVisible)
        assertEquals(TapZonePreset.RIGHT_HANDED, initial.tapZonePreset)
        assertEquals(KoSyncHashMode.PARTIAL_MD5, initial.koSyncHashMode)

        repo.update {
            it.copy(
                tapZonePreset = TapZonePreset.LEFT_HANDED,
                koSyncServerUrl = "https://sync.home.arpa",
                koSyncAutoJumpRemoteAhead = true,
                brightnessOverride = 0.18f,
                statusShowTimeLeft = true,
            )
        }
        val updated = repo.preferences.first()
        assertEquals(TapZonePreset.LEFT_HANDED, updated.tapZonePreset)
        assertEquals("https://sync.home.arpa", updated.koSyncServerUrl)
        assertTrue(updated.koSyncAutoJumpRemoteAhead)
        assertEquals(0.18f, updated.brightnessOverride!!, 0.001f)
        assertTrue(updated.statusShowTimeLeft)

        repo.update { it.copy(brightnessOverride = null) }
        assertNull(repo.preferences.first().brightnessOverride)
    }
}
