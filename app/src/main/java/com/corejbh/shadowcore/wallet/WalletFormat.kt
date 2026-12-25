package com.corejbh.shadowcore.wallet

import com.corejbh.shadowcore.common.Numbers
import com.corejbh.shadowcore.common.Usd
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The wallet's number and label formatting, all `Locale.US`.
 *
 * Amounts are always rendered from atomic units through [XmrAmount]; USD is a
 * display estimate next to them and never the number that gets signed.
 */
object WalletFormat {

    /** The hero figure: six fixed decimals, "4.821500". */
    fun balance(atomic: Long): String = XmrAmount.format(atomic, minDecimals = 6, maxDecimals = 6)

    /** A row's amount: four decimals, "1.2500", with the sign in front. */
    fun amount(atomic: Long): String = XmrAmount.format(atomic, minDecimals = 4, maxDecimals = 4)

    fun signed(record: TxRecord, chainHeight: Long = 0L): String {
        val sign = if (record.direction == TxDirection.SENT) "-" else "+"
        return sign + amount(record.amountAtomic)
    }

    fun usd(atomic: Long, usdPerXmr: Double): String =
        if (usdPerXmr <= 0.0) "\u2014" else Usd.format(XmrAmount.toUsd(atomic, usdPerXmr))

    fun usdSigned(record: TxRecord, usdPerXmr: Double): String {
        if (usdPerXmr <= 0.0) return "\u2014"
        val value = Usd.format(XmrAmount.toUsd(record.amountAtomic, usdPerXmr))
        return if (record.direction == TxDirection.SENT) "-$value" else "+$value"
    }

    fun block(height: Long): String = if (height <= 0L) "\u2014" else Numbers.grouped(height)

    /** "48Bq7x…9kM2": the head and tail a person can eyeball. */
    fun shortAddress(address: String): String = when {
        address.isBlank() -> "\u2014"
        address.length <= 14 -> address
        else -> address.take(6) + "\u2026" + address.takeLast(4)
    }

    fun shortTxid(txid: String): String = if (txid.length <= 14) txid else txid.take(8) + "\u2026" + txid.takeLast(6)

    /** "2m ago", the right column of an activity row. */
    fun age(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (timestampMs <= 0L) return "\u2014"
        val seconds = ((nowMs - timestampMs) / 1000L).coerceAtLeast(0L)
        return when {
            seconds < 45L -> "now"
            seconds < 3_600L -> "${seconds / 60L}m ago"
            seconds < 86_400L -> "${seconds / 3_600L}h ago"
            seconds < 7 * 86_400L -> "${seconds / 86_400L}d ago"
            else -> stamp(timestampMs)
        }
    }

    /** "2025-05-20 14:37", used in the full activity list. */
    fun stamp(timestampMs: Long): String {
        if (timestampMs <= 0L) return "\u2014"
        return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(timestampMs))
    }

    fun stage(stage: TxStage): String = when (stage) {
        TxStage.PENDING -> "PENDING"
        TxStage.LOCKED -> "LOCKED"
        TxStage.UNLOCKED -> "UNLOCKED"
    }

    /** The state column of a journal row. */
    fun stage(record: TxRecord, chainHeight: Long): String =
        if (record.unconfirmed) "NOT CONFIRMED" else stage(record.stage(chainHeight))

    fun priorityLabel(priority: WalletEngine.Priority): String = when (priority) {
        WalletEngine.Priority.LOW -> "Slow"
        WalletEngine.Priority.HIGH -> "Fast"
        else -> "Normal"
    }
}
