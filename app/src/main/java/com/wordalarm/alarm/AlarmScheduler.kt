package com.wordalarm.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.wordalarm.MainActivity
import com.wordalarm.data.AlarmSettings
import java.util.Calendar

/** Arms the single daily alarm with [AlarmManager.setAlarmClock]. */
object AlarmScheduler {
    private const val REQUEST_FIRE = 1
    private const val REQUEST_SHOW = 2

    /** Next time [hour]:[minute] occurs strictly after [now]. */
    fun nextTrigger(hour: Int, minute: Int, now: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_YEAR, 1)
        return cal.timeInMillis
    }

    /** Arms or cancels according to [settings]. Returns the trigger time, or null if disabled. */
    fun apply(context: Context, settings: AlarmSettings): Long? {
        if (!settings.enabled) {
            cancel(context)
            return null
        }
        val at = nextTrigger(settings.hour, settings.minute)
        scheduleAt(context, at)
        return at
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
