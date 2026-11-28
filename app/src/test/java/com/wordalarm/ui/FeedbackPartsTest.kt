package com.wordalarm.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class FeedbackPartsTest {
    @Test
    fun splitsNumberedParts() {
        val parts = feedbackParts(
            "(1) What was observed: You said 'a entirely' at 0:58. (2) Why it matters: Listeners notice. (3) How to improve: Drill a/an.",
        )
        assertEquals(
            listOf(
                "What was observed" to "You said 'a entirely' at 0:58.",
                "Why it matters" to "Listeners notice.",
                "How to improve" to "Drill a/an.",
            ),
            parts,
        )
    }

    @Test
    fun plainTextIsOnePart() {
        assertEquals(listOf(null to "Clear and steady throughout."), feedbackParts("Clear and steady throughout."))
    }
}
