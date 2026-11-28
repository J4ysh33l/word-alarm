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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wordalarm.data.Word

/** Today's word as the screen's hero: tier, headword, pronunciation and meaning. */
@Composable
fun WordHero(w: Word, onPlay: () -> Unit, modifier: Modifier = Modifier) {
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
            PlayButton(onPlay, "Play pronunciation of ${w.word}")
        }
        Text(w.meaning, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleMedium, color = c.onPrimaryContainer)
    }
}

/** Example, synonyms, forms and origin, under the hero. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun WordDetails(w: Word) {
    val c = MaterialTheme.colorScheme
    val speak = rememberSpeaker()
    Group {
        Text("“${w.example}”", style = MaterialTheme.typography.bodyLarge, fontStyle = FontStyle.Italic)
        if (w.synonyms.isNotEmpty()) Labeled("Synonyms · tap to hear") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                w.synonyms.forEach { syn ->
                    androidx.compose.material3.Surface(
                        onClick = { speak(syn) },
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
                            androidx.compose.material3.Icon(AppIcons.Speaker, "Hear $syn", Modifier.size(18.dp))
                            Text(syn, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
        if (w.forms.isNotEmpty()) Labeled("Forms") { Text(w.forms.joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium) }
        if (w.etymology.isNotBlank()) Labeled("Origin") {
            Text(w.etymology, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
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

