package com.wordalarm.evening

import android.content.ContentValues
import android.content.Context
import com.wordalarm.data.Prefs
import com.wordalarm.data.Profile
import com.wordalarm.data.ProgressDb
import com.wordalarm.data.SessionDay
import com.wordalarm.data.SessionRepository
import com.wordalarm.gemini.CoachReport
import com.wordalarm.gemini.GeminiClient
import com.wordalarm.gemini.GeminiModels
import com.wordalarm.gemini.GeminiOutcome
import com.wordalarm.gemini.WeeklyReport
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime

/** Weekly coach reports: the last 7 days' speaker profile sent to Gemini for an overview and plan. */
object CoachReports {
    private val lock = Mutex()
    /** The background job writes a report on its own only with at least this many scored days. */
    private const val AUTO_MIN_SESSIONS = 3

    data class Stored(val untilDay: LocalDate, val created: Long, val model: String, val report: CoachReport)

    sealed interface Result {
        data object NotNeeded : Result
        data object NoKey : Result
        data object NoSessions : Result
        data class Made(val stored: Stored) : Result
        data class Failed(val errors: List<String>, val retryLater: Boolean) : Result
    }

    fun latest(context: Context): Stored? =
        ProgressDb.get(context).readableDatabase
            .rawQuery("SELECT until_day, created, model, json FROM reports ORDER BY until_day DESC LIMIT 1", null)
            .use { c ->
                if (!c.moveToFirst()) return null
                val r = runCatching { WeeklyReport.fromJson(JSONObject(c.getString(3))) }.getOrNull() ?: return null
                Stored(LocalDate.parse(c.getString(0)), c.getLong(1), c.getString(2), r)
            }

    /**
     * Makes a report for the 7 days up to today. [force] (the button): any scored day is enough and
     * an existing report is replaced. Otherwise (the job): only when 7 days have passed since the
     * last report and there are [AUTO_MIN_SESSIONS] scored days. Blocking: run off the main thread.
     */
    suspend fun run(context: Context, force: Boolean): Result = lock.withLock {
        val today = SessionDay.of(LocalDateTime.now())
        val last = latest(context)
        if (!force && last != null && last.untilDay.plusDays(7).isAfter(today)) return Result.NotNeeded
        val sessions = SessionRepository(context).all().filter { it.scored }
        val week = sessions.filter { it.day.isAfter(today.minusDays(7)) && !it.day.isAfter(today) }.sortedBy { it.day }
        val before = sessions.filter { it.day.isAfter(today.minusDays(14)) && !it.day.isAfter(today.minusDays(7)) }
        if (week.isEmpty()) return Result.NoSessions
        if (!force && week.size < AUTO_MIN_SESSIONS) return Result.NotNeeded
        val key = Prefs(context).geminiKey() ?: return Result.NoKey

        val clips = week.mapNotNull(Profile::of)
        val now = Profile.summary(clips) ?: return Result.NoSessions
        val previous = Profile.summary(before.mapNotNull(Profile::of))
        val request = WeeklyReport.request(clips, week.associate { it.day.toString() to it.feedback }, now, previous)
        when (val r = com.wordalarm.data.ApiLog.client(context, key, "coach report").generate(GeminiModels.SCORING, request, WeeklyReport::parse)) {
            is GeminiOutcome.Ok -> {
                val stored = Stored(today, System.currentTimeMillis(), r.model, r.value)
                ProgressDb.get(context).writableDatabase.insertWithOnConflict(
                    "reports", null,
                    ContentValues().apply {
                        put("until_day", today.toString())
                        put("created", stored.created)
                        put("model", r.model)
                        put("json", r.value.toJson().toString())
                    },
                    android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE,
                )
                Result.Made(stored)
            }
            is GeminiOutcome.Failed -> Result.Failed(r.errors, r.retryLater)
        }
    }
}
