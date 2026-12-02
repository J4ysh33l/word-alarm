package com.wordalarm

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.wordalarm.alarm.AlarmScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class WordAlarmApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            ALARM_CHANNEL_ID,
            "Alarm",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Morning alarm. Sound is played by the app, not the channel."
            setSound(null, null)
            enableVibration(false)
            setBypassDnd(true)
        }
        nm.createNotificationChannel(channel)
        nm.createNotificationChannel(
            NotificationChannel(REMINDER_CHANNEL_ID, "Evening reminder", NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = "Reminds you to record today's clip." },
        )
        nm.createNotificationChannel(
            NotificationChannel(PLAYBACK_CHANNEL_ID, "Playback", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "Controls for playing back your clips." },
        )
        SyncJob.ensureScheduled(this)
        // Keeps the alarm and evening reminder armed after installs and updates, before Settings is ever opened.
        CoroutineScope(Dispatchers.IO).launch { runCatching { AlarmScheduler.rearmAll(this@WordAlarmApp) } }
    }

    companion object {
        const val ALARM_CHANNEL_ID = "alarm"
        const val REMINDER_CHANNEL_ID = "reminder"
        const val PLAYBACK_CHANNEL_ID = "playback"

        /** For work that must finish after its screen closes (a clip's compression, its swap to Opus). */
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
