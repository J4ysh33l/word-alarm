package com.wordalarm.evening

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.wordalarm.data.Word
import com.wordalarm.ui.ScreenScaffold
import com.wordalarm.ui.rememberWordPlayer
import java.time.LocalDate

@Composable
fun EveningScreen(onBack: () -> Unit, onResult: (LocalDate) -> Unit, vm: EveningViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    val context = LocalContext.current
    val play = rememberWordPlayer()
    var permTick by remember { mutableIntStateOf(0) }
    val micGranted = remember(permTick) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permTick++ }
    LaunchedEffect(state.savedDay) { state.savedDay?.let(onResult) }

    ScreenScaffold(title = "Evening session", onBack = onBack) {
        val plan = state.plan
        when {
            state.loadError != null -> Text("Couldn't load today's word: ${state.loadError}", color = MaterialTheme.colorScheme.error)
            plan == null -> Text("Loading…")
            else -> {
                Text("${plan.day} · due by 2:00 a.m.", style = MaterialTheme.typography.labelLarge)
                WordCard(plan.word, onPlay = { play(plan.word) })
                if (plan.reviews.isNotEmpty()) {
                    Text("Also use these review words", style = MaterialTheme.typography.titleMedium)
                    plan.reviews.forEach { r ->
                        Text("${r.word} (${r.pos}): ${r.meaning}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (state.alreadyDone) {
                    Text("You've already recorded today's clip.", style = MaterialTheme.typography.titleMedium)
                    Button(onClick = { onResult(plan.day) }, Modifier.fillMaxWidth()) { Text("See results") }
                    return@ScreenScaffold
                }
                Text(
                    "Speak for up to a minute using the keyword" + (if (plan.reviews.isEmpty()) "." else "s above.") +
                        " Talk naturally: tell a story, describe your day, argue a point.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                when {
                    !micGranted -> Button(onClick = { askMic.launch(Manifest.permission.RECORD_AUDIO) }, Modifier.fillMaxWidth()) {
                        Text("Allow microphone")
                    }
                    state.recording -> {
                        Text("Recording… %.0f / %d s".format(state.seconds, EveningUiState.MAX_SECONDS))
                        LinearProgressIndicator(progress = { state.seconds / EveningUiState.MAX_SECONDS }, Modifier.fillMaxWidth())
                        LinearProgressIndicator(progress = { state.level.coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
                        Button(onClick = vm::stop, Modifier.fillMaxWidth().height(64.dp)) { Text("Finish") }
                    }
                    state.saving -> {
                        Text("Saving and analysing pitch…")
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    else -> Button(onClick = vm::record, Modifier.fillMaxWidth().height(64.dp)) { Text("Start recording") }
                }
                state.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
fun WordCard(w: Word, onPlay: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Tier ${w.tier}", style = MaterialTheme.typography.labelLarge)
            Text(w.word, style = MaterialTheme.typography.headlineMedium)
            Text(listOfNotNull(w.pos, w.ipa).joinToString("  "), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = onPlay) { Text("▶ Play pronunciation") }
            Text(w.meaning, style = MaterialTheme.typography.bodyLarge)
            Text("“${w.example}”", style = MaterialTheme.typography.bodyMedium)
            Text("Synonyms: " + w.synonyms.joinToString(), style = MaterialTheme.typography.bodyMedium)
            if (w.forms.isNotEmpty()) Text("Forms: " + w.forms.joinToString(), style = MaterialTheme.typography.bodyMedium)
            Text("Origin: " + w.etymology, style = MaterialTheme.typography.bodySmall)
        }
    }
}

