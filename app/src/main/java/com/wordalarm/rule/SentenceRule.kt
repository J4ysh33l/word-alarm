package com.wordalarm.rule

/**
 * The pass/fail rule for the morning alarm sentence.
 *
 * A sentence passes when it has at least [MIN_WORDS] words and one of them is
 * the keyword or a regular inflection of it (-s/-es, -ed/-d, -ing, y -> ies/ied,
 * silent-e drop, final consonant doubling, possessive 's). Case is ignored.
 * A near-miss also counts (the speech recognizer mangles rare words: "impassive" ->
 * "ambassive"): up to one wrong letter in three, for keywords of 5+ letters.
 *
 * Pure Kotlin with no Android dependencies, so it runs in JVM unit tests.
 */
object SentenceRule {
    const val MIN_WORDS = 6

    data class Result(
        val passed: Boolean,
        val wordCount: Int,
        val keywordFound: Boolean,
    ) {
        val reason: String
            get() = when {
                passed -> "Passed"
                !keywordFound && wordCount < MIN_WORDS ->
                    "The keyword is missing and the sentence has only $wordCount word(s) (need $MIN_WORDS)."
                !keywordFound -> "The keyword is missing."
                else -> "Only $wordCount word(s); use at least $MIN_WORDS."
            }
    }

    /** [extraForms]: the word's dataset forms, which cover irregular ones (run -> ran) the rules miss. */
    fun check(sentence: String, keyword: String, extraForms: Collection<String> = emptyList()): Result {
        val words = tokenize(sentence)
        val forms = inflections(keyword).let { if (it.isEmpty()) it else it + extraForms.map { f -> f.lowercase() } }
        val slack = keyword.trim().length.let { if (it < 5) 0 else it / 3 }
        val found = forms.isNotEmpty() && words.any { w ->
            stripPossessive(w).let { it in forms || (slack > 0 && forms.any { f -> editDistance(it, f) <= slack }) }
        }
        return Result(
            passed = found && words.size >= MIN_WORDS,
            wordCount = words.size,
            keywordFound = found,
        )
    }

    /** Lower-cased words. Letters, digits and inner apostrophes/hyphens stay; everything else separates. */
    fun tokenize(sentence: String): List<String> =
        sentence.lowercase()
            .replace('’', '\'')
            .split(Regex("[^\\p{L}\\p{N}'-]+"))
            .map { it.trim('\'', '-') }
            .filter { token -> token.any { it.isLetterOrDigit() } }

    private fun stripPossessive(word: String): String = when {
        word.endsWith("'s") -> word.dropLast(2)
        word.endsWith("s'") -> word.dropLast(1)
        else -> word
    }

    /** The keyword plus its regular inflected forms, all lower case. */
    fun inflections(keyword: String): Set<String> {
        val k = keyword.trim().lowercase()
        if (k.isEmpty() || !k.all { it.isLetter() || it == '-' || it == '\'' }) return emptySet()

        val forms = mutableSetOf(k, k + "s", k + "es", k + "ed", k + "d", k + "ing")
        val last = k.last()
        val stem = k.dropLast(1)

        // carry -> carries, carried (consonant + y)
        if (last == 'y' && k.length > 1 && !isVowel(k[k.length - 2])) {
            forms += stem + "ies"
            forms += stem + "ied"
        }
        // abate -> abating, abated (silent e)
        if (last == 'e') {
            forms += stem + "ing"
        }
        // ie -> ying: lie -> lying
        if (k.endsWith("ie")) {
            forms += k.dropLast(2) + "ying"
        }
        // stop -> stopped, stopping; also allowed for longer words (admit -> admitted)
        if (k.length >= 3 && !isVowel(last) && last !in "wxy" &&
            isVowel(k[k.length - 2]) && !isVowel(k[k.length - 3])
        ) {
            forms += k + last + "ed"
            forms += k + last + "ing"
            forms += k + last + "er"
        }
        return forms
    }

    private fun isVowel(c: Char) = c in "aeiou"

    /** Levenshtein distance: insertions, deletions and substitutions each cost 1. */
    fun editDistance(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1).also { it[0] = i }
            for (j in 1..b.length) {
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            prev = cur
        }
        return prev[b.length]
    }
}
