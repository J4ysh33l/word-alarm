package com.wordalarm.alarm

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.wordalarm.WordAlarmApp
import com.wordalarm.data.Prefs
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Rings the alarm until the sentence check passes or the user uses an escape path.
 *
 * Starts as a mediaPlayback foreground service, because Android does not let a
 * service started from the background (the alarm broadcast) claim the microphone.
 * Once [AlarmActivity] is visible it sends [ACTION_ENABLE_MIC] and the service
 * adds the microphone type, so recording keeps working if the screen turns off.
 */
class AlarmService : Service() {
    private var player: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var savedAlarmVolume: Int? = null
    private var micEnabled = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_ENABLE_MIC -> if (_ringing.value) enableMic()
            ACTION_PAUSE_SOUND -> if (_ringing.value) silence()
            ACTION_RESUME_SOUND -> if (_ringing.value) startSound()
            ACTION_STOP -> {
                stopRinging()
                return START_NOT_STICKY
            }
            // ACTION_RING, or a null intent when the system restarts the service.
            else -> ring()
        }
        return START_STICKY
    }

    private fun ring() {
        startInForeground(ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        if (_ringing.value) return
        _ringing.value = true
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WordAlarm:ringing")
            .apply { acquire(60 * 60 * 1000L) }
        forceAlarmVolume()
        startSound()
        // Bring the alarm screen up directly too. This works when the screen is off or
        // locked; when the phone is in use the full-screen intent shows as a heads-up instead.
        try {
            startActivity(AlarmActivity.intent(this))
        } catch (e: Exception) {
            Log.w(TAG, "Direct activity start blocked; relying on full-screen intent", e)
        }
    }

    private fun enableMic() {
        if (micEnabled) return
        micEnabled = startInForeground(
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
        )
    }

    private fun startInForeground(types: Int): Boolean = try {
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), types)
        true
    } catch (e: Exception) {
        // Happens if the microphone type is requested while no activity is visible.
        Log.w(TAG, "startForeground(types=$types) failed", e)
        if (types != ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        }
        false
    }

    private fun buildNotification(): Notification {
        val fullScreen = PendingIntent.getActivity(
            this, 0, AlarmActivity.intent(this),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, WordAlarmApp.ALARM_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Wake up")
            .setContentText("Say a sentence with today's word to stop the alarm.")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(fullScreen, true)
            .setContentIntent(fullScreen)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun startSound() {
        if (player == null) {
            val uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            player = try {
                MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    setDataSource(this@AlarmService, uri)
                    isLooping = true
                    setWakeMode(this@AlarmService, PowerManager.PARTIAL_WAKE_LOCK)
                    prepare()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Could not prepare alarm sound", e)
                null
            }
        }
        player?.start()
        val pattern = VibrationEffect.createWaveform(longArrayOf(0, 800, 600), 0)
        if (Build.VERSION.SDK_INT >= 33) {
            vibrator().vibrate(pattern, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            vibrator().vibrate(
                pattern,
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build(),
            )
        }
    }

    /** Pauses sound and vibration so the microphone hears the user, not the alarm. */
    private fun silence() {
        player?.takeIf { it.isPlaying }?.pause()
        vibrator().cancel()
    }

    private fun forceAlarmVolume() {
        val am = getSystemService(AudioManager::class.java)
        // If the process died while ringing, the stream is still at max: keep the user's original level.
        val prefs = Prefs(this)
        savedAlarmVolume = runBlocking { prefs.savedAlarmVolume() } ?: am.getStreamVolume(AudioManager.STREAM_ALARM).also {
            runBlocking { prefs.setSavedAlarmVolume(it) }
        }
        am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
    }

    private fun stopRinging() {
        silence()
        player?.release()
        player = null
        savedAlarmVolume?.let {
            getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, it, 0)
        }
        savedAlarmVolume = null
        runBlocking { Prefs(this@AlarmService).setSavedAlarmVolume(null) }
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        micEnabled = false
        _ringing.value = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (_ringing.value) {
            player?.release()
            player = null
            wakeLock?.takeIf { it.isHeld }?.release()
        }
        super.onDestroy()
    }

    private fun vibrator() = getSystemService(VibratorManager::class.java).defaultVibrator

    companion object {
        private const val TAG = "AlarmService"
        private const val NOTIFICATION_ID = 42

        const val ACTION_RING = "com.wordalarm.action.RING"
        const val ACTION_ENABLE_MIC = "com.wordalarm.action.ENABLE_MIC"
        const val ACTION_PAUSE_SOUND = "com.wordalarm.action.PAUSE_SOUND"
        const val ACTION_RESUME_SOUND = "com.wordalarm.action.RESUME_SOUND"
        const val ACTION_STOP = "com.wordalarm.action.STOP"

        private val _ringing = MutableStateFlow(false)
        val ringing: StateFlow<Boolean> = _ringing

        fun send(context: Context, action: String) {
            context.startService(Intent(context, AlarmService::class.java).setAction(action))
        }
    }
}
