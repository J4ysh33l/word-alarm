package com.wordalarm.ui

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wordalarm.WordAlarmApp
import kotlinx.coroutines.delay

/**
 * Play/pause, a seekable timeline and elapsed/total time for one clip. While it plays, a media
 * session and notification put the same controls in Android's media panel and lock screen.
 */
@Composable
fun ClipPlayer(path: String, title: String) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val ctl = remember(path) { ClipController(context, path, title) }
    DisposableEffect(ctl) { onDispose { ctl.release() } }
    LaunchedEffect(ctl, ctl.playing) {
        while (ctl.playing) {
            ctl.tick()
            delay(200)
        }
    }
    var dragging by remember(path) { mutableStateOf<Float?>(null) }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FilledIconButton(onClick = { ctl.toggle() }, modifier = Modifier.size(52.dp)) {
            Icon(if (ctl.playing) AppIcons.Pause else Icons.Filled.PlayArrow, if (ctl.playing) "Pause" else "Play")
        }
        Column(Modifier.weight(1f)) {
            Slider(
                value = dragging ?: ctl.positionMs.toFloat(),
                onValueChange = { dragging = it },
                onValueChangeFinished = { dragging?.let { ctl.seekTo(it.toInt()) }; dragging = null },
                valueRange = 0f..ctl.durationMs.coerceAtLeast(1).toFloat(),
                enabled = ctl.durationMs > 0,
            )
            Row {
                Text(clock((dragging ?: ctl.positionMs.toFloat()) / 1000f), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                Text(clock(ctl.durationMs / 1000f), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
            }
        }
    }
    ctl.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.error) }
}

private class ClipController(private val context: Context, private val path: String, private val title: String) {
    var playing by mutableStateOf(false)
    var positionMs by mutableIntStateOf(0)
    var durationMs by mutableIntStateOf(0)
    var error by mutableStateOf<String?>(null)
    private var player: MediaPlayer? = null
    private var session: MediaSession? = null
    private val nm = context.getSystemService(NotificationManager::class.java)
    private val notificationId = 4200 + path.hashCode() % 100

    init {
        player = runCatching {
            MediaPlayer().apply {
                setDataSource(path)
                prepare()
                setOnCompletionListener { playing = false; positionMs = 0; seekTo(0); publish() }
            }
        }.onFailure { error = "Can't play this recording." }.getOrNull()
        durationMs = player?.duration ?: 0
    }

    fun toggle() = if (playing) pause() else play()

    fun play() {
        val p = player ?: return
        p.start()
        playing = true
        publish()
    }

    fun pause() {
        player?.pause()
        playing = false
        tick()
        publish()
    }

    fun seekTo(ms: Int) {
        player?.seekTo(ms)
        positionMs = ms
        publish()
    }

    fun tick() {
        positionMs = player?.currentPosition ?: 0
    }

    /** Pushes state to the media session and its notification (Android's media controls). */
    @SuppressLint("MissingPermission")
    private fun publish() {
        val s = session ?: MediaSession(context, "WordAlarmClip").also {
            it.setCallback(object : MediaSession.Callback() {
                override fun onPlay() = play()
                override fun onPause() = pause()
                override fun onSeekTo(pos: Long) = seekTo(pos.toInt())
                override fun onStop() = pause()
            })
            it.setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, "Word Alarm")
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs.toLong())
                    .build(),
            )
            it.isActive = true
            session = it
        }
        s.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP,
                )
                .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, positionMs.toLong(), 1f)
                .build(),
        )
        // Without notification permission this is a no-op; the in-app controls still work.
        runCatching {
            nm.notify(
                notificationId,
                Notification.Builder(context, WordAlarmApp.PLAYBACK_CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_media_play)
                    .setContentTitle(title)
                    .setContentText("Word Alarm")
                    .setOngoing(playing)
                    .setStyle(Notification.MediaStyle().setMediaSession(s.sessionToken))
                    .build(),
            )
        }
    }

    fun release() {
        player?.release()
        player = null
        session?.release()
        session = null
        nm.cancel(notificationId)
    }
}
