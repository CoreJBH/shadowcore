package com.corejbh.shadowcore.wallet

import org.json.JSONArray
import org.json.JSONObject

enum class TxDirection { SENT, RECEIVED }

/** How settled a transaction is, derived from the wallet's own scanned height. */
enum class TxStage { PENDING, LOCKED, UNLOCKED }

/**
 * One line of the local transaction journal.
 *
 * The engine build in the JNI contract has no transfer export (no
 * `Wallet_getTransfers`), so this journal is the honest source for the ACTIVITY
 * list: every entry is a payment this device signed, with the fee, the wallet
 * height it was created at and the destination it was sent to. Nothing here is
 * invented for a transfer the app did not make.
 */
data class TxRecord(
    val txid: String,
    val direction: TxDirection,
    val amountAtomic: Long,
    val feeAtomic: Long,
    val createdAtEpochMs: Long,
    val createdHeight: Long,
    /** Empty when the counterparty is not known to this device (shielded). */
    val counterparty: String = "",
    val note: String = "",
    /**
     * The daemon never confirmed taking this payment, so it may or may not be on
     * the chain. Its height says nothing about confirmations.
     */
    val unconfirmed: Boolean = false,
) {
    /**
     * wallet2 makes a received output spendable after 10 confirmations. The
     * journal only knows the height the wallet stood at when the payment was
     * signed, so this is an estimate with the same 10-block rule, labelled as
     * such on screen.
     */
    fun stage(chainHeight: Long): TxStage {
        if (unconfirmed || createdHeight <= 0L || chainHeight <= 0L) return TxStage.PENDING
        val delta = chainHeight - createdHeight
        return when {
            delta < 1L -> TxStage.PENDING
            delta < CONFIRMATIONS -> TxStage.LOCKED
            else -> TxStage.UNLOCKED
        }
    }

    /** What the row says under the amount; never a made-up pool address. */
    val counterpartyLabel: String
        get() = when {
            counterparty.isNotBlank() -> counterparty
            direction == TxDirection.SENT -> "Shielded / Private"
            else -> "Shielded / Private"
        }

    companion object {
        const val CONFIRMATIONS = 10L
    }
}

object TxJournalCodec {
    fun encode(records: List<TxRecord>): String = JSONArray().apply {
        records.forEach { record ->
            put(
                JSONObject().apply {
                    put("txid", record.txid)
                    put("dir", record.direction.name)
                    put("amount", record.amountAtomic)
                    put("fee", record.feeAtomic)
                    put("at", record.createdAtEpochMs)
                    put("height", record.createdHeight)
                    put("peer", record.counterparty)
                    put("note", record.note)
                    if (record.unconfirmed) put("unconfirmed", true)
                },
            )
        }
    }.toString()

    fun decode(text: String): List<TxRecord> = runCatching {
        val array = JSONArray(text)
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val direction = runCatching {
                TxDirection.valueOf(item.optString("dir", TxDirection.SENT.name))
            }.getOrDefault(TxDirection.SENT)
            TxRecord(
                txid = item.optString("txid", ""),
                direction = direction,
                amountAtomic = item.optLong("amount", 0L),
                feeAtomic = item.optLong("fee", 0L),
                createdAtEpochMs = item.optLong("at", 0L),
                createdHeight = item.optLong("height", 0L),
                counterparty = item.optString("peer", ""),
                note = item.optString("note", ""),
                unconfirmed = item.optBoolean("unconfirmed", false),
            )
        }
    }.getOrDefault(emptyList())

    /** Newest first, capped so a long history cannot grow the vault forever. */
    fun trim(records: List<TxRecord>, limit: Int = 200): List<TxRecord> =
        records.sortedByDescending { it.createdAtEpochMs }.take(limit)
}
