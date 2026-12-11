package com.stash.app.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.stashPreferences by preferencesDataStore("stash_preferences")

data class AppPreferences(
    val defaultDuration: Long = 7 * DAY,
    val defaultReminder: Boolean = false,
    val theme: String = "system",
    val sort: String = "expiry",
    val showNotificationTitle: Boolean = false
)

class PreferencesStore(context: Context, private val store: DataStore<Preferences> = context.stashPreferences) {
    private val duration = longPreferencesKey("default_duration")
    private val reminder = booleanPreferencesKey("default_reminder")
    private val theme = stringPreferencesKey("theme")
    private val sort = stringPreferencesKey("sort")
    private val title = booleanPreferencesKey("notification_title")
    val flow = store.data.catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }.map {
        AppPreferences(it[duration] ?: 7 * DAY, it[reminder] ?: false, it[theme] ?: "system", it[sort] ?: "expiry", it[title] ?: false)
    }
    suspend fun update(value: AppPreferences) { store.edit {
        it[duration] = value.defaultDuration; it[reminder] = value.defaultReminder
        it[theme] = value.theme; it[sort] = value.sort; it[title] = value.showNotificationTitle
    } }
}
