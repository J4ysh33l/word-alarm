package com.wordalarm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class ProgressTest {
    private val d = LocalDate.of(2026, 11, 23) // a Monday
    private fun days(vararg offsets: Int) = offsets.map { d.plusDays(it.toLong()) }.toSet()

    @Test fun sessionDayRollsOverAtTwo() {
        assertEquals(d, SessionDay.of(d.plusDays(1).atTime(1, 59)))
        assertEquals(d.plusDays(1), SessionDay.of(d.plusDays(1).atTime(2, 0)))
    }

    @Test fun keywordAndStreakAndTotal() {
        assertEquals(30, Points.keywordScore(true, 2))
        assertEquals(10, Points.keywordScore(false, 5))
        assertEquals(1.0, Points.streakMultiplier(1), 1e-9)
        assertEquals(1.5, Points.streakMultiplier(6), 1e-9)
        assertEquals(2.0, Points.streakMultiplier(40), 1e-9)
        // 80 x tier 3 x 1.5 = 360, plus review tiers 2 and 5 -> 10 + 25
        assertEquals(395, Points.total(80, 3, 6, listOf(2, 5)))
    }

    @Test fun currentStreakCountsBackAndHonoursBreaks() {
        val done = days(0, 1, 2, 4, 5)
        assertEquals(2, Streaks.current(done, emptySet(), d.plusDays(5)))
        assertEquals(2, Streaks.current(done, emptySet(), d.plusDays(6))) // today not done yet
        assertEquals(0, Streaks.current(done, emptySet(), d.plusDays(7)))  // yesterday missed
        assertEquals(1, Streaks.current(done, days(5), d.plusDays(5)))     // dismissed this morning
        assertEquals(3, Streaks.best(done, emptySet()))
        assertEquals(2, Streaks.best(done, days(1)))
    }

    @Test fun reviewIntervalsAndPicking() {
        assertEquals(4, Review.next(2, used = true))
        assertEquals(1, Review.next(16, used = false))
        assertEquals(Review.MAX_INTERVAL, Review.next(50, used = true))
        val due = listOf("a" to d.plusDays(3), "b" to d, "c" to d.minusDays(2), "main" to d.minusDays(5))
        assertEquals(listOf("c", "b"), Review.pick(due, d, "main", 2))
        assertEquals(listOf("c"), Review.pick(due, d, "main", 1))
        assertEquals(emptyList<String>(), Review.pick(due, d, "main", 0))
    }

    @Test fun reviewCountFollowsTier() {
        assertEquals(listOf(2, 2, 1, 0, 0), (1..5).map(Review::defaultCount))
    }

    @Test fun extraReviewClearsBacklogFirstThenPullsEarly() {
        val all = listOf("a" to d.plusDays(3), "b" to d, "c" to d.minusDays(2), "main" to d.minusDays(5))
        assertEquals("c", Review.extra(all, setOf("main")))
        assertEquals("b", Review.extra(all, setOf("main", "c")))
        assertEquals("a", Review.extra(all, setOf("main", "c", "b"))) // nothing due: soonest, early
        assertEquals(null, Review.extra(all, setOf("MAIN", "a", "b", "c")))
    }

    @Test fun weeklyStats() {
        val s = listOf(
            SessionSummary(d, 100, 70, 10),
            SessionSummary(d.plusDays(1), null, null, null),
            SessionSummary(d.minusDays(7), 50, 40, 12),
        )
        val w = Stats.weekly(s, d.plusDays(2), weeks = 3)
        assertEquals(listOf(d.minusWeeks(2), d.minusWeeks(1), d), w.map { it.weekStart })
        assertNull(w[0].avgTotal)
        assertEquals(50.0, w[1].avgTotal!!, 1e-9)
        assertEquals(2, w[2].words)
        assertEquals(100.0, w[2].avgTotal!!, 1e-9)
    }

    @Test fun badges() {
        val b = Badges.all(wordsLearned = 100, bestStreak = 8, bestBase = 91).filter { it.earned }.map { it.title }
        assertTrue("Century" in b && "One week" in b && "Silver tongue" in b)
        assertTrue("One month" !in b)
    }

    @Test fun scheduleNextAlarmWithOverridesAndOffDays() {
        val alarm = List(7) { DayTime(it < 5, 7, 0) } // weekdays only
        val s = Schedule(alarm, List(7) { DayTime(true, 21, 30) }, mapOf(d.plusDays(1) to DayTime(true, 6, 15)))
        assertEquals(d.atTime(7, 0), s.nextAlarm(d.atTime(6, 0)))
        assertEquals(d.plusDays(1).atTime(6, 15), s.nextAlarm(d.atTime(7, 0)))  // override on Tuesday
        assertEquals(d.plusDays(7).atTime(7, 0), s.nextAlarm(d.plusDays(4).atTime(8, 0))) // Fri after -> Mon
        assertEquals(d.atTime(21, 30), s.nextReminder(d.atTime(12, 0)))
        val off = s.copy(overrides = mapOf(d to DayTime(false, 7, 0)))
        assertEquals(d.plusDays(1).atTime(7, 0), off.nextAlarm(d.atTime(6, 0)))
        assertNull(Schedule.everyDay(DayTime(false, 7, 0)).nextAlarm(LocalDateTime.of(2026, 1, 1, 0, 0)))
    }

    @Test fun scheduleJsonRoundTripAndPrune() {
        val s = Schedule(List(7) { DayTime(it % 2 == 0, 6 + it, 5) }, List(7) { DayTime(true, 20, 0) },
            mapOf(d to DayTime(false, 7, 0), d.minusDays(3) to DayTime(true, 5, 0)))
        assertEquals(s, Schedule.fromJson(s.toJson()))
        assertEquals(setOf(d), s.pruned(d).overrides.keys)
        assertNull(Schedule.fromJson("junk"))
    }
}
