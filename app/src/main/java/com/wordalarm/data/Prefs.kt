package com.wordalarm.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

data class AlarmSettings(val enabled: Boolean, val hour: Int, val minute: Int)

/** Small key/value settings. Room comes later with the word database. */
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
    val preferWhisper: Flow<Boolean> = store.data.map { it[PREFER_WHISPER] ?: false }

    suspend fun alarmNow(): AlarmSettings = alarm.first()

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

    suspend fun setPreferWhisper(value: Boolean) {
        store.edit { it[PREFER_WHISPER] = value }
    }

    private companion object {
        val ALARM_ENABLED = booleanPreferencesKey("alarm_enabled")
        val ALARM_HOUR = intPreferencesKey("alarm_hour")
        val ALARM_MINUTE = intPreferencesKey("alarm_minute")
        val STREAK_BROKEN = booleanPreferencesKey("streak_broken")
        val LAST_EMERGENCY_DISMISS = longPreferencesKey("last_emergency_dismiss")
        val PREFER_WHISPER = booleanPreferencesKey("prefer_whisper")
    }
}
