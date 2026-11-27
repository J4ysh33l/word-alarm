package com.wordalarm.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

data class DayTime(val enabled: Boolean, val hour: Int, val minute: Int) {
    fun at(day: LocalDate): LocalDateTime = day.atTime(LocalTime.of(hour, minute))
}

/**
 * Per-weekday times (index 0 = Monday) for the morning alarm and the evening reminder,
 * plus one-off alarm overrides for specific dates.
 */
data class Schedule(
    val alarm: List<DayTime>,
    val evening: List<DayTime>,
    val overrides: Map<LocalDate, DayTime> = emptyMap(),
) {
    /** The alarm setting that applies on [day] (override first). */
    fun alarmOn(day: LocalDate): DayTime = overrides[day] ?: alarm[day.dayOfWeek.value - 1]

    /** Next alarm strictly after [now], or null if every day is off. */
    fun nextAlarm(now: LocalDateTime): LocalDateTime? = next(now) { alarmOn(it) }

    /** Next evening reminder strictly after [now], or null if every day is off. */
    fun nextReminder(now: LocalDateTime): LocalDateTime? = next(now) { evening[it.dayOfWeek.value - 1] }

    private fun next(now: LocalDateTime, setting: (LocalDate) -> DayTime): LocalDateTime? {
        for (i in 0..7) {
            val day = now.toLocalDate().plusDays(i.toLong())
            val s = setting(day)
            if (s.enabled && s.at(day).isAfter(now)) return s.at(day)
        }
        return null
    }

    /** Drops overrides for days already past. */
    fun pruned(today: LocalDate) = copy(overrides = overrides.filterKeys { !it.isBefore(today) })

    fun toJson(): String = JSONObject()
        .put("alarm", week(alarm))
        .put("evening", week(evening))
        .put("overrides", JSONObject().apply { overrides.forEach { (d, t) -> put(d.toString(), dt(t)) } })
        .toString()

    companion object {
        fun everyDay(alarm: DayTime, evening: DayTime = DayTime(true, 21, 0)) =
            Schedule(List(7) { alarm }, List(7) { evening })

        fun fromJson(json: String): Schedule? = runCatching {
            val o = JSONObject(json)
            fun week(a: JSONArray) = List(7) { dt(a.getJSONObject(it)) }
            val ov = o.optJSONObject("overrides") ?: JSONObject()
            Schedule(
                alarm = week(o.getJSONArray("alarm")),
                evening = week(o.getJSONArray("evening")),
                overrides = ov.keys().asSequence().associate { LocalDate.parse(it) to dt(ov.getJSONObject(it)) },
            )
        }.getOrNull()

        private fun week(days: List<DayTime>) = JSONArray().apply { days.forEach { put(dt(it)) } }
        private fun dt(t: DayTime) = JSONObject().put("on", t.enabled).put("h", t.hour).put("m", t.minute)
        private fun dt(o: JSONObject) = DayTime(o.getBoolean("on"), o.getInt("h"), o.getInt("m"))
    }
}
