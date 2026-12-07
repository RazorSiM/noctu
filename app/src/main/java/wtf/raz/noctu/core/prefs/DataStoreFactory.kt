package wtf.raz.noctu.core.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore

val Context.layoutPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "layout_preferences",
)

val Context.appPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "app_preferences",
)
