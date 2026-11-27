package com.wordalarm.data

import kotlin.random.Random

/** Pure word choice, so it runs in JVM unit tests. */
object WordPicker {
    /**
     * Picks a word never given before. Per the spec each day's rarity tier is random, so any
     * day can be easy or hard: first a random tier that still has unused words, then a random
     * unused word in it. Returns null when every word has been used.
     */
    fun pick(rng: Random, candidates: List<Pair<String, Int>>, used: Set<String>): String? {
        val byTier = candidates.filter { it.first !in used }.groupBy({ it.second }, { it.first })
        if (byTier.isEmpty()) return null
        val tier = byTier.keys.sorted().random(rng)
        return byTier.getValue(tier).random(rng)
    }
}
