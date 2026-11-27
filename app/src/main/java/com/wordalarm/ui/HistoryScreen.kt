package com.wordalarm.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wordalarm.data.Badge
import com.wordalarm.data.Badges
import com.wordalarm.data.Session
import com.wordalarm.data.SessionDay
import com.wordalarm.data.SessionRepository
import com.wordalarm.data.SessionSummary
import com.wordalarm.data.Stats
import com.wordalarm.data.Streaks
import com.wordalarm.data.WeekStat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime

private data class History(
    val sessions: List<Session>,
    val streak: Int,
    val bestStreak: Int,
    val points: Int,
    val weeks: List<WeekStat>,
    val badges: List<Badge>,
)

@Composable
fun HistoryScreen(onBack: () -> Unit, onOpen: (LocalDate) -> Unit) {
    val context = LocalContext.current
    val playClip = rememberClipPlayer()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var reload by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val history by produceState<History?>(null, reload) {
        value = withContext(Dispatchers.IO) {
            val repo = SessionRepository(context)
            val sessions = repo.all()
            val today = SessionDay.of(LocalDateTime.now())
            val done = sessions.map { it.day }.toSet()
            val breaks = repo.breakDays()
            val best = Streaks.best(done, breaks)
            History(
                sessions = sessions,
                streak = Streaks.current(done, breaks, today),
                bestStreak = best,
                points = repo.totalPoints(),
                weeks = Stats.weekly(sessions.map { SessionSummary(it.day, it.total, it.base, it.fluency) }, today),
                badges = Badges.all(sessions.size, best, sessions.mapNotNull { it.base }.maxOrNull()),
            )
        }
    }

    ScreenScaffold(title = "Progress", onBack = onBack) {
        val h = history ?: run { Text("Loading…"); return@ScreenScaffold }
        Text("${h.points} points · ${h.sessions.size} words learned", style = MaterialTheme.typography.titleLarge)
        Text("Streak: ${h.streak} day(s) · best ${h.bestStreak}", style = MaterialTheme.typography.bodyLarge)

        Text("Weekly average score", style = MaterialTheme.typography.titleMedium)
        WeeklyChart(h.weeks)
        val fl = h.weeks.mapNotNull { it.avgFluency }
        if (fl.isNotEmpty()) Text("Average fluency (recent weeks): %.1f / 20".format(fl.takeLast(4).average()))

        if (h.sessions.size >= 2) {
            Text("First vs latest", style = MaterialTheme.typography.titleMedium)
            val first = h.sessions.last()
            val latest = h.sessions.first()
            Row {
                OutlinedButton(onClick = { playClip(first.clip) }, Modifier.weight(1f)) { Text("▶ First (${first.day})") }
                OutlinedButton(onClick = { playClip(latest.clip) }, Modifier.weight(1f)) { Text("▶ Latest (${latest.day})") }
            }
        }

        Text("Badges", style = MaterialTheme.typography.titleMedium)
        h.badges.forEach { b ->
            Text(
                (if (b.earned) "🏅 " else "○ ") + "${b.title}: ${b.detail}",
                color = if (b.earned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Text("Sessions", style = MaterialTheme.typography.titleMedium)
        if (h.sessions.isEmpty()) Text("No sessions yet.")
        h.sessions.forEach { s ->
            Text(
                "${s.day} · ${s.word} · " + (s.total?.let { "$it pts" } ?: "not scored yet"),
                Modifier.fillMaxWidth().clickable { onOpen(s.day) }.padding(vertical = 8.dp),
            )
            HorizontalDivider()
        }

        if (h.sessions.isNotEmpty() || h.points != 0) {
            ConfirmButton(
                label = "Delete all history",
                question = "Delete every session, score, recording, streak and badge? Words you've had stay used. This can't be undone.",
            ) {
                scope.launch {
                    withContext(Dispatchers.IO) { SessionRepository(context).clearHistory() }
                    reload++
                }
            }
        }
    }
}
