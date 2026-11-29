package com.corejbh.shadowcore.wallet

import com.corejbh.shadowcore.common.Xmr
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * XMR <-> atomic conversion for the wallet.
 *
 * The engine speaks atomic units (1 XMR = 10^12) as `Long`; every conversion
 * here goes through [BigDecimal] so a typed amount is never rounded through a
 * `Double`. The only place a `Double` appears is the USD estimate, and that
 * value is for display: the amount that is signed is always the atomic one.
 */
object XmrAmount {
    const val ATOMIC_PER_XMR = 1_000_000_000_000L
    const val MAX_DECIMALS = 12

    /**
     * A sanity ceiling for one payment. 4,000,000 XMR is far above any real
     * transfer and far below `Long.MAX_VALUE`, so a mistyped amount cannot
     * wrap around when it is converted.
     */
    const val MAX_ATOMIC = 4_000_000L * ATOMIC_PER_XMR

    private val DIVISOR: BigDecimal = BigDecimal.valueOf(ATOMIC_PER_XMR)

    /**
     * Parses a human amount ("0.42", "1,250", "0.000000000001") into atomic
     * units. Returns null — never a guessed number — for blank input, a
     * negative or zero value, more than 12 decimals, or anything that does not
     * fit the ceiling.
     */
    fun parse(text: String): Long? {
        val cleaned = text.trim().replace(",", "").replace("_", "").replace(" ", "")
        if (cleaned.isEmpty()) return null
        if (cleaned.startsWith("-") || cleaned.startsWith("+")) return null
        val value = cleaned.toBigDecimalOrNull() ?: return null
        if (value.signum() <= 0) return null
        val stripped = value.stripTrailingZeros()
        if (stripped.scale() > MAX_DECIMALS) return null
        val scaled = stripped.movePointRight(MAX_DECIMALS)
        if (scaled.stripTrailingZeros().scale() > 0) return null
        val atomic = try {
            scaled.longValueExact()
        } catch (error: ArithmeticException) {
            return null
        }
        return atomic.takeIf { it in 1..MAX_ATOMIC }
    }

    /** Atomic units as a plain decimal string, trimmed but never in exponent form. */
    fun format(atomic: Long, minDecimals: Int = 1, maxDecimals: Int = MAX_DECIMALS): String =
        Xmr.format(Xmr.fromAtomic(atomic), minDecimals, maxDecimals)

    /** Fixed six decimals, the way the wallet screens line their numbers up. */
    fun formatSix(atomic: Long): String = format(atomic, minDecimals = 6, maxDecimals = 6)

    /** USD value of an amount, for display only. */
    fun toUsd(atomic: Long, usdPerXmr: Double): Double {
        if (!usdPerXmr.isFinite() || usdPerXmr <= 0.0) return 0.0
        return BigDecimal.valueOf(atomic)
            .divide(DIVISOR, 24, RoundingMode.DOWN)
            .multiply(BigDecimal.valueOf(usdPerXmr))
            .toDouble()
    }

    /** The largest amount a send may spend: unlocked minus the fee it will pay. */
    fun maxSpendable(unlockedAtomic: Long, feeAtomic: Long): Long =
        (unlockedAtomic - feeAtomic).coerceAtLeast(0L)

    /** True when [atomic] can be spent from [unlockedAtomic] including [feeAtomic]. */
    fun covers(amountAtomic: Long, feeAtomic: Long, unlockedAtomic: Long): Boolean =
        amountAtomic > 0 && amountAtomic <= unlockedAtomic - feeAtomic
}
