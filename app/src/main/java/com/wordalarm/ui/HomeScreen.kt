package com.wordalarm.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import kotlinx.coroutines.delay
import com.wordalarm.data.WordRepository
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wordalarm.Screen
import com.wordalarm.alarm.AlarmScheduler
import com.wordalarm.data.AlarmReview
import com.wordalarm.data.Session
import com.wordalarm.data.SessionDay
import com.wordalarm.data.SessionRepository
import com.wordalarm.data.Word
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Date

private data class HomeData(val day: LocalDate, val word: Word, val session: Session?, val alarm: AlarmReview?, val streak: Int, val points: Int)

@Composable
fun HomeScreen(onNavigate: (Screen) -> Unit, onOpenResult: (LocalDate) -> Unit) {
    val context = LocalContext.current
    val perms = rememberPermissionStatus() // also refreshes this screen on resume
    val player = rememberAudioPlayer()
    val data by produceState<Result<HomeData>?>(null, perms) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val repo = SessionRepository(context)
                val day = SessionDay.of(LocalDateTime.now())
                HomeData(day, repo.plan(day).word, repo.get(day), repo.alarmReview(day), repo.streak(day), repo.totalPoints())
            }
        }
    }
    val c = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    var fieldBounds by remember { mutableStateOf(Rect.Zero) }

    ScreenScaffold(
        title = "Word Alarm",
        onBack = null,
        compact = true,
        // Any touch outside the search field drops its focus, which hides the keyboard.
        // The scaffold fills the window, so its local positions are window positions.
        modifier = Modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (!fieldBounds.contains(down.position)) focus.clearFocus()
            }
        },
        actions = {
            IconButton(onClick = { onNavigate(Screen.HISTORY) }) { Icon(AppIcons.Chart, "Progress and history") }
            IconButton(onClick = { onNavigate(Screen.SETTINGS) }) { Icon(Icons.Filled.Settings, "Settings and schedule") }
        },
    ) {
        var query by rememberSaveable { mutableStateOf("") }
        var picked by rememberSaveable { mutableStateOf<String?>(null) }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it; picked = null },
            modifier = Modifier.fillMaxWidth().onGloballyPositioned { fieldBounds = it.boundsInWindow() },
            placeholder = { Text("Search words, tenses and forms") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = if (query.isEmpty()) null else {
                { IconButton(onClick = { query = ""; picked = null }) { Icon(Icons.Filled.Close, "Clear search") } }
            },
            singleLine = true,
            shape = MaterialTheme.shapes.extraLarge,
        )
        if (query.isNotBlank()) {
            SearchResults(query.trim(), picked, onPick = { picked = it }, player)
            return@ScreenScaffold
        }

        if (!perms.allOk) {
            Notice("Setup isn't finished, so the alarm may not ring.") {
                TextButton(onClick = { onNavigate(Screen.ONBOARDING) }) { Text("Fix") }
            }
        }

        val d = data?.getOrNull()
        when {
            data == null -> Text("Loading today's word…", color = c.onSurfaceVariant)
            d == null -> Notice("Couldn't load the word list: ${data?.exceptionOrNull()?.message}")
            else -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill(if (d.streak > 0) "${d.streak}-day streak" else "No streak yet", c.tertiaryContainer, c.onTertiaryContainer)
                    Pill("${d.points} points", c.surfaceContainerHigh, c.onSurface, Icons.Filled.Star)
                }
                WordHero(d.word, player)
                d.alarm?.let { AlarmReviewCard(it) }

                if (d.session == null) {
                    Button(
                        onClick = { onNavigate(Screen.EVENING) },
                        modifier = Modifier.fillMaxWidth().height(72.dp),
                        shape = MaterialTheme.shapes.extraLarge,
                    ) {
                        Icon(AppIcons.Mic, null)
                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            Text("Record tonight's clip", style = MaterialTheme.typography.titleMedium)
                            Text(timeLeft(d.day), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else {
                    FilledTonalButton(
                        onClick = { onOpenResult(d.day) },
                        modifier = Modifier.fillMaxWidth().height(72.dp),
                        shape = MaterialTheme.shapes.extraLarge,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                d.session.total?.let { "Done tonight: $it points" } ?: "Done tonight. Scoring…",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text("See your results and feedback", style = MaterialTheme.typography.bodySmall)
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                    }
                }
            }
        }

        val next = AlarmScheduler.nextScheduled(context)
        LinkRow(
            icon = AppIcons.Alarm,
            title = next?.let { DateFormat.getDateTimeInstance(DateFormat.FULL, DateFormat.SHORT).format(Date(it)) }
                ?: "No alarm set",
            detail = when {
                next == null -> "Turn on alarm days in Settings."
                d != null -> "Say a sentence with “${d.word.word}” to stop it. Gemini reviews it later."
                else -> "Next alarm"
            },
            onClick = { onNavigate(Screen.SETTINGS) },
        )

        d?.let { WordDetails(it.word, player) }
    }
}

/** A tappable row inside a tonal block: icon, two lines, chevron. */
@Composable
fun LinkRow(icon: ImageVector, title: String, detail: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = c.surfaceContainerLow) {
        Row(
            Modifier.clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Surface(shape = MaterialTheme.shapes.small, color = c.secondaryContainer, contentColor = c.onSecondaryContainer) {
                Icon(icon, null, Modifier.padding(10.dp).size(24.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = c.onSurfaceVariant)
        }
    }
}

/** "Due by 2 a.m. · 3 h 12 min left" for the session [day]. */
fun timeLeft(day: LocalDate): String {
    val left = Duration.between(LocalDateTime.now(), day.plusDays(1).atTime(SessionDay.DEADLINE_HOUR, 0))
    if (left.isNegative) return "Deadline passed"
    val h = left.toHours()
    val m = left.toMinutesPart()
    return "Due by 2 a.m. · " + (if (h > 0) "$h h $m min left" else "$m min left")
}

/** This morning's alarm sentence: Gemini's score, points and feedback, or that it's still waiting. */
@Composable
private fun AlarmReviewCard(r: AlarmReview) {
    val c = MaterialTheme.colorScheme
    Group(spacing = 6.dp) {
        Text("This morning's sentence · ${r.word}", style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
        when {
            r.scored -> {
                Text(
                    "${r.score} / ${com.wordalarm.gemini.AlarmScoring.MAX} × tier ${r.tier} = ${r.total} points",
                    style = MaterialTheme.typography.titleMedium,
                )
                r.transcript?.takeIf { it.isNotBlank() }?.let { Text("“$it”", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) }
                r.feedback?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
            r.error != null -> Text("Review failed: ${r.error}. It retries when you're online.", style = MaterialTheme.typography.bodyMedium, color = c.error)
            else -> Text("Waiting for Gemini to review it (needs internet).", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Search results for [query], or the full card of the [picked] word. */
@Composable
private fun SearchResults(query: String, picked: String?, onPick: (String?) -> Unit, player: AudioPlayer) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val results by produceState<List<Word>?>(null, query) {
        delay(150) // search once typing pauses
        value = withContext(Dispatchers.IO) { runCatching { WordRepository(context).search(query) }.getOrDefault(emptyList()) }
    }
    val list = results
    val word = picked?.let { p -> list?.firstOrNull { it.word == p } }
    when {
        word != null -> {
            TextButton(onClick = { onPick(null) }) { Text("Back to results") }
            WordHero(word, player)
            WordDetails(word, player)
        }
        list == null -> Text("Searching…", color = c.onSurfaceVariant)
        list.isEmpty() -> Text("No word in the list matches “$query”.", color = c.onSurfaceVariant)
        else -> Group(spacing = 0.dp, padding = 8.dp) {
            list.forEach { w ->
                val q = query.lowercase()
                // Matched through a tense or family word rather than the headword: say which.
                val via = if (w.word.startsWith(q)) null else (w.forms + w.family.map { it.form }).firstOrNull { it.lowercase().startsWith(q) }
                Column(
                    Modifier.fillMaxWidth().clickable { onPick(w.word) }.padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(w.word, style = MaterialTheme.typography.titleMedium)
                    Text(
                        listOfNotNull(w.pos, "tier ${w.tier}", via?.let { "from “$it”" }).joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium,
                        color = c.primary,
                    )
                    Text(w.meaning, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
