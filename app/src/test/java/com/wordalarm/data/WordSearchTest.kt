package com.wordalarm.data

import org.junit.Assert.assertEquals
import org.junit.Test

class WordSearchTest {
    @Test fun plainTextIsUnchanged() = assertEquals("embroil", likeEscape("embroil"))

    @Test fun wildcardsMatchLiterally() = assertEquals("50\\%\\_a\\\\b", likeEscape("50%_a\\b"))
}
