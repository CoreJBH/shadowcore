package com.corejbh.shadowcore.wallet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeedPhraseTest {

    private val seed25 = "lamb orbit tidal ember basin quiet vivid cobalt ridge signal harbor " +
        "mossy tundra velvet zephyr amber birch cider drift fjord glint hollow ivory juniper walnut"

    @Test
    fun acceptsTwentyFiveWords() {
        val check = SeedPhrase.check(seed25)
        assertTrue(check.ok)
        assertEquals(25, check.count)
        assertNull(check.problem)
        assertNull(check.warning)
    }

    @Test
    fun acceptsTwentyFourWhenThePassphraseIsSeparate() {
        val seed24 = seed25.split(" ").take(24).joinToString(" ")
        assertTrue(SeedPhrase.check(seed24).ok)
    }

    @Test
    fun normalizesCaseWhitespaceAndCommas() {
        val messy = "  Lamb, ORBIT\ntidal   ember " + seed25.split(" ").drop(4).joinToString("\n")
        val check = SeedPhrase.check(messy)
        assertTrue(check.ok)
        assertEquals("lamb", check.words.first())
        assertEquals(seed25, check.words.joinToString(" "))
        assertEquals(seed25, SeedPhrase.normalize(messy))
    }

    @Test
    fun rejectsWrongCounts() {
        assertEquals(SeedProblem.EMPTY, SeedPhrase.check("").problem)
        assertEquals(SeedProblem.WORD_COUNT, SeedPhrase.check("lamb orbit tidal").problem)
        assertEquals(
            SeedProblem.WORD_COUNT,
            SeedPhrase.check(seed25 + " extra").problem,
        )
        assertEquals(
            SeedProblem.WORD_COUNT,
            SeedPhrase.check(seed25.split(" ").take(23).joinToString(" ")).problem,
        )
    }

    @Test
    fun rejectsAnythingThatIsNotLowercaseLetters() {
        val withDigit = seed25.replaceFirst("lamb", "l4mb")
        assertEquals(SeedProblem.NON_ALPHABETIC, SeedPhrase.check(withDigit).problem)
        val withUnderscore = seed25.replaceFirst("lamb", "la_mb")
        assertEquals(SeedProblem.NON_ALPHABETIC, SeedPhrase.check(withUnderscore).problem)
        // Capitals are normalized rather than refused: a paste often carries them.
        val withCaps = seed25.replaceFirst("lamb", "LAMB")
        assertTrue(SeedPhrase.check(withCaps).ok)
    }

    @Test
    fun repeatedWordIsAWarningNotARefusal() {
        val repeated = seed25.replaceFirst("orbit", "lamb")
        val check = SeedPhrase.check(repeated)
        assertTrue(check.ok)
        assertEquals(listOf("lamb"), check.repeated)
        assertNotNull(check.warning)
    }

    @Test
    fun backupQuizAsksThreeStableDistinctPositions() {
        val words = seed25.split(" ")
        val positions = SeedBackup.positions(words)
        assertEquals(3, positions.size)
        assertEquals(positions, SeedBackup.positions(words))
        assertEquals(3, positions.distinct().size)
        positions.forEach { assertTrue(it in words.indices) }
    }

    @Test
    fun backupQuizAcceptsOnlyTheExactWords() {
        val words = seed25.split(" ")
        val positions = SeedBackup.positions(words)
        val answer = positions.associateWith { words[it] }
        assertTrue(SeedBackup.matches(words, positions, answer))
        assertTrue(!SeedBackup.matches(words, positions, answer + (positions.first() to "wrong")))
        assertTrue(!SeedBackup.matches(words, positions, answer - positions.last()))
        assertFalse(SeedBackup.matches(words, emptyList(), answer))
    }

    @Test
    fun backupQuizHandlesAShortList() {
        val words = listOf("alpha", "beta")
        val positions = SeedBackup.positions(words)
        assertEquals(2, positions.size)
        assertTrue(SeedBackup.matches(words, positions, mapOf(0 to "alpha", 1 to "beta")))
    }
}
