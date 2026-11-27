package com.wordalarm

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.wordalarm.audio.WordAudioJob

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
        WordAudioJob.ensureScheduled(this)
    }

    companion object {
        const val ALARM_CHANNEL_ID = "alarm"
    }
}
