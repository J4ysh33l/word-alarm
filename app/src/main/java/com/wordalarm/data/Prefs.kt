package com.wordalarm.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

data class AlarmSettings(val enabled: Boolean, val hour: Int, val minute: Int)

/** Small key/value settings. */
class Prefs(context: Context) {
    private val store = context.applicationContext.dataStore

    val alarm: Flow<AlarmSettings> = store.data.map {
        AlarmSettings(
            enabled = it[ALARM_ENABLED] ?: false,
            hour = it[ALARM_HOUR] ?: 7,
            minute = it[ALARM_MINUTE] ?: 0,
        )
    }

    val streakBroken: Flow<Boolean> = store.data.map { it[STREAK_BROKEN] ?: false }
    val lastEmergencyDismiss: Flow<Long> = store.data.map { it[LAST_EMERGENCY_DISMISS] ?: 0L }

    suspend fun alarmNow(): AlarmSettings = alarm.first()

    /** True when a Gemini API key is saved (doesn't decrypt it). */
    val hasGeminiKey: Flow<Boolean> = store.data.map { it[GEMINI_KEY_SEALED] != null }

    /** The decrypted Gemini API key, or null if none is saved. */
    suspend fun geminiKey(): String? = store.data.first()[GEMINI_KEY_SEALED]?.let(SecretBox::decrypt)

    /** Saves the key encrypted with Android Keystore; blank clears it. */
    suspend fun setGeminiKey(key: String) {
        val trimmed = key.trim()
        val sealed = if (trimmed.isEmpty()) null else SecretBox.encrypt(trimmed)
        store.edit { if (sealed == null) it.remove(GEMINI_KEY_SEALED) else it[GEMINI_KEY_SEALED] = sealed }
    }

    suspend fun setAlarm(enabled: Boolean, hour: Int, minute: Int) {
        store.edit {
            it[ALARM_ENABLED] = enabled
            it[ALARM_HOUR] = hour
            it[ALARM_MINUTE] = minute
        }
    }

    suspend fun recordEmergencyDismiss() {
        store.edit {
            it[STREAK_BROKEN] = true
            it[LAST_EMERGENCY_DISMISS] = System.currentTimeMillis()
        }
    }

    /** Debug only for this slice: lets the flag be reset from the home screen. */
    suspend fun clearStreakBroken() {
        store.edit { it[STREAK_BROKEN] = false }
    }

    private companion object {
        val ALARM_ENABLED = booleanPreferencesKey("alarm_enabled")
        val ALARM_HOUR = intPreferencesKey("alarm_hour")
        val ALARM_MINUTE = intPreferencesKey("alarm_minute")
        val STREAK_BROKEN = booleanPreferencesKey("streak_broken")
        val LAST_EMERGENCY_DISMISS = longPreferencesKey("last_emergency_dismiss")
        val GEMINI_KEY_SEALED = stringPreferencesKey("gemini_key_sealed")
    }
}
