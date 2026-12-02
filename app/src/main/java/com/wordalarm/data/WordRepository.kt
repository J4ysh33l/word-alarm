package com.wordalarm.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import java.io.File
import java.time.LocalDate
import kotlin.random.Random

/** One related form of a word, e.g. "understood" (past) or "understandable" (describes a thing). [tip] is set only when the form is tricky. */
data class FamilyMember(val form: String, val label: String, val example: String, val tip: String?)

data class Word(
    val word: String,
    val pos: String,
    val ipa: String?,
    val meaning: String,
    val example: String,
    val etymology: String,
    val synonyms: List<String>,
    val antonyms: List<String>,
    /** Inflected forms from the dataset (ran, runs, running), including irregular ones. */
    val forms: List<String>,
    /** Up to 4 useful related words (inflections and derivations) with an example each. */
    val family: List<FamilyMember>,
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
    private val progress = ProgressDb.get(app)

    /**
     * The word given on session day [day]. If that day has none yet: the previous word again if its
     * evening session was never done (carry-over), otherwise the next queued word or a fresh one.
     */
    @Synchronized
    fun wordForDay(day: LocalDate): Word {
        val db = progress.writableDatabase
        val existing = db.rawQuery("SELECT word FROM daily WHERE day = ?", arrayOf(day.toString()))
            .use { if (it.moveToFirst()) it.getString(0) else null }
        existing?.let { load(it) }?.let { return it }

        val carried = if (existing != null) null else db.rawQuery(
            "SELECT d.word FROM daily d WHERE d.day < ? AND NOT EXISTS (SELECT 1 FROM sessions s WHERE s.day = d.day) " +
                "AND d.day = (SELECT MAX(day) FROM daily WHERE day < ?)",
            arrayOf(day.toString(), day.toString()),
        ).use { if (it.moveToFirst()) it.getString(0) else null }?.takeIf { load(it) != null }

        // Otherwise (or if the stored word was dropped from a newer dataset): next queued word, else a fresh one.
        val used = column(db, "SELECT word FROM daily").toSet()
        val picked = carried
            ?: column(db, "SELECT word FROM queue ORDER BY pos").firstOrNull { it !in used && load(it) != null }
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

    fun load(word: String): Word? =
        words.rawQuery(
            "SELECT word, pos, ipa, meaning, example, etymology, synonyms, forms, tier, antonyms, family FROM words WHERE word = ?",
            arrayOf(word),
        ).use { c ->
            if (!c.moveToFirst()) return null
            val forms = JSONArray(c.getString(7))
            val family = JSONArray(c.getString(10))
            Word(
                word = c.getString(0),
                pos = c.getString(1),
                ipa = if (c.isNull(2)) null else c.getString(2),
                meaning = c.getString(3),
                example = c.getString(4),
                etymology = c.getString(5),
                synonyms = JSONArray(c.getString(6)).let { a -> List(a.length()) { a.getString(it) } },
                antonyms = JSONArray(c.getString(9)).let { a -> List(a.length()) { a.getString(it) } },
                forms = List(forms.length()) { forms.getJSONObject(it).getString("form") },
                family = List(family.length()) {
                    family.getJSONObject(it).let { m ->
                        FamilyMember(m.getString("form"), m.getString("label"), m.getString("example"), m.optString("tip").ifEmpty { null })
                    }
                },
                tier = c.getInt(8),
            )
        }

    /**
     * Words whose headword, one of its forms (tenses, plurals) or a word-family member starts with
     * [query]: "embroiled" finds embroil. Exact headword first, then headword prefixes, shortest first.
     */
    @Synchronized
    fun search(query: String, limit: Int = 30): List<Word> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val prefix = likeEscape(q) + "%"
        val inJson = "%\"form\": \"" + prefix // forms and family are JSON arrays of {"form": ...}
        return words.rawQuery(
            "SELECT word FROM words WHERE word LIKE ?1 ESCAPE '\\' OR forms LIKE ?2 ESCAPE '\\' OR family LIKE ?2 ESCAPE '\\' " +
                "ORDER BY word = ?3 DESC, word LIKE ?1 ESCAPE '\\' DESC, length(word), word LIMIT $limit",
            arrayOf(prefix, inJson, q),
        ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }.mapNotNull { load(it) }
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

/** Escapes a user's text for a SQL LIKE pattern with ESCAPE '\', so "%" and "_" match literally. */
fun likeEscape(s: String): String = s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
