package com.wordalarm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

class WordPickerTest {
    private val candidates = listOf("tacit" to 1, "nadir" to 3, "zeal" to 3, "munificent" to 5)

    @Test fun neverRepeatsAWord() {
        val used = mutableSetOf<String>()
        repeat(candidates.size) { used += WordPicker.pick(Random(it), candidates, used)!! }
        assertEquals(candidates.map { it.first }.toSet(), used)
    }

    @Test fun returnsNullWhenAllUsed() =
        assertNull(WordPicker.pick(Random(1), candidates, candidates.map { it.first }.toSet()))

    @Test fun tierIsChosenUniformlyNotByWordCount() {
        // Tier 3 has twice the words of tier 1, but each tier should still come up about a third of the time.
        val counts = IntArray(6)
        val rng = Random(42)
        repeat(3000) { counts[candidates.toMap().getValue(WordPicker.pick(rng, candidates, emptySet())!!)]++ }
        for (tier in listOf(1, 3, 5)) assertEquals(1000.0, counts[tier].toDouble(), 120.0)
    }

    @Test fun skipsExhaustedTiers() =
        assertEquals("munificent", WordPicker.pick(Random(7), candidates, setOf("tacit", "nadir", "zeal")))
}
