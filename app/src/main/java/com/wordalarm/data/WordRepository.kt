package com.wordalarm.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import java.io.File
import java.time.LocalDate
import kotlin.random.Random

data class Word(
    val word: String,
    val pos: String,
    val ipa: String?,
    val meaning: String,
    val example: String,
    val etymology: String,
    val synonyms: List<String>,
    /** Inflected forms from the dataset (ran, runs, running), including irregular ones. */
    val forms: List<String>,
    val tier: Int,
)

/**
 * The bundled word list (assets/words.db, built by dataset/build_words.py, read-only) plus
 * which word was given on which day and the queue of pre-picked upcoming words (progress.db). Days store the word text, not its id,
 * because ids change when the dataset is rebuilt. Call from a background thread.
 */
class WordRepository(context: Context) {
    private val app = context.applicationContext
    private val words: SQLiteDatabase by lazy { openWords() }
    private val progress = object : SQLiteOpenHelper(app, "progress.db", null, 2) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE daily (day TEXT PRIMARY KEY NOT NULL, word TEXT NOT NULL)")
            createQueue(db)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) createQueue(db)
        }

        // Upcoming main words, picked ahead so their audio can be made in one weekly call.
        private fun createQueue(db: SQLiteDatabase) =
            db.execSQL("CREATE TABLE queue (pos INTEGER PRIMARY KEY AUTOINCREMENT, word TEXT NOT NULL UNIQUE)")
    }

    /** The word given on [day]. Assigns a new, never-used word if that day has none yet. */
    @Synchronized
    fun wordForDay(day: LocalDate): Word {
        val db = progress.writableDatabase
        val existing = db.rawQuery("SELECT word FROM daily WHERE day = ?", arrayOf(day.toString()))
            .use { if (it.moveToFirst()) it.getString(0) else null }
        existing?.let { load(it) }?.let { return it }

        // No word yet, or the stored word was dropped from a newer dataset: next queued word, else a fresh one.
        val used = column(db, "SELECT word FROM daily").toSet()
        val picked = column(db, "SELECT word FROM queue ORDER BY pos").firstOrNull { it !in used && load(it) != null }
            ?: pickNew(used)
        db.delete("queue", "word = ?", arrayOf(picked))
        db.insertWithOnConflict(
            "daily", null,
            ContentValues().apply { put("day", day.toString()); put("word", picked) },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
        return load(picked)!!
    }

    /** The next [count] main words, in order. Tops the queue up with never-used words first. */
    @Synchronized
    fun upcoming(count: Int): List<Word> {
        val db = progress.writableDatabase
        val used = column(db, "SELECT word FROM daily").toSet()
        db.delete("queue", "word IN (SELECT word FROM daily)", null)
        var queued = column(db, "SELECT word FROM queue ORDER BY pos").filter { load(it) != null }
        while (queued.size < count) {
            val next = pickNew(used + queued)
            if (next in queued) break // every word is used or queued
            db.insert("queue", null, ContentValues().apply { put("word", next) })
            queued = queued + next
        }
        return queued.take(count).mapNotNull { load(it) }
    }

    private fun pickNew(exclude: Set<String>): String {
        val candidates = words.rawQuery("SELECT word, tier FROM words", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0) to c.getInt(1)) } }
        return WordPicker.pick(Random.Default, candidates, exclude)
            ?: WordPicker.pick(Random.Default, candidates, emptySet()) // every word used: start over
            ?: error("words.db is empty")
    }

    private fun column(db: SQLiteDatabase, sql: String): List<String> =
        db.rawQuery(sql, null).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    /**
     * The morning alarm's keyword: the latest word given before [today]. Missed evenings
     * therefore carry the last word over. On the very first run there is no history,
     * so yesterday gets a word now.
     */
    @Synchronized
    fun alarmWord(today: LocalDate): Word {
        progress.readableDatabase
            .rawQuery("SELECT word FROM daily WHERE day < ? ORDER BY day DESC", arrayOf(today.toString()))
            .use { c -> while (c.moveToNext()) load(c.getString(0))?.let { return it } }
        return wordForDay(today.minusDays(1))
    }

    private fun load(word: String): Word? =
        words.rawQuery(
            "SELECT word, pos, ipa, meaning, example, etymology, synonyms, forms, tier FROM words WHERE word = ?",
            arrayOf(word),
        ).use { c ->
            if (!c.moveToFirst()) return null
            val forms = JSONArray(c.getString(7))
            Word(
                word = c.getString(0),
                pos = c.getString(1),
                ipa = if (c.isNull(2)) null else c.getString(2),
                meaning = c.getString(3),
                example = c.getString(4),
                etymology = c.getString(5),
                synonyms = JSONArray(c.getString(6)).let { a -> List(a.length()) { a.getString(it) } },
                forms = List(forms.length()) { forms.getJSONObject(it).getString("form") },
                tier = c.getInt(8),
            )
        }

    /** Copies the asset to app storage (SQLite can't open assets directly), again after each app update. */
    private fun openWords(): SQLiteDatabase {
        val file = app.getDatabasePath("words.db")
        val stamp = File(file.path + ".stamp")
        val installed = app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime.toString()
        if (!file.exists() || !stamp.exists() || stamp.readText() != installed) {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            app.assets.open("words.db").use { input -> tmp.outputStream().use { input.copyTo(it) } }
            if (!tmp.renameTo(file)) error("Could not install words.db")
            stamp.writeText(installed)
        }
        return SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
    }
}
