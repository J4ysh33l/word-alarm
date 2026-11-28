package com.wordalarm.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.LocalDate

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** Small key/value settings. */
class Prefs(context: Context) {
    private val store = context.applicationContext.dataStore

    val schedule: Flow<Schedule> = store.data.map { p ->
        p[SCHEDULE]?.let(Schedule::fromJson)
            // Before per-weekday schedules there was one alarm time for every day.
            ?: Schedule.everyDay(DayTime(p[OLD_ALARM_ENABLED] ?: false, p[OLD_ALARM_HOUR] ?: 7, p[OLD_ALARM_MINUTE] ?: 0))
    }

    suspend fun scheduleNow(): Schedule = schedule.first()

    suspend fun setSchedule(s: Schedule) {
        store.edit { it[SCHEDULE] = s.pruned(LocalDate.now()).toJson() }
    }

    /** "system", "light" or "dark". */
    val theme: Flow<String> = store.data.map { it[THEME] ?: "system" }

    suspend fun setTheme(mode: String) {
        store.edit { it[THEME] = mode }
    }

    /** The preset voice that reads the "Perfect voice" version. */
    val perfectVoice: Flow<String> = store.data.map { it[PERFECT_VOICE] ?: com.wordalarm.evening.PerfectVoice.DEFAULT_VOICE }

    suspend fun setPerfectVoice(voice: String) {
        store.edit { it[PERFECT_VOICE] = voice }
    }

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

    /** Failed spoken attempts for the alarm ringing on [day], kept across process death. */
    suspend fun alarmAttempts(day: LocalDate): Int =
        store.data.first().let { if (it[ATTEMPTS_DAY] == day.toString()) it[ATTEMPTS] ?: 0 else 0 }

    suspend fun setAlarmAttempts(day: LocalDate, count: Int) {
        store.edit { it[ATTEMPTS_DAY] = day.toString(); it[ATTEMPTS] = count }
    }

    /** The user's alarm volume from before ringing, so it can be restored even after a crash. */
    suspend fun savedAlarmVolume(): Int? = store.data.first()[SAVED_VOLUME]

    suspend fun setSavedAlarmVolume(volume: Int?) {
        store.edit { if (volume == null) it.remove(SAVED_VOLUME) else it[SAVED_VOLUME] = volume }
    }

    private companion object {
        val SCHEDULE = stringPreferencesKey("schedule")
        val OLD_ALARM_ENABLED = booleanPreferencesKey("alarm_enabled")
        val OLD_ALARM_HOUR = intPreferencesKey("alarm_hour")
        val OLD_ALARM_MINUTE = intPreferencesKey("alarm_minute")
        val GEMINI_KEY_SEALED = stringPreferencesKey("gemini_key_sealed")
        val ATTEMPTS_DAY = stringPreferencesKey("alarm_attempts_day")
        val ATTEMPTS = intPreferencesKey("alarm_attempts")
        val SAVED_VOLUME = intPreferencesKey("saved_alarm_volume")
        val THEME = stringPreferencesKey("theme")
        val PERFECT_VOICE = stringPreferencesKey("perfect_voice")
    }
}
