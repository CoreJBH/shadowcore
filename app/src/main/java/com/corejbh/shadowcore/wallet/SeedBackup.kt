package com.corejbh.shadowcore.wallet

/**
 * The three-word check that confirms a seed was written down.
 *
 * The positions come from the seed itself, so the same backup always asks the
 * same three words (a test can rely on it) while the user cannot pass by
 * tapping through. This is a backup check, not a security control: a wrong
 * answer only keeps the sheet open.
 */
object SeedBackup {
    const val CHECKS = 3

    /** Three distinct word positions, 0-based, derived from the seed. */
    fun positions(words: List<String>): List<Int> {
        if (words.isEmpty()) return emptyList()
        var hash = 17
        words.forEach { word ->
            hash = hash * 31 + word.hashCode()
        }
        val picked = LinkedHashSet<Int>()
        var cursor = hash
        var guard = 0
        while (picked.size < minOf(CHECKS, words.size) && guard < 64) {
            cursor = cursor * 1_103_515_245 + 12_345
            val index = ((cursor ushr 1) % words.size + words.size) % words.size
            picked += index
            guard++
        }
        if (picked.size < minOf(CHECKS, words.size)) {
            (0 until minOf(CHECKS, words.size)).forEach { picked += it }
        }
        return picked.sorted()
    }

    /** True when every asked position was typed back exactly. */
    fun matches(words: List<String>, positions: List<Int>, answers: Map<Int, String>): Boolean {
        if (positions.isEmpty()) return false
        return positions.all { position ->
            val expected = words.getOrNull(position)?.lowercase()?.trim().orEmpty()
            val given = answers[position]?.lowercase()?.trim().orEmpty()
            expected.isNotEmpty() && expected == given
        }
    }
}
