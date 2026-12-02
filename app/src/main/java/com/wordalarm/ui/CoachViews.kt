package com.wordalarm.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.wordalarm.data.Profile
import com.wordalarm.data.ProfileSummary
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import com.wordalarm.data.Session
import com.wordalarm.data.SessionDay
import com.wordalarm.evening.CoachReports
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** This week's measured speaking habits next to last week's, each placed on a coach's tier scale. */
@Composable
fun SpeakerProfileSection(sessions: List<Session>) {
    val today = SessionDay.of(LocalDateTime.now())
    val scored = sessions.filter { it.scored }
    val now = Profile.summary(scored.filter { it.day.isAfter(today.minusDays(7)) }.mapNotNull(Profile::of))
    val before = Profile.summary(scored.filter { it.day.isAfter(today.minusDays(14)) && !it.day.isAfter(today.minusDays(7)) }.mapNotNull(Profile::of))
    var help by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        SectionTitle("Speaker profile · last 7 days", Modifier.weight(1f))
        IconButton(onClick = { help = true }, Modifier.padding(top = 16.dp)) { Icon(AppIcons.Help, "What these mean") }
    }
    if (help) ProfileHelp(now) { help = false }
    if (now == null) {
        Group { Text("Appears once a clip from the last 7 days is scored.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        return
    }
    Group(spacing = 14.dp) {
        Metric("Pace", "%.0f wpm".format(now.wpm), before?.let { "%.0f".format(it.wpm) }, Scales.PACE.of(now.wpm))
        Metric("Fillers", "%.1f / min".format(now.fillersPerMin), before?.let { "%.1f".format(it.fillersPerMin) }, Scales.FILLERS.of(now.fillersPerMin))
        Metric("Pitch range", "%.1f st".format(now.pitchRangeSemitones), before?.let { "%.1f".format(it.pitchRangeSemitones) }, Scales.PITCH.of(now.pitchRangeSemitones))
        Metric("Speaking time", "%.0f%%".format(now.voicedShare * 100), before?.let { "%.0f%%".format(it.voicedShare * 100) }, Scales.VOICED.of(now.voicedShare))
        now.fluency?.let { Metric("Fluency", "%.1f / 20".format(it), before?.fluency?.let { b -> "%.1f".format(b) }, Scales.FLUENCY.of(Math.round(it).toInt())) }
        now.confidence?.let { Metric("Confidence", "%.1f / 10".format(it), before?.confidence?.let { b -> "%.1f".format(b) }, Scales.CONFIDENCE.of(Math.round(it).toInt())) }
        Text(
            "${now.sessions} scored clip(s). Updated after every scored clip, averaging the last 7 days. Tap ? for what each means.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Metric(label: String, value: String, previous: String?, band: ScoreBand) {
    val c = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            Surface(shape = CircleShape, color = band.color().copy(alpha = 0.22f), contentColor = c.onSurface) {
                Text(band.label, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(value, style = MaterialTheme.typography.titleLarge)
            previous?.let { Text("last week $it", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant) }
        }
    }
}

/** What each attribute means, its tier table, and the tier this week's value falls in (highlighted). */
@Composable
private fun ProfileHelp(now: ProfileSummary?, onDismiss: () -> Unit) {
    val c = MaterialTheme.colorScheme
    @Composable
    fun Table(name: String, means: String, rows: List<String>, current: ScoreBand?, value: String?) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(name + (value?.let { " · you: $it" } ?: ""), style = MaterialTheme.typography.titleSmall, color = c.primary)
            Text(means, style = MaterialTheme.typography.bodyMedium)
            ScoreBand.entries.reversed().forEach { b ->
                val mine = b == current
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(10.dp).background(b.color(), CircleShape))
                    Text(
                        "${b.label}: ${rows[b.ordinal]}" + if (mine) "  ← you" else "",
                        style = if (mine) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodySmall,
                        color = if (mine) c.onSurface else c.onSurfaceVariant,
                    )
                }
            }
        }
    }
    fun part(scale: PartScale) = ScoreBand.entries.map { "${scale.range(it)} · ${scale.meanings[it.ordinal]}" }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("Your speaker profile") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Text(
                    "Measured on your phone from each scored clip and averaged over the last 7 days. " +
                        "It updates after every scored clip; \"last week\" is the 7 days before that.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                listOf(
                    Scales.PACE to now?.wpm?.let { it to "%.0f wpm".format(it) },
                    Scales.FILLERS to now?.fillersPerMin?.let { it to "%.1f / min".format(it) },
                    Scales.PITCH to now?.pitchRangeSemitones?.let { it to "%.1f st".format(it) },
                    Scales.VOICED to now?.voicedShare?.let { it to "%.0f%%".format(it * 100) },
                ).forEach { (h, v) -> Table(h.name, h.means, h.rows, v?.let { h.of(it.first) }, v?.second) }
                Table(
                    "Fluency", "Gemini's score out of 20 for pace, pauses, fillers, keyword pronunciation and intonation.",
                    part(Scales.FLUENCY), now?.fluency?.let { Scales.FLUENCY.of(Math.round(it).toInt()) }, now?.fluency?.let { "%.1f".format(it) },
                )
                Table(
                    "Confidence", "Gemini's score out of 10 for volume, steadiness and hesitation.",
                    part(Scales.CONFIDENCE), now?.confidence?.let { Scales.CONFIDENCE.of(Math.round(it).toInt()) }, now?.confidence?.let { "%.1f".format(it) },
                )
            }
        },
    )
}

/** The latest weekly coach report from Gemini, with a button to make a fresh one. */
@Composable
fun CoachReportSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val c = MaterialTheme.colorScheme
    var reload by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    val stored by produceState<CoachReports.Stored?>(null, reload) { value = withContext(Dispatchers.IO) { CoachReports.latest(context) } }

    var open by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { open = !open },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionTitle("Weekly coach report", Modifier.weight(1f))
        Icon(
            if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
            if (open) "Hide coach report" else "Show coach report",
            Modifier.padding(top = 16.dp),
            tint = c.onSurfaceVariant,
        )
        if (open) stored?.let { s ->
            TextButton(onClick = { clipboard.setText(AnnotatedString(asText(s))) }, Modifier.padding(top = 16.dp)) {
                Icon(AppIcons.Copy, null, Modifier.size(18.dp))
                Text("Copy", Modifier.padding(start = 8.dp))
            }
        }
    }
    if (open) Group(spacing = 14.dp) {
        val s = stored
        if (s == null) {
            Text(
                "Gemini reads your speaker profile and the week's feedback, then writes an overview and a 7-day plan. " +
                    "It's made automatically once a week after 3 scored days, or now with the button.",
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Up to ${s.untilDay.format(DateTimeFormatter.ofPattern("EEE d MMM"))}", style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
                    Text(s.report.summary, style = MaterialTheme.typography.bodyLarge)
                    if (s.report.trend.isNotBlank()) Block("Trend") { Text(s.report.trend, style = MaterialTheme.typography.bodyMedium) }
                    if (s.report.strengths.isNotEmpty()) Block("Strengths") {
                        s.report.strengths.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                    }
                    Block("Focus next") {
                        s.report.focus.forEach { f ->
                            Column(Modifier.padding(bottom = 6.dp)) {
                                Text(f.area, style = MaterialTheme.typography.titleSmall)
                                Text(f.observation, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                                Text("Drill: ${f.drill}", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    Block("7-day plan") {
                        s.report.plan.forEachIndexed { i, p -> Text("Day ${i + 1}: $p", style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        FilledTonalButton(
            onClick = {
                busy = true
                note = "Writing the report… up to a minute."
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        runCatching { CoachReports.run(context, force = true) }.getOrElse { CoachReports.Result.Failed(listOf(it.toString()), true) }
                    }
                    note = when (r) {
                        is CoachReports.Result.Made -> null
                        CoachReports.Result.NoKey -> "Add your Gemini API key in Settings first."
                        CoachReports.Result.NoSessions -> "No scored clips in the last 7 days yet."
                        CoachReports.Result.NotNeeded -> null
                        is CoachReports.Result.Failed -> "Failed:\n" + r.errors.joinToString("\n")
                    }
                    busy = false
                    reload++
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text(if (stored == null) "Make this week's report" else "Make a fresh report") }
        note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) }
    }
}

@Composable
private fun Block(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        content()
    }
}

private fun asText(s: CoachReports.Stored) = buildString {
    appendLine("Weekly coach report, up to ${s.untilDay}")
    appendLine(s.report.summary); appendLine()
    if (s.report.trend.isNotBlank()) { appendLine("Trend: ${s.report.trend}"); appendLine() }
    if (s.report.strengths.isNotEmpty()) { appendLine("Strengths:"); s.report.strengths.forEach { appendLine("- $it") }; appendLine() }
    appendLine("Focus next:")
    s.report.focus.forEach { appendLine("- ${it.area}: ${it.observation} Drill: ${it.drill}") }
    appendLine(); appendLine("7-day plan:")
    s.report.plan.forEachIndexed { i, p -> appendLine("Day ${i + 1}: $p") }
}

