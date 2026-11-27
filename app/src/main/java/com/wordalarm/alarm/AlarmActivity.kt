package com.wordalarm.alarm

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.wordalarm.ui.AppTheme
import com.wordalarm.ui.Group
import com.wordalarm.ui.LevelWave
import com.wordalarm.ui.Notice
import com.wordalarm.ui.RecordButton
import com.wordalarm.ui.SectionTitle
import java.text.DateFormat
import java.util.Date

/**
 * Lock-screen alarm UI. It closes only when the sentence check passes, the
 * typed fallback passes, or the user confirms an emergency dismiss.
 */
class AlarmActivity : ComponentActivity() {
    private val vm: AlarmViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // Back does nothing while ringing.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = Unit
        })

        setContent {
            AppTheme {
                val state by vm.state.collectAsState()
                LaunchedEffect(state.done) { if (state.done) finish() }
                AlarmScreen(
                    state = state,
                    micGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                        PackageManager.PERMISSION_GRANTED,
                    onRecord = vm::startRecording,
                    onStop = vm::stopRecording,
                    onSubmitTyped = vm::submitTyped,
                    onEmergency = vm::emergencyDismiss,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!AlarmService.ringing.value) {
            finish()
            return
        }
        // We are visible now, so the service may add the microphone type.
        AlarmService.send(this, AlarmService.ACTION_ENABLE_MIC)
    }

    companion object {
        fun intent(context: Context) = Intent(context, AlarmActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
    }
}

@Composable
private fun AlarmScreen(
    state: AlarmUiState,
    micGranted: Boolean,
    onRecord: () -> Unit,
    onStop: () -> Unit,
    onSubmitTyped: (String) -> String?,
    onEmergency: () -> Unit,
) {
    var showConfirm by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    var typedError by remember { mutableStateOf<String?>(null) }
    val c = MaterialTheme.colorScheme

    Surface(Modifier.fillMaxSize(), color = c.surface) {
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                DateFormat.getTimeInstance(DateFormat.SHORT).format(Date()),
                style = MaterialTheme.typography.displayMedium,
                color = c.onSurfaceVariant,
            )
            Group(color = c.tertiaryContainer, padding = 24.dp, spacing = 8.dp) {
                Text("Say a sentence using", style = MaterialTheme.typography.titleMedium, color = c.onTertiaryContainer)
                BasicText(
                    state.keyword.ifBlank { "…" },
                    style = MaterialTheme.typography.displayLarge.copy(color = c.onTertiaryContainer),
                    maxLines = 1,
                    autoSize = TextAutoSize.StepBased(minFontSize = 28.sp, maxFontSize = 64.sp),
                )
                Text(state.meaning, style = MaterialTheme.typography.bodyLarge, color = c.onTertiaryContainer)
                Text(
                    "At least 6 words, with the word or one of its forms.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.onTertiaryContainer,
                )
            }
            if (state.recognizerStatus.isNotEmpty()) {
                Text(state.recognizerStatus, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            }

            if (!state.noRecognizer) {
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when {
                        !micGranted -> Notice("Microphone permission is missing. Open the app and finish setup.")
                        state.transcribing -> {
                            Text("Checking your sentence…", style = MaterialTheme.typography.titleMedium)
                            LinearProgressIndicator(Modifier.fillMaxWidth().height(6.dp))
                        }
                        else -> {
                            LevelWave(state.level, state.recording)
                            RecordButton(
                                recording = state.recording,
                                level = state.level,
                                onClick = if (state.recording) onStop else onRecord,
                                label = if (state.recording) "Done speaking" else "Speak",
                                size = 120.dp,
                            )
                            Text(
                                when {
                                    state.recording -> "Listening… %.0f / %d s. Tap when done."
                                        .format(state.recordSeconds, AlarmUiState.MAX_RECORD_SECONDS)
                                    state.failedAttempts == 0 -> "Tap and speak"
                                    else -> "Tap to try again"
                                },
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                    }
                    // One dot per allowed spoken attempt; filled = used.
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        repeat(AlarmUiState.MAX_SPOKEN_ATTEMPTS) { i ->
                            Box(Modifier.size(10.dp).background(if (i < state.failedAttempts) c.error else c.outlineVariant, CircleShape))
                        }
                        Text(
                            "${state.failedAttempts} of ${AlarmUiState.MAX_SPOKEN_ATTEMPTS} tries used",
                            style = MaterialTheme.typography.labelLarge,
                            color = c.onSurfaceVariant,
                        )
                    }
                }
            }

            state.lastTranscript?.let {
                Group {
                    Text("Heard", style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
                    Text("“$it”", style = MaterialTheme.typography.titleMedium)
                }
            }
            state.lastMessage?.let { Notice(it) }

            if (state.typingAllowed) {
                SectionTitle("Type your sentence instead")
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it; typedError = null },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    shape = MaterialTheme.shapes.medium,
                )
                Button(onClick = { typedError = onSubmitTyped(typed) }, Modifier.fillMaxWidth().height(56.dp)) {
                    Text("Check sentence")
                }
                typedError?.let { Notice(it) }
            }

            Spacer(Modifier.height(24.dp))
            TextButton(
                onClick = { showConfirm = true },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = c.error),
            ) { Text("Emergency dismiss") }
        }
    }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            icon = { Icon(Icons.Filled.Warning, null) },
            title = { Text("Emergency dismiss?") },
            text = { Text("This stops the alarm without the sentence, breaks your streak and costs ${com.wordalarm.data.Points.EMERGENCY_PENALTY} points.") },
            confirmButton = {
                TextButton(onClick = { showConfirm = false; onEmergency() }) { Text("Dismiss and break streak") }
            },
            dismissButton = { TextButton(onClick = { showConfirm = false }) { Text("Keep going") } },
        )
    }
}
