package com.wordalarm.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.wordalarm.gemini.ScoringResult
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Today's evening task: the main word plus up to 2 review words. */
data class EveningPlan(val day: LocalDate, val word: Word, val reviews: List<Word>)

data class Session(
    val day: LocalDate,
    val word: String,
    val tier: Int,
    val reviews: List<String>,
    val clip: String,
    val alarmClip: String?,
    val recordedAt: Long,
    val pitch: FloatArray,
    val monotone: List<Pair<Int, Int>>,
    val scored: Boolean,
    val error: String?,
    val model: String?,
    val transcript: String?,
    val usage: Int?,
    val keywords: Int?,
    val fluency: Int?,
    val confidence: Int?,
    val base: Int?,
    val streak: Int?,
    val total: Int?,
    val feedback: Map<String, String>,
    val alarmFeedback: String?,
)

/** The morning alarm sentence and Gemini's review of it (null fields until scored). */
data class AlarmReview(
    val day: LocalDate,
    val word: String,
    val tier: Int,
    val clip: String,
    val scored: Boolean,
    val error: String?,
    val transcript: String?,
    val score: Int?,
    val total: Int?,
    val feedback: String?,
)

/** Evening sessions, scores, review schedule and streak data in progress.db. Call off the main thread. */
class SessionRepository(context: Context) {
    private val app = context.applicationContext
    private val db: SQLiteDatabase get() = ProgressDb.get(app).writableDatabase
    private val words = WordRepository(app)

    fun plan(day: LocalDate): EveningPlan {
        val word = words.wordForDay(day)
        val due = db.rawQuery("SELECT word, due FROM reviews", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0) to LocalDate.parse(c.getString(1))) } }
        return EveningPlan(day, word, Review.pick(due, day, word.word, Review.defaultCount(word.tier)).mapNotNull { words.load(it) })
    }

    /** Another past word to add to [plan] for revision, or null if every past word is already in it. */
    fun extraReview(plan: EveningPlan): Word? {
        val all = db.rawQuery("SELECT word, due FROM reviews", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0) to LocalDate.parse(c.getString(1))) } }
        return Review.extra(all, (listOf(plan.word) + plan.reviews).map { it.word }.toSet())?.let { words.load(it) }
    }

    fun get(day: LocalDate): Session? =
        db.rawQuery("SELECT * FROM sessions WHERE day = ?", arrayOf(day.toString())).use { if (it.moveToFirst()) it.session() else null }

    /** Newest first. */
    fun all(): List<Session> =
        db.rawQuery("SELECT * FROM sessions ORDER BY day DESC", null).use { c -> buildList { while (c.moveToNext()) add(c.session()) } }

    fun unscored(): List<Session> =
        db.rawQuery("SELECT * FROM sessions WHERE scored = 0 ORDER BY day", null).use { c -> buildList { while (c.moveToNext()) add(c.session()) } }

    /** Saves a finished recording (unscored) and puts today's word into the review schedule. */
    fun saveRecording(plan: EveningPlan, clip: String, alarmClip: String?, pitch: FloatArray, monotone: List<Pair<Int, Int>>) {
        db.beginTransaction()
        try {
            db.insertWithOnConflict(
                "sessions", null,
                ContentValues().apply {
                    put("day", plan.day.toString())
                    put("word", plan.word.word)
                    put("tier", plan.word.tier)
                    put("reviews", JSONArray(plan.reviews.map { it.word }).toString())
                    put("clip", clip)
                    put("alarm_clip", alarmClip)
                    put("recorded_at", System.currentTimeMillis())
                    put("pitch", JSONArray().apply { pitch.forEach { put(it.toDouble()) } }.toString())
                    put("monotone", JSONArray(monotone.map { JSONArray(listOf(it.first, it.second)) }).toString())
                },
                SQLiteDatabase.CONFLICT_REPLACE,
            )
            db.insertWithOnConflict(
                "reviews", null,
                ContentValues().apply {
                    put("word", plan.word.word)
                    put("interval", Review.FIRST_INTERVAL)
                    put("due", plan.day.plusDays(Review.FIRST_INTERVAL.toLong()).toString())
                },
                SQLiteDatabase.CONFLICT_IGNORE,
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Replaces a session's pitch data, e.g. after the pitch tracker improved. */
    fun updatePitch(day: LocalDate, pitch: FloatArray, monotone: List<Pair<Int, Int>>) {
        db.update(
            "sessions",
            ContentValues().apply {
                put("pitch", JSONArray().apply { pitch.forEach { put(it.toDouble()) } }.toString())
                put("monotone", JSONArray(monotone.map { JSONArray(listOf(it.first, it.second)) }).toString())
            },
            "day = ?", arrayOf(day.toString()),
        )
    }

    fun updateClip(day: LocalDate, clip: String) {
        db.update("sessions", ContentValues().apply { put("clip", clip) }, "day = ?", arrayOf(day.toString()))
    }

    fun setError(day: LocalDate, error: String?) {
        db.update("sessions", ContentValues().apply { put("error", error) }, "day = ?", arrayOf(day.toString()))
    }

    /** Stores Gemini's result plus the locally computed parts, and moves review words on. */
    fun applyScore(
        day: LocalDate, model: String, r: ScoringResult, keywords: Int, base: Int, streak: Int, total: Int,
        reviewUse: Map<String, Boolean>, moveReviews: Boolean = true,
    ) {
        db.beginTransaction()
        try {
            db.update(
                "sessions",
                ContentValues().apply {
                    put("scored", 1); putNull("error"); put("model", model)
                    put("transcript", r.transcript)
                    put("usage", r.usage); put("keywords", keywords); put("fluency", r.fluency); put("confidence", r.confidence)
                    put("base", base); put("streak", streak); put("total", total)
                    put("feedback", JSONObject(r.feedback).toString())
                },
                "day = ?", arrayOf(day.toString()),
            )
            // A rescore must not move review words on a second time.
            for ((word, used) in if (moveReviews) reviewUse else emptyMap()) {
                val interval = db.rawQuery("SELECT interval FROM reviews WHERE word = ?", arrayOf(word))
                    .use { if (it.moveToFirst()) it.getInt(0) else 1 }
                val next = Review.next(interval, used)
                db.insertWithOnConflict(
                    "reviews", null,
                    ContentValues().apply { put("word", word); put("interval", next); put("due", day.plusDays(next.toLong()).toString()) },
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Saves the alarm sentence for [day], unscored. A later alarm the same day replaces it. */
    fun saveAlarmClip(day: LocalDate, word: String, tier: Int, clip: String) {
        db.insertWithOnConflict(
            "alarm_reviews", null,
            ContentValues().apply {
                put("day", day.toString()); put("word", word); put("tier", tier); put("clip", clip)
                put("recorded_at", System.currentTimeMillis())
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    fun alarmReview(day: LocalDate): AlarmReview? =
        db.rawQuery("SELECT * FROM alarm_reviews WHERE day = ?", arrayOf(day.toString())).use { if (it.moveToFirst()) it.alarmReview() else null }

    fun unscoredAlarms(): List<AlarmReview> =
        db.rawQuery("SELECT * FROM alarm_reviews WHERE scored = 0 ORDER BY day", null).use { c -> buildList { while (c.moveToNext()) add(c.alarmReview()) } }

    fun applyAlarmScore(day: LocalDate, model: String, transcript: String, score: Int, total: Int, feedback: String) {
        db.update(
            "alarm_reviews",
            ContentValues().apply {
                put("scored", 1); putNull("error"); put("model", model)
                put("transcript", transcript); put("score", score); put("total", total); put("feedback", feedback)
            },
            "day = ?", arrayOf(day.toString()),
        )
    }

    fun setAlarmError(day: LocalDate, error: String) {
        db.update("alarm_reviews", ContentValues().apply { put("error", error) }, "day = ?", arrayOf(day.toString()))
    }

    /** Emergency dismiss: breaks the streak and costs [Points.EMERGENCY_PENALTY]. */
    fun recordBreak(now: LocalDateTime = LocalDateTime.now()) {
        db.insert("breaks", null, ContentValues().apply {
            put("at", now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
            put("day", SessionDay.of(now).toString())
        })
    }

    /** Deletes a scored session's audio; the score and feedback stay. */
    fun deleteRecording(day: LocalDate) {
        get(day)?.takeIf { it.scored }?.let { java.io.File(it.clip).delete() }
    }

    /**
     * Deletes every session, score, review schedule entry, emergency dismiss and recording.
     * Words already given stay used, so they won't repeat.
     */
    fun clearHistory() {
        db.beginTransaction()
        try {
            db.delete("sessions", null, null)
            db.delete("reviews", null, null)
            db.delete("breaks", null, null)
            db.delete("reports", null, null)
            db.delete("alarm_reviews", null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        java.io.File(app.filesDir, "recordings").deleteRecursively()
        java.io.File(app.filesDir, "practice").deleteRecursively()
    }

    fun completedDays(): Set<LocalDate> = db.strings("SELECT day FROM sessions").map(LocalDate::parse).toSet()
    fun breakDays(): Set<LocalDate> = db.strings("SELECT day FROM breaks").map(LocalDate::parse).toSet()
    fun breakCount(): Int = db.rawQuery("SELECT COUNT(*) FROM breaks", null).use { it.moveToFirst(); it.getInt(0) }
    fun lastBreak(): LocalDateTime? = db.rawQuery("SELECT MAX(at) FROM breaks", null).use {
        if (it.moveToFirst() && !it.isNull(0)) LocalDateTime.ofInstant(Instant.ofEpochMilli(it.getLong(0)), ZoneId.systemDefault()) else null
    }

    fun streak(today: LocalDate): Int = Streaks.current(completedDays(), breakDays(), today)

    /** All scored points (evening sessions and alarm sentences) minus emergency-dismiss penalties. */
    fun totalPoints(): Int {
        val earned = db.rawQuery(
            "SELECT (SELECT COALESCE(SUM(total), 0) FROM sessions) + (SELECT COALESCE(SUM(total), 0) FROM alarm_reviews)", null,
        ).use { it.moveToFirst(); it.getInt(0) }
        return earned - Points.EMERGENCY_PENALTY * breakCount()
    }

    private fun Cursor.alarmReview(): AlarmReview {
        fun str(c: String) = getColumnIndexOrThrow(c).let { if (isNull(it)) null else getString(it) }
        fun int(c: String) = getColumnIndexOrThrow(c).let { if (isNull(it)) null else getInt(it) }
        return AlarmReview(
            day = LocalDate.parse(str("day")), word = str("word")!!, tier = int("tier")!!, clip = str("clip")!!,
            scored = int("scored") == 1, error = str("error"), transcript = str("transcript"),
            score = int("score"), total = int("total"), feedback = str("feedback"),
        )
    }

    private fun Cursor.session(): Session {
        fun str(c: String) = getColumnIndexOrThrow(c).let { if (isNull(it)) null else getString(it) }
        fun int(c: String) = getColumnIndexOrThrow(c).let { if (isNull(it)) null else getInt(it) }
        val pitch = JSONArray(str("pitch")!!)
        val mono = JSONArray(str("monotone")!!)
        val fb = str("feedback")?.let(::JSONObject)
        return Session(
            day = LocalDate.parse(str("day")),
            word = str("word")!!,
            tier = int("tier")!!,
            reviews = JSONArray(str("reviews")!!).let { a -> List(a.length()) { a.getString(it) } },
            clip = str("clip")!!,
            alarmClip = str("alarm_clip"),
            recordedAt = getLong(getColumnIndexOrThrow("recorded_at")),
            pitch = FloatArray(pitch.length()) { pitch.getDouble(it).toFloat() },
            monotone = List(mono.length()) { mono.getJSONArray(it).let { p -> p.getInt(0) to p.getInt(1) } },
            scored = int("scored") == 1,
            error = str("error"),
            model = str("model"),
            transcript = str("transcript"),
            usage = int("usage"), keywords = int("keywords"), fluency = int("fluency"), confidence = int("confidence"),
            base = int("base"), streak = int("streak"), total = int("total"),
            feedback = fb?.keys()?.asSequence()?.associateWith { fb.getString(it) } ?: emptyMap(),
            alarmFeedback = str("alarm_feedback"),
        )
    }
}
