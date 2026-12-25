package com.corejbh.shadowcore.wallet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TxJournalTest {

    private fun record(
        txid: String = "a".repeat(64),
        direction: TxDirection = TxDirection.SENT,
        amount: Long = 420_000_000_000L,
        height: Long = 3_304_000L,
        at: Long = 1_764_000_000_000L,
        peer: String = "4" + "A".repeat(94),
    ) = TxRecord(
        txid = txid,
        direction = direction,
        amountAtomic = amount,
        feeAtomic = 30_000_000L,
        createdAtEpochMs = at,
        createdHeight = height,
        counterparty = peer,
    )

    @Test
    fun roundTripsThroughTheVaultDocument() {
        val records = listOf(record(), record(direction = TxDirection.RECEIVED, peer = ""))
        val decoded = TxJournalCodec.decode(TxJournalCodec.encode(records))
        assertEquals(records, decoded)
    }

    @Test
    fun anUnconfirmedPaymentKeepsThatMarkAndNeverCountsConfirmations() {
        val unsure = record().copy(unconfirmed = true)
        assertEquals(listOf(unsure), TxJournalCodec.decode(TxJournalCodec.encode(listOf(unsure))))
        assertEquals(TxStage.PENDING, unsure.stage(unsure.createdHeight + 500))
        assertEquals("NOT CONFIRMED", WalletFormat.stage(unsure, unsure.createdHeight + 500))
    }

    @Test
    fun aBrokenDocumentIsAnEmptyJournal() {
        assertEquals(emptyList<TxRecord>(), TxJournalCodec.decode(""))
        assertEquals(emptyList<TxRecord>(), TxJournalCodec.decode("{"))
        assertTrue(TxJournalCodec.decode("[]").isEmpty())
    }

    @Test
    fun trimsNewestFirstAndCapsGrowth() {
        val records = (0 until 250).map { index ->
            record(txid = index.toString(), at = index * 1_000L, height = 3_000_000L + index)
        }
        val trimmed = TxJournalCodec.trim(records, limit = 200)
        assertEquals(200, trimmed.size)
        assertEquals(249L, trimmed.first().createdAtEpochMs / 1_000L)
        assertEquals(50L, trimmed.last().createdAtEpochMs / 1_000L)
    }

    @Test
    fun aPaymentNeedsOneBlockThenTenToUnlock() {
        val sent = record(height = 3_304_000L)
        assertEquals(TxStage.PENDING, sent.stage(3_304_000L))
        assertEquals(TxStage.PENDING, sent.stage(3_304_000L))
        assertEquals(TxStage.LOCKED, sent.stage(3_304_001L))
        assertEquals(TxStage.LOCKED, sent.stage(3_304_009L))
        assertEquals(TxStage.UNLOCKED, sent.stage(3_304_010L))
    }

    @Test
    fun aJournalWithNoHeightStaysPending() {
        assertEquals(TxStage.PENDING, record(height = 0L).stage(3_304_100L))
        assertEquals(TxStage.PENDING, record(height = 3_000L).stage(0L))
    }

    @Test
    fun anUnknownCounterpartyIsLabelledHonestly() {
        assertEquals("Shielded / Private", record(peer = "").counterpartyLabel)
        assertEquals("4AAAA", record(peer = "4AAAA").counterpartyLabel)
    }
}
