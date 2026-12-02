package com.wordalarm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp

data class GlossaryEntry(val term: String, val meaning: String, val example: String)

/** Short, plain-English grammar terms, grouped. Keys of [GLOSSARY] are section titles. */
val GLOSSARY: Map<String, List<GlossaryEntry>> = linkedMapOf(
    "Words and their forms" to listOf(
        GlossaryEntry("Lemma (headword)", "The dictionary form of a word; all its other forms are built from it.", "understand"),
        GlossaryEntry("Inflection", "The same word changed for grammar, keeping its meaning and part of speech.", "understand → understands, understood"),
        GlossaryEntry("Derivation", "A new word made by adding a prefix or suffix, often a new part of speech.", "understand → understandable, misunderstand"),
        GlossaryEntry("Word family", "A lemma plus all its inflections and derivations.", "understand, understood, understanding, understandable"),
        GlossaryEntry("Prefix / suffix", "A piece added to the front or end of a word that changes its meaning or job.", "un-happy, kind-ness, quick-ly"),
        GlossaryEntry("Root", "The core of a word, often Latin or Greek, shared by related words.", "spect = look: inspect, spectator"),
    ),
    "What words do" to listOf(
        GlossaryEntry("Part of speech", "The job a word does: noun (thing or idea), verb (action), adjective (describes a noun), adverb (describes how, when or how much).", "She (noun) spoke (verb) calmly (adverb)."),
        GlossaryEntry("Countable / uncountable", "Whether a noun can be counted. Uncountable nouns take 'some' or 'much', never 'a' or a plural.", "two ideas · some advice (not 'two advices')"),
        GlossaryEntry("Collocation", "Words that naturally go together; other combinations sound wrong.", "make a decision (not 'do a decision')"),
        GlossaryEntry("Phrasal verb", "A verb plus a small word, with its own meaning.", "give up = quit"),
        GlossaryEntry("Idiom", "A phrase whose meaning isn't the sum of its words.", "break the ice = start a conversation"),
    ),
    "Verbs and time" to listOf(
        GlossaryEntry("Tense", "When an action happens: past, present or future.", "went · go · will go"),
        GlossaryEntry("Participle", "A verb form used with helper verbs or as an adjective: the -ing form or the past form.", "a moving story · a broken promise"),
        GlossaryEntry("Gerund", "An -ing verb used as a noun.", "Swimming is fun."),
        GlossaryEntry("Irregular verb", "A verb whose past forms don't just add -ed.", "go → went → gone"),
        GlossaryEntry("Subject–verb agreement", "The verb matches its subject.", "she understands · they understand"),
        GlossaryEntry("Active / passive voice", "Active says who did it; passive puts the thing done first.", "She wrote it. · It was written."),
    ),
    "Sentences" to listOf(
        GlossaryEntry("Clause", "A group of words with its own subject and verb; one sentence can join several.", "I stayed because it rained."),
        GlossaryEntry("Register", "How formal a word or phrase is.", "commence (formal) · start · kick off (casual)"),
        GlossaryEntry("Connotation", "The feeling a word carries beyond its meaning.", "thrifty (positive) vs stingy (negative)"),
    ),
    "Meaning and sound" to listOf(
        GlossaryEntry("Synonym / antonym", "A word with the same meaning, or the opposite meaning.", "brief ≈ short · brief ↔ lengthy"),
        GlossaryEntry("Homophone", "Words that sound the same but differ in meaning or spelling.", "there / their / they're"),
        GlossaryEntry("Stress", "The syllable said loudest; moving it can change the word.", "REcord (noun) · reCORD (verb)"),
        GlossaryEntry("Schwa (ə)", "The weak 'uh' sound in unstressed syllables; the most common vowel sound in English.", "a-bout, ba-na-na"),
        GlossaryEntry("Filler words", "Sounds or words that fill pauses. Fewer of them sounds more confident.", "um, like, you know"),
    ),
)

/** The glossary entry whose term starts with [term] (case-insensitive), for "?" links from labels. */
fun glossaryEntry(term: String): GlossaryEntry? =
    GLOSSARY.values.flatten().firstOrNull { it.term.startsWith(term, ignoreCase = true) }

@Composable
fun GlossaryScreen(onBack: () -> Unit, focus: String?) {
    var query by rememberSaveable { mutableStateOf("") }
    val c = MaterialTheme.colorScheme
    ScreenScaffold(title = "Grammar cheat sheet", onBack = onBack) {
        focus?.let(::glossaryEntry)?.let { e ->
            Group(color = c.primaryContainer) { Entry(e) }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search terms") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
        )
        GLOSSARY.forEach { (section, entries) ->
            val shown = entries.filter {
                query.isBlank() || it.term.contains(query, true) || it.meaning.contains(query, true) || it.example.contains(query, true)
            }
            if (shown.isEmpty()) return@forEach
            SectionTitle(section)
            Group(spacing = 0.dp) {
                shown.forEachIndexed { i, e ->
                    if (i > 0) HorizontalDivider(color = c.outlineVariant)
                    Entry(e)
                }
            }
        }
    }
}

@Composable
private fun Entry(e: GlossaryEntry) {
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(e.term, style = MaterialTheme.typography.titleMedium)
        Text(e.meaning, style = MaterialTheme.typography.bodyMedium)
        Text(e.example, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}


/** Opens the glossary, optionally at a term; provided by MainActivity so any screen can link to it. */
val LocalOpenGlossary = androidx.compose.runtime.staticCompositionLocalOf<(String?) -> Unit> { {} }
