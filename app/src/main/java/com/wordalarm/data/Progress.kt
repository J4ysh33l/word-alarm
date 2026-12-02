package com.wordalarm.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.TemporalAdjusters
import kotlin.math.min
import kotlin.math.roundToInt

/** Pure progress rules (no Android), so they run in JVM unit tests. */

/** The evening session for day D can be done until 02:00 on D+1. */
object SessionDay {
    const val DEADLINE_HOUR = 2
    fun of(now: LocalDateTime): LocalDate =
        if (now.hour < DEADLINE_HOUR) now.toLocalDate().minusDays(1) else now.toLocalDate()
}

object Points {
    const val MAIN_KEYWORD = 20
    const val REVIEW_KEYWORD = 5
    const val EMERGENCY_PENALTY = 50
    const val MAX_STREAK_MULT = 2.0
    private const val STREAK_STEP = 0.1

    /** Keywords part (0..30): today's word 20, each review word 5. */
    fun keywordScore(mainPresent: Boolean, reviewsPresent: Int): Int =
        (if (mainPresent) MAIN_KEYWORD else 0) + REVIEW_KEYWORD * reviewsPresent.coerceIn(0, 2)

    /** 1.0x on day 1, +0.1 per extra day, capped at 2.0x (day 11+). */
    fun streakMultiplier(streak: Int): Double = min(MAX_STREAK_MULT, 1.0 + STREAK_STEP * (streak - 1).coerceAtLeast(0))

    /**
     * Day points: base (0..100) x main word's tier (1..5) x streak multiplier, plus each
     * review word that was used: 5 x its own tier.
     */
    fun total(base: Int, mainTier: Int, streak: Int, reviewTiersUsed: List<Int>): Int =
        (base * mainTier.coerceIn(1, 5) * streakMultiplier(streak)).roundToInt() +
            reviewTiersUsed.sumOf { REVIEW_KEYWORD * it.coerceIn(1, 5) }
}

object Streaks {
    /**
     * Current streak on session day [today]: consecutive completed days ending today (or
     * yesterday, if today isn't done yet). A day in [breakDays] (emergency dismiss) starts over.
     */
    fun current(completed: Set<LocalDate>, breakDays: Set<LocalDate>, today: LocalDate): Int {
        var d = if (today in completed) today else today.minusDays(1)
        var n = 0
        while (d in completed) {
            n++
            if (d in breakDays) break
            d = d.minusDays(1)
        }
        return n
    }

    /** Longest run ever, with the same break rule. */
    fun best(completed: Set<LocalDate>, breakDays: Set<LocalDate>): Int {
        var best = 0
        var run = 0
        var prev: LocalDate? = null
        for (d in completed.sorted()) {
            run = if (prev != null && d == prev.plusDays(1) && d !in breakDays) run + 1 else 1
            best = maxOf(best, run)
            prev = d
        }
        return best
    }
}

/** Simple doubling spaced repetition for review words. */
object Review {
    const val MAX_INTERVAL = 60
    const val FIRST_INTERVAL = 2

    /** New interval in days after a session where the word was ([used]) or wasn't used. */
    fun next(interval: Int, used: Boolean): Int = if (used) min(MAX_INTERVAL, interval * 2) else 1

    /** Most review words one evening can hold, defaults plus ones added with the + button. */
    const val MAX_REVIEWS = 4

    /** Review words given by default: easy main words get more, hard ones none. */
    fun defaultCount(mainTier: Int): Int = when (mainTier) {
        1, 2 -> 2
        3 -> 1
        else -> 0
    }

    /** Up to [count] due words (due <= today), most overdue first, never today's main word. */
    fun pick(due: List<Pair<String, LocalDate>>, today: LocalDate, mainWord: String, count: Int): List<String> =
        due.filter { !it.second.isAfter(today) && !it.first.equals(mainWord, true) }
            .sortedBy { it.second }
            .take(count)
            .map { it.first }

    /**
     * One more word for the + button, skipping [exclude] (tonight's words): the most overdue due
     * word first, to clear the backlog; when nothing is due, the word due soonest, reviewed early.
     */
    fun extra(all: List<Pair<String, LocalDate>>, exclude: Set<String>): String? =
        all.filter { w -> exclude.none { it.equals(w.first, true) } }.minByOrNull { it.second }?.first
}

data class SessionSummary(
    val day: LocalDate,
    val total: Int?,      // null until scored
    val base: Int?,
    val fluency: Int?,
)

data class WeekStat(val weekStart: LocalDate, val avgTotal: Double?, val words: Int, val avgFluency: Double?)

object Stats {
    /** The last [weeks] Monday-based weeks up to [today], oldest first. */
    fun weekly(sessions: List<SessionSummary>, today: LocalDate, weeks: Int = 8): List<WeekStat> {
        val thisWeek = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return (weeks - 1 downTo 0).map { back ->
            val start = thisWeek.minusWeeks(back.toLong())
            val inWeek = sessions.filter { !it.day.isBefore(start) && it.day.isBefore(start.plusWeeks(1)) }
            WeekStat(
                weekStart = start,
                avgTotal = inWeek.mapNotNull { it.total }.takeIf { it.isNotEmpty() }?.average(),
                words = inWeek.size,
                avgFluency = inWeek.mapNotNull { it.fluency }.takeIf { it.isNotEmpty() }?.average(),
            )
        }
    }
}

data class Badge(val title: String, val detail: String, val earned: Boolean)

object Badges {
    fun all(wordsLearned: Int, bestStreak: Int, bestBase: Int?): List<Badge> = listOf(
        Badge("First words", "Finish your first evening session", wordsLearned >= 1),
        Badge("One week", "7-day streak", bestStreak >= 7),
        Badge("One month", "30-day streak", bestStreak >= 30),
        Badge("Unstoppable", "100-day streak", bestStreak >= 100),
        Badge("Fifty", "50 words learned", wordsLearned >= 50),
        Badge("Century", "100 words learned", wordsLearned >= 100),
        Badge("A year of words", "365 words learned", wordsLearned >= 365),
        Badge("Silver tongue", "Score 90+ out of 100 before multipliers", (bestBase ?: 0) >= 90),
    )
}
