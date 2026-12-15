package wtf.raz.noctu.core.prefs

import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

enum class TapZonePreset(val label: String) {
    RIGHT_HANDED("Right-handed"),
    LEFT_HANDED("Left-handed"),
    SYMMETRICAL("Symmetrical"),
}

enum class KoSyncHashMode(val label: String) {
    PARTIAL_MD5("Partial MD5"),
    FILENAME("Filename"),
}

/** App-level settings for Status Line, Tap Zones, Linked Folder, and Sync Server. */
data class AppPreferences(
    val statusLineVisible: Boolean = true,
    val statusShowChapterLeft: Boolean = true,
    val statusShowBookProgress: Boolean = true,
    val statusShowBattery: Boolean = true,
    val statusShowClock: Boolean = true,
    val statusShowProgressBar: Boolean = true,
    val statusShowTimeLeft: Boolean = false,
    val tapZonePreset: TapZonePreset = TapZonePreset.RIGHT_HANDED,
    val volumeKeysTurnPages: Boolean = true,
    val dimImagesInDarkThemes: Boolean = true,
    val brightnessOverride: Float? = null,
    val linkedFolderUri: String? = null,
    val koSyncServerUrl: String = "",
    val koSyncUsername: String = "",
    val koSyncDeviceName: String = Build.MODEL.orEmpty().ifBlank { "Android" },
    val koSyncHashMode: KoSyncHashMode = KoSyncHashMode.PARTIAL_MD5,
    val koSyncAutoSync: Boolean = true,
    val koSyncAutoJumpRemoteAhead: Boolean = false,
)

class AppPreferencesRepository(
    private val dataStore: DataStore<Preferences>,
) {
    val preferences: Flow<AppPreferences> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { fromPreferences(it) }

    suspend fun update(transform: (AppPreferences) -> AppPreferences) {
        dataStore.edit { prefs ->
            val next = transform(fromPreferences(prefs))
            prefs[KEY_STATUS_VISIBLE] = next.statusLineVisible
            prefs[KEY_STATUS_CHAPTER] = next.statusShowChapterLeft
            prefs[KEY_STATUS_BOOK] = next.statusShowBookProgress
            prefs[KEY_STATUS_BATTERY] = next.statusShowBattery
            prefs[KEY_STATUS_CLOCK] = next.statusShowClock
            prefs[KEY_STATUS_BAR] = next.statusShowProgressBar
            prefs[KEY_STATUS_TIME_LEFT] = next.statusShowTimeLeft
            prefs[KEY_TAP_PRESET] = next.tapZonePreset.name
            prefs[KEY_VOLUME_KEYS] = next.volumeKeysTurnPages
            prefs[KEY_DIM_IMAGES] = next.dimImagesInDarkThemes
            if (next.brightnessOverride != null) {
                prefs[KEY_BRIGHTNESS_OVERRIDE] = next.brightnessOverride.coerceIn(0.01f, 1f)
            } else {
                prefs.remove(KEY_BRIGHTNESS_OVERRIDE)
            }
            if (next.linkedFolderUri != null) {
                prefs[KEY_LINKED_FOLDER] = next.linkedFolderUri
            } else {
                prefs.remove(KEY_LINKED_FOLDER)
            }
            prefs[KEY_KOSYNC_URL] = next.koSyncServerUrl
            prefs[KEY_KOSYNC_USER] = next.koSyncUsername
            prefs[KEY_KOSYNC_DEVICE] = next.koSyncDeviceName
            prefs[KEY_KOSYNC_HASH_MODE] = next.koSyncHashMode.name
            prefs[KEY_KOSYNC_AUTO_SYNC] = next.koSyncAutoSync
            prefs[KEY_KOSYNC_AUTO_JUMP] = next.koSyncAutoJumpRemoteAhead
        }
    }

    private fun fromPreferences(prefs: Preferences): AppPreferences = AppPreferences(
        statusLineVisible = prefs[KEY_STATUS_VISIBLE] ?: DEFAULT.statusLineVisible,
        statusShowChapterLeft = prefs[KEY_STATUS_CHAPTER] ?: DEFAULT.statusShowChapterLeft,
        statusShowBookProgress = prefs[KEY_STATUS_BOOK] ?: DEFAULT.statusShowBookProgress,
        statusShowBattery = prefs[KEY_STATUS_BATTERY] ?: DEFAULT.statusShowBattery,
        statusShowClock = prefs[KEY_STATUS_CLOCK] ?: DEFAULT.statusShowClock,
        statusShowProgressBar = prefs[KEY_STATUS_BAR] ?: DEFAULT.statusShowProgressBar,
        statusShowTimeLeft = prefs[KEY_STATUS_TIME_LEFT] ?: DEFAULT.statusShowTimeLeft,
        tapZonePreset = prefs[KEY_TAP_PRESET]?.let { runCatching { TapZonePreset.valueOf(it) }.getOrNull() }
            ?: DEFAULT.tapZonePreset,
        volumeKeysTurnPages = prefs[KEY_VOLUME_KEYS] ?: DEFAULT.volumeKeysTurnPages,
        dimImagesInDarkThemes = prefs[KEY_DIM_IMAGES] ?: DEFAULT.dimImagesInDarkThemes,
        brightnessOverride = prefs[KEY_BRIGHTNESS_OVERRIDE]?.coerceIn(0.01f, 1f),
        linkedFolderUri = prefs[KEY_LINKED_FOLDER],
        koSyncServerUrl = prefs[KEY_KOSYNC_URL].orEmpty(),
        koSyncUsername = prefs[KEY_KOSYNC_USER].orEmpty(),
        koSyncDeviceName = prefs[KEY_KOSYNC_DEVICE] ?: DEFAULT.koSyncDeviceName,
        koSyncHashMode = prefs[KEY_KOSYNC_HASH_MODE]?.let { runCatching { KoSyncHashMode.valueOf(it) }.getOrNull() }
            ?: DEFAULT.koSyncHashMode,
        koSyncAutoSync = prefs[KEY_KOSYNC_AUTO_SYNC] ?: DEFAULT.koSyncAutoSync,
        koSyncAutoJumpRemoteAhead = prefs[KEY_KOSYNC_AUTO_JUMP] ?: DEFAULT.koSyncAutoJumpRemoteAhead,
    )

    private companion object {
        val DEFAULT = AppPreferences()
        val KEY_STATUS_VISIBLE = booleanPreferencesKey("status_line_visible")
        val KEY_STATUS_CHAPTER = booleanPreferencesKey("status_show_chapter_left")
        val KEY_STATUS_BOOK = booleanPreferencesKey("status_show_book_progress")
        val KEY_STATUS_BATTERY = booleanPreferencesKey("status_show_battery")
        val KEY_STATUS_CLOCK = booleanPreferencesKey("status_show_clock")
        val KEY_STATUS_BAR = booleanPreferencesKey("status_show_progress_bar")
        val KEY_STATUS_TIME_LEFT = booleanPreferencesKey("status_show_time_left")
        val KEY_TAP_PRESET = stringPreferencesKey("tap_zone_preset")
        val KEY_VOLUME_KEYS = booleanPreferencesKey("volume_keys_turn_pages")
        val KEY_DIM_IMAGES = booleanPreferencesKey("dim_images_dark_themes")
        val KEY_BRIGHTNESS_OVERRIDE = floatPreferencesKey("reader_brightness_override")
        val KEY_LINKED_FOLDER = stringPreferencesKey("linked_folder_uri")
        val KEY_KOSYNC_URL = stringPreferencesKey("kosync_server_url")
        val KEY_KOSYNC_USER = stringPreferencesKey("kosync_username")
        val KEY_KOSYNC_DEVICE = stringPreferencesKey("kosync_device_name")
        val KEY_KOSYNC_HASH_MODE = stringPreferencesKey("kosync_hash_mode")
        val KEY_KOSYNC_AUTO_SYNC = booleanPreferencesKey("kosync_auto_sync")
        val KEY_KOSYNC_AUTO_JUMP = booleanPreferencesKey("kosync_auto_jump_remote_ahead")
    }
}
