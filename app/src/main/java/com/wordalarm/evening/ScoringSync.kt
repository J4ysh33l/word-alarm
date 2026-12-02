package com.wordalarm.evening

import android.content.Context
import com.wordalarm.data.Points
import com.wordalarm.data.Prefs
import com.wordalarm.data.Session
import com.wordalarm.data.SessionRepository
import com.wordalarm.data.Streaks
import com.wordalarm.data.WordRepository
import com.wordalarm.gemini.AlarmScoring
import com.wordalarm.gemini.GeminiClient
import com.wordalarm.gemini.GeminiModels
import com.wordalarm.gemini.GeminiOutcome
import com.wordalarm.gemini.Scoring
import com.wordalarm.rule.SentenceRule
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.Base64

/** Sends unscored alarm sentences and evening clips to Gemini, oldest first, and stores the scores. */
object ScoringSync {
    private val lock = Mutex() // the job and the "Score now" button must not score the same day twice

    sealed interface Result {
        data object Nothing : Result
        data object NoKey : Result
        data class Done(val scored: Int, val failed: List<String>, val retryLater: Boolean) : Result
    }

    suspend fun run(context: Context): Result = lock.withLock {
        val repo = SessionRepository(context)
        val alarms = repo.unscoredAlarms()
        val pending = repo.unscored()
        if (pending.isEmpty() && alarms.isEmpty()) return Result.Nothing
        val key = Prefs(context).geminiKey() ?: return Result.NoKey
        var scored = 0
        val failed = mutableListOf<String>()
        val alarmClient = com.wordalarm.data.ApiLog.client(context, key, "alarm review")
        for (a in alarms) {
            val clip = File(a.clip).takeIf { it.exists() }
            if (clip == null) {
                repo.setAlarmError(a.day, "Recording is missing")
                continue
            }
            val meaning = WordRepository(context).load(a.word)?.meaning
            when (val r = alarmClient.generate(GeminiModels.SCORING, AlarmScoring.request(a.word, meaning, audio(clip)), AlarmScoring::parse)) {
                is GeminiOutcome.Ok -> {
                    repo.applyAlarmScore(a.day, r.model, r.value.transcript, r.value.score, r.value.score * a.tier, r.value.feedback)
                    scored++
                }
                is GeminiOutcome.Failed -> {
                    val msg = r.errors.lastOrNull() ?: "unknown error"
                    repo.setAlarmError(a.day, msg)
                    return Result.Done(scored, failed + "alarm ${a.day}: $msg", r.retryLater)
                }
            }
        }
        val client = com.wordalarm.data.ApiLog.client(context, key, "scoring")
        for (s in pending) {
            val clip = File(s.clip).takeIf { it.exists() }
            if (clip == null) {
                repo.setError(s.day, "Recording is missing")
                continue
            }
            when (val r = score(client, s, clip)) {
                is GeminiOutcome.Ok -> {
                    store(context, repo, s, r.model, r.value)
                    scored++
                }
                is GeminiOutcome.Failed -> {
                    val msg = r.errors.lastOrNull() ?: "unknown error"
                    repo.setError(s.day, msg)
                    failed += "${s.day}: $msg"
                    // Same cause (offline, bad key, quota) would hit the remaining days too.
                    return Result.Done(scored, failed, r.retryLater)
                }
            }
        }
        Result.Done(scored, failed, retryLater = false)
    }

    /**
     * Scores an already-scored day again (e.g. to see how much Gemini's scores vary).
     * Returns the error text, or null when the new score is stored.
     */
    suspend fun rescore(context: Context, day: java.time.LocalDate): String? = lock.withLock {
        val repo = SessionRepository(context)
        val s = repo.get(day) ?: return "No session that day."
        val clip = File(s.clip).takeIf { it.exists() } ?: return "The recording was deleted."
        val key = Prefs(context).geminiKey() ?: return "Add your Gemini API key in Settings first."
        when (val r = score(com.wordalarm.data.ApiLog.client(context, key, "rescore"), s, clip)) {
            is GeminiOutcome.Ok -> { store(context, repo, s, r.model, r.value, moveReviews = false); null }
            is GeminiOutcome.Failed -> r.errors.joinToString("\n")
        }
    }

    /**
     * Swaps a day's WAV clip (sent before compression finished) for its smaller Opus copy [draftOgg].
     * Under the lock, so a scoring run never reads a WAV that's being deleted.
     */
    suspend fun replaceClip(context: Context, day: java.time.LocalDate, wav: File, draftOgg: File) = lock.withLock {
        val repo = SessionRepository(context)
        try {
            if (repo.get(day)?.clip != wav.path) return@withLock // saved again meanwhile
            val ogg = File(wav.parentFile, wav.nameWithoutExtension + ".ogg")
            draftOgg.copyTo(ogg, overwrite = true)
            repo.updateClip(day, ogg.path)
            wav.delete()
        } finally {
            draftOgg.delete()
        }
    }

    private fun score(client: GeminiClient, s: Session, clip: File): GeminiOutcome<com.wordalarm.gemini.ScoringResult> {
        val request = Scoring.request(listOf(s.word) + s.reviews, audio(clip))
        return client.generate(GeminiModels.SCORING, request, Scoring::parse)
    }

    private fun audio(f: File): Pair<String, String> =
        (if (f.name.endsWith(".wav")) "audio/wav" else "audio/ogg") to Base64.getEncoder().encodeToString(f.readBytes())

    private fun store(context: Context, repo: SessionRepository, s: Session, model: String, r: com.wordalarm.gemini.ScoringResult, moveReviews: Boolean = true) {
        val words = WordRepository(context)
        fun used(w: String) = SentenceRule.check(r.transcript, w, words.load(w)?.forms.orEmpty()).keywordFound
        val mainUsed = used(s.word)
        val reviewUse = s.reviews.associateWith(::used)
        val keywords = Points.keywordScore(mainUsed, reviewUse.count { it.value })
        val base = r.usage + keywords + r.fluency + r.confidence
        // Streak as of that day, so scoring late (after being offline) gives the same result.
        val streak = Streaks.current(repo.completedDays().filter { !it.isAfter(s.day) }.toSet(), repo.breakDays(), s.day)
        val reviewTiers = reviewUse.filterValues { it }.keys.mapNotNull { words.load(it)?.tier }
        val total = Points.total(base, s.tier, streak, reviewTiers)
        repo.applyScore(s.day, model, r, keywords, base, streak, total, reviewUse, moveReviews)
    }
}
