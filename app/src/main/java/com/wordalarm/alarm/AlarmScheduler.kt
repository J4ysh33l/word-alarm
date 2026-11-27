package com.wordalarm.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.wordalarm.MainActivity
import com.wordalarm.data.Prefs
import com.wordalarm.data.Schedule
import com.wordalarm.evening.Reminder
import java.time.LocalDateTime
import java.time.ZoneId

/** Arms the next morning alarm with [AlarmManager.setAlarmClock]. */
object AlarmScheduler {
    private const val REQUEST_FIRE = 1
    private const val REQUEST_SHOW = 2

    /** Arms the next alarm in [schedule], or cancels if every day is off. Returns the trigger time. */
    fun apply(context: Context, schedule: Schedule): Long? {
        val next = schedule.nextAlarm(LocalDateTime.now())
        if (next == null) {
            cancel(context)
            return null
        }
        val at = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        scheduleAt(context, at)
        return at
    }

    /** Re-arms the alarm and the evening reminder from saved settings. */
    suspend fun rearmAll(context: Context) {
        val schedule = Prefs(context).scheduleNow()
        apply(context, schedule)
        Reminder.schedule(context, schedule)
    }

    fun scheduleAt(context: Context, triggerAtMillis: Long) {
        val am = context.getSystemService(AlarmManager::class.java)
        val info = AlarmManager.AlarmClockInfo(triggerAtMillis, showIntent(context))
        am.setAlarmClock(info, fireIntent(context))
    }

    fun cancel(context: Context) {
        context.getSystemService(AlarmManager::class.java).cancel(fireIntent(context))
    }

    fun nextScheduled(context: Context): Long? =
        context.getSystemService(AlarmManager::class.java).nextAlarmClock
            ?.takeIf { it.showIntent?.creatorPackage == context.packageName }
            ?.triggerTime

    private fun fireIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQUEST_FIRE,
            Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_FIRE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun showIntent(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            REQUEST_SHOW,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}
