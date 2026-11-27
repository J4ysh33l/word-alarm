package com.wordalarm.evening

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.wordalarm.MainActivity
import com.wordalarm.WordAlarmApp
import com.wordalarm.data.Prefs
import com.wordalarm.data.Schedule
import com.wordalarm.data.SessionDay
import com.wordalarm.data.SessionRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneId

/** Evening reminder at the per-weekday time. Inexact is fine: it's a nudge, not an alarm. */
object Reminder {
    private const val REQUEST = 10
    private const val NOTIFICATION_ID = 43

    fun schedule(context: Context, schedule: Schedule) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = intent(context)
        val next = schedule.nextReminder(LocalDateTime.now())
        if (next == null) {
            am.cancel(pi)
            return
        }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), pi)
    }

    private fun intent(context: Context) = PendingIntent.getBroadcast(
        context, REQUEST, Intent(context, ReminderReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun notify(context: Context, word: String) {
        val open = PendingIntent.getActivity(
            context, REQUEST,
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_EVENING, true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, WordAlarmApp.REMINDER_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Time to practise \"$word\"")
            .setContentText("Record your 1-minute clip before 2 a.m. to keep your streak.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { context.getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, n) }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val day = SessionDay.of(LocalDateTime.now())
                val sessions = SessionRepository(context)
                if (sessions.get(day) == null) Reminder.notify(context, sessions.plan(day).word.word)
                Reminder.schedule(context, Prefs(context).scheduleNow())
            } finally {
                pending.finish()
            }
        }
    }
}
