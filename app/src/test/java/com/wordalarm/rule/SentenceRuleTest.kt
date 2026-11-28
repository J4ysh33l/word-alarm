package com.wordalarm.rule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SentenceRuleTest {

    private fun passes(sentence: String, keyword: String) =
        assertTrue("expected pass: \"$sentence\" / $keyword", SentenceRule.check(sentence, keyword).passed)

    private fun fails(sentence: String, keyword: String) =
        assertFalse("expected fail: \"$sentence\" / $keyword", SentenceRule.check(sentence, keyword).passed)

    @Test fun exactKeywordPasses() = passes("I find her ephemeral beauty quite moving", "ephemeral")

    @Test fun caseIsIgnored() = passes("EPHEMERAL joys fade away by the morning.", "Ephemeral")

    @Test fun punctuationAroundKeywordIsIgnored() = passes("Fame, alas, is ephemeral, my old friend.", "ephemeral")

    @Test fun pluralS() = passes("She collected many rare relics from the trip", "relic")

    @Test fun pluralEs() = passes("He told us the wildest tales of heroes yesterday", "hero")

    @Test fun pastEd() = passes("The storm finally abated just before noon today", "abate")

    @Test fun pastEdOnConsonantEnding() = passes("They lingered at the door for a while", "linger")

    @Test fun ingForm() = passes("We were lingering near the old fountain all night", "linger")

    @Test fun ingDropsSilentE() = passes("The noise was slowly abating as we walked home", "abate")

    @Test fun thirdPersonS() = passes("My brother always procrastinates when homework is due", "procrastinate")

    @Test fun yToIes() = passes("The wind carries the smell of rain tonight", "carry")

    @Test fun yToIed() = passes("She carried the heavy box up the stairs", "carry")

    @Test fun doubledConsonantEd() = passes("He stopped the car right at the corner", "stop")

    @Test fun doubledConsonantIng() = passes("They were jogging around the lake every morning", "jog")

    @Test fun ieToYing() = passes("The cat was lying on the warm sofa", "lie")

    @Test fun possessive() = passes("The zealot's speech annoyed almost everyone present there", "zealot")

    @Test fun curlyApostrophePossessive() = passes("The zealot’s speech annoyed almost everyone present there", "zealot")

    @Test fun missingKeywordFails() {
        val r = SentenceRule.check("I woke up early and made some coffee", "ephemeral")
        assertFalse(r.passed)
        assertFalse(r.keywordFound)
        assertEquals(8, r.wordCount)
    }

    @Test fun keywordInsideAnotherWordDoesNotCount() = fails("The trumpets played loudly at the parade today", "rump")

    @Test fun unrelatedSuffixDoesNotCount() = fails("The stopwatch said it took nine whole minutes", "stop")

    @Test fun fiveWordsFail() {
        val r = SentenceRule.check("Fame is truly ephemeral, friend.", "ephemeral")
        assertTrue(r.keywordFound)
        assertEquals(5, r.wordCount)
        assertFalse(r.passed)
    }

    @Test fun exactlySixWordsPass() {
        val r = SentenceRule.check("Fame is truly ephemeral, my friend.", "ephemeral")
        assertEquals(6, r.wordCount)
        assertTrue(r.passed)
    }

    @Test fun punctuationIsNotCountedAsWords() {
        val r = SentenceRule.check("Ephemeral ... - !! , fame ? fades", "ephemeral")
        assertEquals(3, r.wordCount)
        assertFalse(r.passed)
    }

    @Test fun contractionsCountAsOneWord() {
        val r = SentenceRule.check("I don't think it's ephemeral at all", "ephemeral")
        assertEquals(7, r.wordCount)
        assertTrue(r.passed)
    }

    @Test fun numbersCountAsWords() = passes("I saw 3 ephemeral rainbows at 6 today", "ephemeral")

    @Test fun emptySentenceFails() {
        val r = SentenceRule.check("", "ephemeral")
        assertEquals(0, r.wordCount)
        assertFalse(r.passed)
    }

    @Test fun blankKeywordNeverMatches() = fails("This sentence has plenty of words in it", "  ")

    @Test fun irregularFormFromDatasetPasses() =
        assertTrue(SentenceRule.check("Yesterday I ran all the way to the station", "run", listOf("ran", "runs", "running")).passed)

    @Test fun irregularFormWithoutDatasetFails() = fails("Yesterday I ran all the way to the station", "run")

    @Test fun extraFormsIgnoredForBlankKeyword() =
        assertFalse(SentenceRule.check("This sentence has plenty of words in it", " ", listOf("sentence")).passed)

    @Test fun inflectionsIncludeExpectedForms() {
        val forms = SentenceRule.inflections("carry")
        assertTrue(forms.containsAll(listOf("carry", "carries", "carried", "carrying")))
    }

    @Test fun nearMissFromRecognizerPasses() = passes("there are some characters so ambassive about emotion", "impassive")

    @Test fun nearMissOfInflectionPasses() = passes("They lingerred at the door for a while", "linger")

    @Test fun tooFarFromKeywordFails() = fails("character so n password and they don't even know", "impassive")

    @Test fun shortKeywordsNeedExactMatch() = fails("The wife was riding along the old road", "rife")

    @Test fun editDistanceCounts() {
        assertEquals(2, SentenceRule.editDistance("ambassive", "impassive"))
        assertEquals(0, SentenceRule.editDistance("same", "same"))
        assertEquals(3, SentenceRule.editDistance("", "abc"))
    }
}
