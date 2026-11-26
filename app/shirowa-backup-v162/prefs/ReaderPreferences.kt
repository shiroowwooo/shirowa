package app.shirowa.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map

private val Context.shirowaStore by preferencesDataStore("reader_preferences")

class ReaderPreferences(private val context: Context) {
    private val verticalKey = booleanPreferencesKey("vertical_reading")
    private val fitWidthKey = booleanPreferencesKey("fit_width")
    private val keepAwakeKey = booleanPreferencesKey("keep_screen_awake")
    private val pageSpacingKey = intPreferencesKey("page_spacing_dp")

    val settings = context.shirowaStore.data.map { prefs ->
        ReaderSettings(
            verticalReading = prefs[verticalKey] ?: true,
            fitWidth = prefs[fitWidthKey] ?: true,
            keepScreenAwake = prefs[keepAwakeKey] ?: true,
            pageSpacingDp = (prefs[pageSpacingKey] ?: 0).coerceIn(MIN_PAGE_SPACING_DP, MAX_PAGE_SPACING_DP)
        )
    }

    suspend fun setVertical(value: Boolean) { context.shirowaStore.edit { it[verticalKey] = value } }
    suspend fun setFitWidth(value: Boolean) { context.shirowaStore.edit { it[fitWidthKey] = value } }
    suspend fun setKeepAwake(value: Boolean) { context.shirowaStore.edit { it[keepAwakeKey] = value } }
    suspend fun setPageSpacing(value: Int) {
        context.shirowaStore.edit {
            it[pageSpacingKey] = value.coerceIn(MIN_PAGE_SPACING_DP, MAX_PAGE_SPACING_DP)
        }
    }


    suspend fun applySettings(value: ReaderSettings) {
        context.shirowaStore.edit { prefs ->
            prefs[verticalKey] = value.verticalReading
            prefs[fitWidthKey] = value.fitWidth
            prefs[keepAwakeKey] = value.keepScreenAwake
            prefs[pageSpacingKey] = value.pageSpacingDp.coerceIn(MIN_PAGE_SPACING_DP, MAX_PAGE_SPACING_DP)
        }
    }


    suspend fun resetDefaults() = applySettings(ReaderSettings())

    private companion object {
        const val MIN_PAGE_SPACING_DP = 0
        const val MAX_PAGE_SPACING_DP = 24
    }
}

data class ReaderSettings(
    val verticalReading: Boolean = true,
    val fitWidth: Boolean = true,
    val keepScreenAwake: Boolean = true,
    val pageSpacingDp: Int = 0
)
