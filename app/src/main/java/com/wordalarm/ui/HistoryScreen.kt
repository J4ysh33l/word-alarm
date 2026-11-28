package com.wordalarm.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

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
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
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
    val c = MaterialTheme.colorScheme

    ScreenScaffold(title = "Progress", onBack = onBack) {
        val h = history ?: run { Text("Loading…", color = c.onSurfaceVariant); return@ScreenScaffold }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Stat("${h.points}", "points", c.primaryContainer, c.onPrimaryContainer, Modifier.weight(1f))
            Stat("${h.sessions.size}", "words learned", c.secondaryContainer, c.onSecondaryContainer, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Stat("${h.streak}", "day streak", c.tertiaryContainer, c.onTertiaryContainer, Modifier.weight(1f))
            Stat("${h.bestStreak}", "best streak", c.surfaceContainerHigh, c.onSurface, Modifier.weight(1f))
        }

        SectionTitle("Weekly average score")
        Group {
            WeeklyChart(h.weeks)
            val fl = h.weeks.mapNotNull { it.avgFluency }
            if (fl.isNotEmpty()) {
                Text(
                    "Average fluency, last 4 weeks: %.1f / 20".format(fl.takeLast(4).average()),
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.onSurfaceVariant,
                )
            }
        }

        SpeakerProfileSection(h.sessions)
        CoachReportSection()

        if (h.sessions.size >= 2) {
            SectionTitle("Hear the difference")
            val first = h.sessions.last()
            val latest = h.sessions.first()
            Group {
                listOf("First" to first, "Latest" to latest).forEach { (label, s) ->
                    Text(
                        "$label · ${s.word} · ${s.day.format(DateTimeFormatter.ofPattern("d MMM"))}",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (java.io.File(s.clip).exists()) ClipPlayer(s.clip, "$label clip · ${s.word}")
                    else Text("Recording deleted.", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                }
            }
        }

        SectionTitle("Badges")
        // Two per row; the page already scrolls, so no lazy grid.
        h.badges.chunked(2).forEach { pair ->
            Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { b -> BadgeTile(b, Modifier.weight(1f).fillMaxHeight()) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        SectionTitle("Sessions")
        if (h.sessions.isEmpty()) {
            Group { Text("No sessions yet. Record tonight's clip to start.", color = c.onSurfaceVariant) }
        } else {
            Group(spacing = 0.dp, padding = 0.dp) {
                h.sessions.forEachIndexed { i, s ->
                    if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = c.outlineVariant)
                    SessionRow(s) { onOpen(s.day) }
                }
            }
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

@Composable
private fun Stat(value: String, label: String, container: androidx.compose.ui.graphics.Color, content: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.large, color = container, contentColor = content) {
        Column(Modifier.padding(20.dp)) {
            Text(value, style = MaterialTheme.typography.displaySmall, maxLines = 1)
            Text(label, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun BadgeTile(b: Badge, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Surface(modifier, shape = MaterialTheme.shapes.large, color = if (b.earned) c.tertiaryContainer else c.surfaceContainerLow) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                if (b.earned) Icons.Filled.Star else Icons.Filled.Lock,
                if (b.earned) "Earned" else "Locked",
                Modifier.size(28.dp),
                tint = if (b.earned) c.onTertiaryContainer else c.outline,
            )
            Text(b.title, style = MaterialTheme.typography.titleMedium, color = if (b.earned) c.onTertiaryContainer else c.onSurfaceVariant)
            Text(b.detail, style = MaterialTheme.typography.bodySmall, color = if (b.earned) c.onTertiaryContainer else c.onSurfaceVariant)
        }
    }
}

@Composable
private fun SessionRow(s: Session, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(s.word, style = MaterialTheme.typography.titleMedium)
            Text(s.day.format(DateTimeFormatter.ofPattern("EEE d MMM")) + " · tier ${s.tier}", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        }
        Text(
            s.total?.let { "$it" } ?: "pending",
            style = if (s.total != null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyMedium,
            color = if (s.total != null) c.primary else c.onSurfaceVariant,
        )
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.padding(start = 8.dp), tint = c.onSurfaceVariant)
    }
}
