package com.wordalarm.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * progress.db, the user's own data: words given per day, the upcoming-word queue, evening
 * sessions with scores, alarm sentence reviews, the review schedule and emergency dismisses. One shared instance.
 */
class ProgressDb private constructor(context: Context) : SQLiteOpenHelper(context, "progress.db", null, 7) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE daily (day TEXT PRIMARY KEY NOT NULL, word TEXT NOT NULL)")
        onUpgrade(db, 1, 7)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            // Upcoming main words, picked ahead so their audio can be made in one weekly call.
            db.execSQL("CREATE TABLE queue (pos INTEGER PRIMARY KEY AUTOINCREMENT, word TEXT NOT NULL UNIQUE)")
        }
        if (oldVersion < 3) {
            db.execSQL(
                """CREATE TABLE sessions (
                    day TEXT PRIMARY KEY NOT NULL,
                    word TEXT NOT NULL,
                    tier INTEGER NOT NULL,
                    reviews TEXT NOT NULL,          -- JSON array of review words
                    clip TEXT NOT NULL,             -- evening clip path
                    alarm_clip TEXT,                -- that morning's alarm sentence, if any
                    recorded_at INTEGER NOT NULL,
                    pitch TEXT NOT NULL,            -- JSON array, Pitch.POINTS_PER_SEC values per second
                    monotone TEXT NOT NULL,         -- JSON array of [startSec, endSec]
                    scored INTEGER NOT NULL DEFAULT 0,
                    error TEXT,
                    model TEXT,
                    transcript TEXT,
                    usage INTEGER, keywords INTEGER, fluency INTEGER, confidence INTEGER,
                    base INTEGER, streak INTEGER, total INTEGER,
                    feedback TEXT,                  -- JSON object
                    alarm_feedback TEXT
                )""",
            )
            db.execSQL("CREATE TABLE reviews (word TEXT PRIMARY KEY NOT NULL, interval INTEGER NOT NULL, due TEXT NOT NULL)")
            db.execSQL("CREATE TABLE breaks (at INTEGER NOT NULL, day TEXT NOT NULL)")
        }
        if (oldVersion < 4) {
            // Weekly coach reports from Gemini, keyed by the last day they cover.
            db.execSQL("CREATE TABLE reports (until_day TEXT PRIMARY KEY NOT NULL, created INTEGER NOT NULL, model TEXT NOT NULL, json TEXT NOT NULL)")
        }
        if (oldVersion < 5) {
            // Every model API call, for the Token usage page.
            db.execSQL(
                """CREATE TABLE api_calls (
                    at INTEGER NOT NULL, purpose TEXT NOT NULL, model TEXT NOT NULL, ms INTEGER NOT NULL, http INTEGER NOT NULL,
                    prompt_tokens INTEGER NOT NULL, output_tokens INTEGER NOT NULL, thought_tokens INTEGER NOT NULL,
                    total_tokens INTEGER NOT NULL, error TEXT
                )""",
            )
            db.execSQL("CREATE INDEX api_calls_at ON api_calls(at)")
        }
        if (oldVersion < 6) {
            // The morning alarm sentence, reviewed by Gemini once online. total = score x tier.
            db.execSQL(
                """CREATE TABLE alarm_reviews (
                    day TEXT PRIMARY KEY NOT NULL, word TEXT NOT NULL, tier INTEGER NOT NULL, clip TEXT NOT NULL,
                    recorded_at INTEGER NOT NULL, scored INTEGER NOT NULL DEFAULT 0, error TEXT, model TEXT,
                    transcript TEXT, score INTEGER, total INTEGER, feedback TEXT
                )""",
            )
        }
        if (oldVersion < 7) {
            // Evening scoring invented "alarm feedback" from the evening clip when no alarm audio was sent
            // (always without a clip; with any clip since the alarm got its own review on 2026-11-28).
            db.execSQL("UPDATE sessions SET alarm_feedback = NULL WHERE alarm_clip IS NULL OR day >= '2026-11-28'")
        }
    }

    companion object {
        @Volatile private var instance: ProgressDb? = null
        fun get(context: Context): ProgressDb =
            instance ?: synchronized(this) { instance ?: ProgressDb(context.applicationContext).also { instance = it } }
    }
}

fun SQLiteDatabase.strings(sql: String, vararg args: String): List<String> =
    rawQuery(sql, args).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
