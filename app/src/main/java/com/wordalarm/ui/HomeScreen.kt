package com.wordalarm.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wordalarm.Screen
import com.wordalarm.alarm.AlarmScheduler
import com.wordalarm.data.Session
import com.wordalarm.data.SessionDay
import com.wordalarm.data.SessionRepository
import com.wordalarm.data.Word
import com.wordalarm.evening.WordCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Date

private data class HomeData(val day: LocalDate, val word: Word, val session: Session?, val streak: Int, val points: Int)

@Composable
fun HomeScreen(onNavigate: (Screen) -> Unit, onOpenResult: (LocalDate) -> Unit) {
    val context = LocalContext.current
    val perms = rememberPermissionStatus() // also refreshes this screen on resume
    val play = rememberWordPlayer()
    val data by produceState<Result<HomeData>?>(null, perms) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val repo = SessionRepository(context)
                val day = SessionDay.of(LocalDateTime.now())
                HomeData(day, repo.plan(day).word, repo.get(day), repo.streak(day), repo.totalPoints())
            }
        }
    }

    ScreenScaffold(title = "Word Alarm", onBack = null) {
        val d = data?.getOrNull()
        when {
            data == null -> Text("Loading today's word…")
            d == null -> Text("Couldn't load the word list: ${data?.exceptionOrNull()?.message}", color = MaterialTheme.colorScheme.error)
            else -> {
                Text("Streak ${d.streak} · ${d.points} points", style = MaterialTheme.typography.titleMedium)
                Text("Today's word", style = MaterialTheme.typography.labelLarge)
                WordCard(d.word, onPlay = { play(d.word) })
                if (d.session == null) {
                    Button(onClick = { onNavigate(Screen.EVENING) }, Modifier.fillMaxWidth().height(56.dp)) {
                        Text("Start evening session (due 2 a.m.)")
                    }
                } else {
                    Text(
                        d.session.total?.let { "Done today: $it points." } ?: "Done today. Waiting for the score.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    OutlinedButton(onClick = { onOpenResult(d.day) }, Modifier.fillMaxWidth()) { Text("See today's results") }
                }
                Text("Tomorrow's alarm will ask for a sentence using this word.", style = MaterialTheme.typography.bodySmall)
            }
        }

        val next = AlarmScheduler.nextScheduled(context)
        Text(
            next?.let { "Next alarm: " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it)) }
                ?: "No alarm set. Turn on days in Settings.",
        )
        if (!perms.allOk) {
            Text("Setup incomplete: some permissions are missing.", color = MaterialTheme.colorScheme.error)
        }

        Button(onClick = { onNavigate(Screen.HISTORY) }, Modifier.fillMaxWidth()) { Text("Progress & history") }
        Button(onClick = { onNavigate(Screen.SETTINGS) }, Modifier.fillMaxWidth()) { Text("Settings & schedule") }
        Button(onClick = { onNavigate(Screen.ONBOARDING) }, Modifier.fillMaxWidth()) { Text("Setup & permissions") }
    }
}
