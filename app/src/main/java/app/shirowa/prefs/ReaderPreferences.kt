package app.shirowa.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map

private val Context.shirowaStore by preferencesDataStore("reader_preferences")

class ReaderPreferences(private val context: Context) {
    private val verticalKey = booleanPreferencesKey("vertical_reading")
    private val fitWidthKey = booleanPreferencesKey("fit_width")
    private val keepAwakeKey = booleanPreferencesKey("keep_screen_awake")

    private val customSourcesKey = stringSetPreferencesKey("custom_sources")
    private val selectedSourceKey = stringPreferencesKey("selected_source")

    val settings = context.shirowaStore.data.map { prefs ->
        ReaderSettings(
            verticalReading = prefs[verticalKey] ?: true,
            fitWidth = prefs[fitWidthKey] ?: true,
            keepScreenAwake = prefs[keepAwakeKey] ?: true
        )
    }

    val customSources = context.shirowaStore.data.map { prefs ->
        prefs[customSourcesKey].orEmpty().sorted()
    }

    val selectedSource = context.shirowaStore.data.map { prefs ->
        prefs[selectedSourceKey] ?: ""
    }

    suspend fun addCustomSource(url: String) {
        context.shirowaStore.edit {
            val current = it[customSourcesKey].orEmpty().toMutableSet()
            current.add(url)
            it[customSourcesKey] = current
        }
    }

    suspend fun removeCustomSource(url: String) {
        context.shirowaStore.edit {
            val current = it[customSourcesKey].orEmpty().toMutableSet()
            current.remove(url)
            it[customSourcesKey] = current
        }
    }

    suspend fun setSelectedSource(url: String) {
        context.shirowaStore.edit {
            it[selectedSourceKey] = url
        }
    }

    suspend fun setVertical(value: Boolean) {
        context.shirowaStore.edit { it[verticalKey] = value }
    }

    suspend fun setFitWidth(value: Boolean) {
        context.shirowaStore.edit { it[fitWidthKey] = value }
    }

    suspend fun setKeepAwake(value: Boolean) {
        context.shirowaStore.edit { it[keepAwakeKey] = value }
    }
}

data class ReaderSettings(
    val verticalReading: Boolean = true,
    val fitWidth: Boolean = true,
    val keepScreenAwake: Boolean = true
)
