package com.wordalarm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wordalarm.data.Word

/** Today's word as the screen's hero: tier, headword, pronunciation and meaning. */
@Composable
fun WordHero(w: Word, player: AudioPlayer, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Group(modifier, color = c.primaryContainer, padding = 24.dp, spacing = 8.dp) {
        Pill("Tier ${w.tier} · ×${w.tier} points", c.surfaceContainerLowest.copy(alpha = 0.7f), c.onPrimaryContainer)
        BasicText(
            w.word,
            Modifier.fillMaxWidth().padding(top = 8.dp),
            style = MaterialTheme.typography.displayLarge.copy(color = c.onPrimaryContainer),
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 28.sp, maxFontSize = 60.sp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                listOfNotNull(w.pos, w.ipa?.let { "/${it.trim('/')}/" }).joinToString("  ·  "),
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                color = c.onPrimaryContainer,
            )
            PlayButton({ player.toggleWord(w) }, "Play pronunciation of ${w.word}", playing = player.playing == player.wordKey(w))
        }
        Text(w.meaning, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleMedium, color = c.onPrimaryContainer)
    }
}

/** Example, synonyms, forms and origin, under the hero. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun WordDetails(w: Word, player: AudioPlayer = rememberAudioPlayer()) {
    val c = MaterialTheme.colorScheme
    val speak = player
    Group {
        Text("“${w.example}”", style = MaterialTheme.typography.bodyLarge, fontStyle = FontStyle.Italic)
        if (w.synonyms.isNotEmpty()) Labeled("Synonyms · tap to hear") { SpeakChips(w.synonyms, speak) }
        if (w.antonyms.isNotEmpty()) Labeled("Antonyms · tap to hear") { SpeakChips(w.antonyms, speak) }
        if (w.family.isNotEmpty() || w.forms.isNotEmpty()) WordFamily(w, speak)
        if (w.etymology.isNotBlank()) Labeled("Origin") {
            Text(w.etymology, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        }
        val openGlossary = LocalOpenGlossary.current
        androidx.compose.material3.TextButton(onClick = { openGlossary(null) }) {
            androidx.compose.material3.Icon(AppIcons.Help, null, Modifier.size(18.dp))
            Text("Grammar cheat sheet", Modifier.padding(start = 8.dp))
        }
    }
}

/** Glossary term behind each family label, for its "?" link. */
private val LABEL_TERMS = mapOf(
    "past" to "Tense", "past with have" to "Participle", "-ing" to "Participle", "he/she/it" to "Subject–verb",
    "plural" to "Countable", "as a noun" to "Part of speech", "as a verb" to "Part of speech",
    "describes a thing" to "Part of speech", "how it's done" to "Part of speech", "opposite" to "Prefix",
)

/** Folded "Word family" row: up to 4 useful forms, each with a plain label, example and an optional tip. */
@Composable
private fun WordFamily(w: Word, speak: AudioPlayer) {
    val c = MaterialTheme.colorScheme
    val openGlossary = LocalOpenGlossary.current
    var open by androidx.compose.runtime.saveable.rememberSaveable(w.word) { androidx.compose.runtime.mutableStateOf(false) }
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.TextButton(onClick = { open = !open }, Modifier.weight(1f)) {
                Text(
                    "Word family" + if (w.family.isNotEmpty()) " (${w.family.size})" else "",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    color = c.onSurfaceVariant,
                )
                androidx.compose.material3.Icon(
                    if (open) androidx.compose.material.icons.Icons.Filled.KeyboardArrowUp
                    else androidx.compose.material.icons.Icons.Filled.KeyboardArrowDown,
                    if (open) "Hide word family" else "Show word family",
                    tint = c.onSurfaceVariant,
                )
            }
            androidx.compose.material3.IconButton(onClick = { openGlossary("Word family") }) {
                androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Info, "What is a word family?", tint = c.onSurfaceVariant)
            }
        }
        if (!open) return@Column
        w.family.forEach { m ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(m.form, style = MaterialTheme.typography.titleLarge)
                    val term = LABEL_TERMS[m.label]
                    androidx.compose.material3.Surface(
                        onClick = { term?.let(openGlossary) },
                        enabled = term != null,
                        shape = androidx.compose.foundation.shape.CircleShape,
                        color = c.surfaceContainerHigh,
                        contentColor = c.onSurface,
                    ) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(m.label, style = MaterialTheme.typography.labelMedium)
                            if (term != null) androidx.compose.material3.Icon(
                                androidx.compose.material.icons.Icons.Filled.Info, "Explain ${m.label}",
                                Modifier.padding(start = 4.dp).size(14.dp),
                            )
                        }
                    }
                    androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                    androidx.compose.material3.IconButton(onClick = { speak.toggleSpeech("say:${m.form}", m.form) }) {
                        val on = speak.playing == "say:${m.form}"
                        androidx.compose.material3.Icon(if (on) AppIcons.Pause else AppIcons.Speaker, if (on) "Stop" else "Hear ${m.form}", tint = c.primary)
                    }
                }
                Text(m.example, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic)
                m.tip?.let { Text("Tip: $it", style = MaterialTheme.typography.bodySmall, color = c.tertiary) }
            }
        }
        if (w.forms.isNotEmpty()) {
            Text(
                "The alarm accepts: " + (listOf(w.word) + w.forms).distinct().joinToString(", "),
                style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Labeled(label: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
}

/** Tap-to-hear chips for short words (synonyms, antonyms). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SpeakChips(items: List<String>, speak: AudioPlayer) {
    val c = MaterialTheme.colorScheme
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { item ->
            androidx.compose.material3.Surface(
                onClick = { speak.toggleSpeech("say:$item", item) },
                shape = androidx.compose.foundation.shape.CircleShape,
                color = c.secondaryContainer,
                contentColor = c.onSecondaryContainer,
                modifier = Modifier.heightIn(min = 40.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val on = speak.playing == "say:$item"
                    androidx.compose.material3.Icon(if (on) AppIcons.Pause else AppIcons.Speaker, if (on) "Stop" else "Hear $item", Modifier.size(18.dp))
                    Text(item, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
