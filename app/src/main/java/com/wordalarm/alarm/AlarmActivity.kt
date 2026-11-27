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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.wordalarm.ui.AppTheme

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

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Say a sentence using", style = MaterialTheme.typography.titleMedium)
            Text(state.keyword.ifBlank { "…" }, fontSize = 40.sp, fontWeight = FontWeight.Bold)
            Text(state.meaning, style = MaterialTheme.typography.bodyLarge)
            Text(
                "At least 6 words, and the word (or a form of it) must be in the sentence.",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (state.recognizerStatus.isNotEmpty()) Text(state.recognizerStatus, style = MaterialTheme.typography.bodySmall)

            if (!state.noRecognizer) {
                when {
                    !micGranted -> Text("Microphone permission is missing. Open the app and finish setup.")
                    state.recording -> {
                        Text("Listening… %.0f s / %d s".format(state.recordSeconds, AlarmUiState.MAX_RECORD_SECONDS))
                        LinearProgressIndicator(progress = { state.level.coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
                        Button(onClick = onStop, Modifier.fillMaxWidth().height(64.dp)) { Text("Done speaking") }
                    }
                    state.transcribing -> {
                        Text("Checking your sentence…")
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    else -> Button(
                        onClick = onRecord,
                        modifier = Modifier.fillMaxWidth().height(64.dp),
                    ) { Text(if (state.failedAttempts == 0) "Tap and speak" else "Try again") }
                }
                Text("Failed spoken attempts: ${state.failedAttempts} / ${AlarmUiState.MAX_SPOKEN_ATTEMPTS}")
            }

            state.lastTranscript?.let { Text("Heard: \"$it\"", style = MaterialTheme.typography.bodyLarge) }
            state.lastMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            if (state.typingAllowed) {
                Spacer(Modifier.height(8.dp))
                Text("Type your sentence instead", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it; typedError = null },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                )
                Button(onClick = { typedError = onSubmitTyped(typed) }, Modifier.fillMaxWidth()) {
                    Text("Check sentence")
                }
                typedError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }

            Spacer(Modifier.height(24.dp))
            OutlinedButton(
                onClick = { showConfirm = true },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("Emergency dismiss") }
        }
    }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text("Emergency dismiss?") },
            text = { Text("This stops the alarm without the sentence, breaks your streak and costs ${com.wordalarm.data.Points.EMERGENCY_PENALTY} points.") },
            confirmButton = {
                TextButton(onClick = { showConfirm = false; onEmergency() }) { Text("Dismiss and break streak") }
            },
            dismissButton = { TextButton(onClick = { showConfirm = false }) { Text("Keep going") } },
        )
    }
}
