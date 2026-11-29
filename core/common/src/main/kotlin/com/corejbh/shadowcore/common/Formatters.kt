package com.corejbh.shadowcore.common

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

/**
 * Every number the app prints goes through this file. The rule the spec fixes:
 * `Locale.US` everywhere, USD only, and SI byte units (1 kB = 1,000 B) because
 * Monero's fee is quoted per kB and the RPC reports weights in bytes.
 */
private fun trimZeros(text: String): String =
    if ('.' in text) text.trimEnd('0').trimEnd('.') else text

object Hashrate {
    private val UNITS = arrayOf("H/s", "kH/s", "MH/s", "GH/s", "TH/s")

    /** Value and unit split, so a screen can set them in different sizes. */
    fun split(hashrate: Double?): Pair<String, String> {
        if (hashrate == null || !hashrate.isFinite() || hashrate < 0) return "\u2014" to "H/s"
        var value = hashrate
        var unit = 0
        while (value >= 1000.0 && unit < UNITS.lastIndex) {
            value /= 1000.0
            unit++
        }
        val text = when {
            unit == 0 -> String.format(Locale.US, "%.0f", value)
            value >= 100.0 -> trimZeros(String.format(Locale.US, "%.1f", value))
            value >= 10.0 -> trimZeros(String.format(Locale.US, "%.2f", value))
            else -> trimZeros(String.format(Locale.US, "%.3f", value))
        }
        return text to UNITS[unit]
    }

    fun format(hashrate: Double?): String {
        val (value, unit) = split(hashrate)
        return "$value $unit"
    }
}

object Usd {
    fun format(amount: Double?): String {
        if (amount == null || !amount.isFinite()) return "\u2014"
        return when {
            kotlin.math.abs(amount) >= 1000 -> "$" + String.format(Locale.US, "%,.2f", amount)
            else -> String.format(Locale.US, "$%.2f", amount)
        }
    }

    /**
     * Small USD amounts, where two decimals would print $0.00: a fee or a
     * mining payout gets four significant decimals instead.
     */
    fun precise(amount: Double?): String {
        if (amount == null || !amount.isFinite()) return "\u2014"
        val abs = kotlin.math.abs(amount)
        return when {
            abs == 0.0 -> "$0.00"
            abs < 0.01 -> String.format(Locale.US, "$%.4f", amount)
            abs < 1.0 -> String.format(Locale.US, "$%.3f", amount)
            else -> format(amount)
        }
    }

    /** 184.2 M / 7.68 B, the compact form the market footer uses. */
    fun compact(amount: Double?): String {
        if (amount == null || !amount.isFinite()) return "\u2014"
        val units = arrayOf("", "k", "M", "B", "T")
        var value = amount
        var unit = 0
        while (kotlin.math.abs(value) >= 1000 && unit < units.lastIndex) {
            value /= 1000.0
            unit++
        }
        val decimals = if (unit == 0) 2 else if (kotlin.math.abs(value) >= 100) 1 else 2
        return String.format(Locale.US, "%,.${decimals}f %s", value, units[unit]).trim()
    }
}

object Xmr {
    const val ATOMIC_PER_XMR = 1_000_000_000_000L

    fun fromAtomic(atomic: Long): BigDecimal =
        BigDecimal.valueOf(atomic).divide(BigDecimal.valueOf(ATOMIC_PER_XMR))

    /**
     * Trimmed decimal with a floor on decimals: 0.6000 XMR for a block reward,
     * 0.000032 for a fee. Never more than 12 decimals, never scientific notation.
     */
    fun format(amount: BigDecimal, minDecimals: Int = 1, maxDecimals: Int = 12): String {
        val stripped = amount.setScale(maxDecimals, RoundingMode.DOWN).stripTrailingZeros()
        val decimals = stripped.scale().coerceAtLeast(minDecimals)
        return stripped.setScale(decimals, RoundingMode.DOWN).toPlainString()
    }

    fun formatAtomic(atomic: Long, minDecimals: Int = 1, maxDecimals: Int = 12): String =
        format(fromAtomic(atomic), minDecimals, maxDecimals)

    fun formatXmr(value: Double, minDecimals: Int = 1, maxDecimals: Int = 12): String =
        format(BigDecimal.valueOf(value), minDecimals, maxDecimals)
}

object Difficulty {
    fun split(difficulty: String): Pair<String, String> {
        val value = difficulty.toBigDecimalOrNull() ?: return "\u2014" to ""
        val units = arrayOf("", "k", "M", "G", "T", "P")
        var scaled = value
        var unit = 0
        val thousand = BigDecimal.valueOf(1000)
        while (scaled >= thousand && unit < units.lastIndex) {
            scaled = scaled.divide(thousand, 6, RoundingMode.DOWN)
            unit++
        }
        val decimals = when {
            unit == 0 -> 0
            scaled >= BigDecimal.valueOf(100) -> 1
            scaled >= BigDecimal.TEN -> 2
            else -> 3
        }
        return trimZeros(scaled.setScale(decimals, RoundingMode.HALF_UP).toPlainString()) to units[unit]
    }

    fun format(difficulty: String): String {
        val (value, unit) = split(difficulty)
        return if (unit.isEmpty()) value else "$value $unit"
    }
}

object ByteText {
    /** Sizes as the app shows them: 847 B, 1.6 kB, 18.8 MB, 1.04 GB. */
    fun split(bytes: Long): Pair<String, String> {
        if (bytes < 0) return "\u2014" to ""
        if (bytes < 1_000) return bytes.toString() to "B"
        val value = bytes.toDouble()
        val units = arrayOf("kB", "MB", "GB", "TB")
        var scaled = value / 1000.0
        var unit = 0
        while (scaled >= 1000.0 && unit < units.lastIndex) {
            scaled /= 1000.0
            unit++
        }
        val decimals = if (scaled >= 100.0) 0 else if (scaled >= 10.0) 1 else 2
        return String.format(Locale.US, "%.${decimals}f", scaled) to units[unit]
    }

    fun format(bytes: Long): String {
        val (value, unit) = split(bytes)
        return if (unit.isEmpty()) value else "$value $unit"
    }
}

object Percent {
    fun signed(value: Double?): String {
        if (value == null || !value.isFinite()) return "\u2014"
        val arrow = if (value >= 0) "\u25B2" else "\u25BC"
        return String.format(Locale.US, "%s %.1f%%", arrow, kotlin.math.abs(value))
    }

    fun whole(fraction: Double): String = String.format(Locale.US, "%.0f%%", (fraction * 100.0))
}

object Numbers {
    fun grouped(value: Long): String = String.format(Locale.US, "%,d", value)
    fun grouped(value: Int): String = grouped(value.toLong())
}

object Text {
    /** Keeps an address or txid readable in a row without printing all 64 bytes. */
    fun elideMiddle(value: String, head: Int = 8, tail: Int = 4): String {
        if (value.length <= head + tail + 1) return value
        return value.take(head) + "\u2026" + value.takeLast(tail)
    }
}

/**
 * mainnet standard and subaddresses are 95 base58 characters and start with 4
 * (8 for subaddresses); integrated addresses are 106. The check is deliberately
 * structural: it refuses a typo before it reaches the pool, and does not claim
 * to validate the checksum (that needs Keccak, which the engine does at start).
 */
object MoneroAddress {
    private const val BASE58 = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"

    fun isPlausible(address: String): Boolean {
        val trimmed = address.trim()
        if (trimmed.length != 95 && trimmed.length != 106) return false
        if (trimmed.isEmpty()) return false
        if (trimmed[0] != '4' && trimmed[0] != '8') return false
        return trimmed.all { it in BASE58 }
    }
}

object Backoff {
    /** 2 s -> 4 s -> 8 s -> 16 s -> 32 s -> 60 s, then 60 s forever. */
    fun seconds(attempt: Int): Int = when {
        attempt <= 0 -> 2
        attempt >= 5 -> 60
        else -> 2 shl attempt
    }
}
