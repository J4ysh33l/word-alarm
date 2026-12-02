package com.wordalarm.evening

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.wordalarm.ui.ClipPlayer
import com.wordalarm.ui.Group
import com.wordalarm.ui.LevelWave
import com.wordalarm.ui.Notice
import com.wordalarm.ui.PlayButton
import com.wordalarm.ui.RecordButton
import com.wordalarm.ui.ScreenScaffold
import com.wordalarm.ui.SectionTitle
import com.wordalarm.ui.WordDetails
import com.wordalarm.ui.WordHero
import com.wordalarm.ui.clock
import com.wordalarm.ui.rememberAudioPlayer
import com.wordalarm.ui.timeLeft
import java.time.LocalDate

@Composable
fun EveningScreen(onBack: () -> Unit, onResult: (LocalDate) -> Unit, vm: EveningViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    val context = LocalContext.current
    val player = rememberAudioPlayer()
    var permTick by remember { mutableIntStateOf(0) }
    val micGranted = remember(permTick) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permTick++ }
    LaunchedEffect(state.savedDay) { state.savedDay?.let { vm.resultShown(); onResult(it) } }
    val c = MaterialTheme.colorScheme

    ScreenScaffold(title = "Tonight's session", onBack = onBack) {
        val plan = state.plan
        when {
            state.loadError != null -> Notice("Couldn't load today's word: ${state.loadError}")
            plan == null -> Text("Loading…", color = c.onSurfaceVariant)
            else -> {
                Text(timeLeft(plan.day), style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
                WordHero(plan.word, player)

                if (state.alreadyDone) {
                    Group {
                        Text("You've already recorded tonight's clip.", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (state.practiceLeft > 0) "Practice again below: ${state.practiceLeft} left today. Gemini gives feedback; points and streak don't change."
                            else "No practice attempts left today.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.onSurfaceVariant,
                        )
                        Button(onClick = { onResult(plan.day) }, Modifier.fillMaxWidth()) { Text("See results") }
                    }
                    if (state.practiceLeft <= 0 && state.draftPath == null) {
                        WordDetails(plan.word, player)
                        return@ScreenScaffold
                    }
                }

                val canAdd = !state.alreadyDone && !state.recording && !state.noMoreReviews && plan.reviews.size < com.wordalarm.data.Review.MAX_REVIEWS
                if (plan.reviews.isNotEmpty() || canAdd) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle("Also use", Modifier.weight(1f))
                        if (canAdd) androidx.compose.material3.TextButton(onClick = vm::addReview, Modifier.padding(top = 16.dp)) {
                            androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Add, null, Modifier.size(18.dp))
                            Text("Revision word", Modifier.padding(start = 6.dp))
                        }
                    }
                    Group(spacing = 16.dp) {
                        if (plan.reviews.isEmpty()) {
                            Text(
                                "No review words tonight for a tier ${plan.word.tier} word. Add a past word with + for 5 × its tier points if you use it.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = c.onSurfaceVariant,
                            )
                        }
                        plan.reviews.forEach { r ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(r.word, style = MaterialTheme.typography.titleLarge)
                                    Text("${r.pos} · ${r.meaning}", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                                }
                                PlayButton({ player.toggleWord(r) }, "Play ${r.word}", size = 44.dp, playing = player.playing == player.wordKey(r))
                            }
                        }
                    }
                }

                // The recorder.
                Group(color = c.surfaceContainer, padding = 24.dp, spacing = 16.dp) {
                    Text(
                        "Speak for up to two minutes using " + (if (plan.reviews.isEmpty()) "the word" else "all the words") +
                            ". Tell a story, describe your day, argue a point. Tap stop when you're done.",
                        Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        "${clock(state.seconds)} / ${clock(EveningUiState.MAX_SECONDS.toFloat())}",
                        Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.displayMedium,
                        color = if (state.recording) c.onSurface else c.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    LevelWave(state.level, state.recording)
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        when {
                            !micGranted -> Button(onClick = { askMic.launch(Manifest.permission.RECORD_AUDIO) }, Modifier.height(56.dp)) {
                                Text("Allow microphone")
                            }
                            state.saving && state.alreadyDone -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                CircularProgressIndicator(Modifier.size(28.dp))
                                Text("Scoring your practice with Gemini… up to a minute.", style = MaterialTheme.typography.bodyLarge)
                            }
                            state.saving -> SaveProgress(state.saveStep, state.savedSeconds)
                            state.draftPath != null -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                ClipPlayer(state.draftPath!!, "Tonight's clip (not sent)")
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    OutlinedButton(onClick = vm::record, Modifier.weight(1f).height(56.dp)) { Text("Record again") }
                                    Button(onClick = vm::send, Modifier.weight(1f).height(56.dp)) { Text("Send") }
                                }
                            }
                            else -> {
                                RecordButton(
                                    recording = state.recording,
                                    level = state.level,
                                    onClick = if (state.recording) vm::stop else vm::record,
                                    label = if (state.recording) "Finish recording" else "Start recording",
                                )
                                Text(
                                    when {
                                        !state.recording -> "Tap to start"
                                        state.seconds < EveningUiState.MIN_SECONDS -> "Keep going: at least ${EveningUiState.MIN_SECONDS} s"
                                        else -> "Tap to finish"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = c.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                state.message?.let { Notice(it) }

                SectionTitle("About the word")
                WordDetails(plan.word, player)
            }
        }
    }
}



/** Checklist of the save steps with a bar and a rough time estimate. */
@Composable
private fun SaveProgress(step: Int, clipSeconds: Float) {
    val c = MaterialTheme.colorScheme
    val steps = EveningUiState.SAVE_STEPS
    // Rough guess, not measured: about 1 s per 20 s of clip, plus encoding.
    val estimate = (clipSeconds / 20f + 1.5f).toInt().coerceAtLeast(2)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LinearProgressIndicator(
            progress = { (step + 0.5f) / steps.size },
            modifier = Modifier.fillMaxWidth().height(8.dp),
            strokeCap = androidx.compose.ui.graphics.StrokeCap.Round,
        )
        steps.forEachIndexed { i, label ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    i < step -> Icon(Icons.Filled.CheckCircle, "Done", tint = c.primary)
                    i == step -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    else -> Icon(Icons.Filled.CheckCircle, null, tint = c.outlineVariant)
                }
                Text(label, style = MaterialTheme.typography.bodyLarge, color = if (i <= step) c.onSurface else c.onSurfaceVariant)
            }
        }
        Text(
            "About $estimate s. Your results open when it's done; scoring by Gemini follows online.",
            style = MaterialTheme.typography.bodySmall,
            color = c.onSurfaceVariant,
        )
    }
}
