package com.corejbh.shadowcore.wallet

/**
 * The 25-word Monero mnemonic, checked structurally.
 *
 * The app cannot verify the checksum: that needs Monero's 1,626-word list and
 * Keccak, both of which live in the native engine. What is checked here is what
 * a person can get wrong by hand — the word count, stray punctuation from a
 * paste, and a word typed twice. The engine itself refuses a bad checksum when
 * `nativeRecoverWallet` runs, and its error is what the screen shows.
 */
enum class SeedProblem { EMPTY, WORD_COUNT, NON_ALPHABETIC }

data class SeedCheck(
    val words: List<String>,
    val problem: SeedProblem? = null,
    val repeated: List<String> = emptyList(),
) {
    val ok: Boolean get() = problem == null
    val count: Int get() = words.size

    /** A repeated word is a warning, not a refusal: the encoding allows it. */
    val warning: String?
        get() = if (ok && repeated.isNotEmpty()) "REPEATED WORD: ${repeated.first()}" else null
}

object SeedPhrase {
    /** Monero's English mnemonic is 25 words: 24 seed + 1 checksum (or passphrase). */
    const val WORDS = 25

    /**
     * A restore also accepts 24 words, the form a seed takes when its 25th
     * word is supplied separately as the seed offset (passphrase).
     */
    const val MIN_WORDS = 24

    private val WORD = Regex("[a-z]{1,15}")

    /** Lowercase, split on any whitespace or comma, so a pasted seed still reads. */
    fun words(text: String): List<String> =
        text.lowercase()
            .replace(',', ' ')
            .replace('\u00A0', ' ')
            .split(Regex("\\s+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    fun normalize(text: String): String = words(text).joinToString(" ")

    fun check(text: String): SeedCheck {
        val list = words(text)
        if (list.isEmpty()) return SeedCheck(list, SeedProblem.EMPTY)
        if (list.size !in MIN_WORDS..WORDS) return SeedCheck(list, SeedProblem.WORD_COUNT)
        val bad = list.firstOrNull { !WORD.matches(it) }
        if (bad != null) return SeedCheck(list, SeedProblem.NON_ALPHABETIC)
        val repeated = list.groupingBy { it }.eachCount().filterValues { it > 1 }.keys.toList()
        return SeedCheck(list, repeated = repeated)
    }

    fun isValid(text: String): Boolean = check(text).ok
}
