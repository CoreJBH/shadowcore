package com.corejbh.shadowcore.wallet

import org.junit.Assert.assertEquals
import org.junit.Test

class WalletFormatTest {

    private val address = "48Bq7xAbCdEfGhIjKlMnOpQrStUvWxYz9kM2"
    private val sent = TxRecord(
        txid = "a".repeat(64),
        direction = TxDirection.SENT,
        amountAtomic = 420_000_000_000L,
        feeAtomic = 30_000_000L,
        createdAtEpochMs = 1_764_000_000_000L,
        createdHeight = 3_304_000L,
        counterparty = "4A4kAbCdEfGhIjKlMnOpQrStUvWxYzLz8r",
    )

    @Test
    fun theHeroFigureHasSixFixedDecimals() {
        assertEquals("4.821500", WalletFormat.balance(4_821_500_000_000L))
        assertEquals("0.000000", WalletFormat.balance(0L))
        assertEquals("0.000030", WalletFormat.balance(30_000_000L))
    }

    @Test
    fun rowsUseFourDecimalsAndASign() {
        assertEquals("0.4200", WalletFormat.amount(420_000_000_000L))
        assertEquals("-0.4200", WalletFormat.signed(sent))
        assertEquals(
            "+1.2500",
            WalletFormat.signed(sent.copy(direction = TxDirection.RECEIVED, amountAtomic = 1_250_000_000_000L)),
        )
    }

    @Test
    fun usdFollowsTheQuote() {
        assertEquals("$795.55", WalletFormat.usd(4_821_500_000_000L, 165.0))
        assertEquals("-$69.30", WalletFormat.usdSigned(sent, 165.0))
        assertEquals("\u2014", WalletFormat.usd(1_000_000_000_000L, 0.0))
        assertEquals("\u2014", WalletFormat.usdSigned(sent, 0.0))
    }

    @Test
    fun addressesAreShortenedSymmetrically() {
        assertEquals("48Bq7x\u20269kM2", WalletFormat.shortAddress(address))
        assertEquals("4abc", WalletFormat.shortAddress("4abc"))
        assertEquals("\u2014", WalletFormat.shortAddress(""))
        assertEquals("aaaaaaaa\u2026aaaaaa", WalletFormat.shortTxid("a".repeat(64)))
    }

    @Test
    fun blocksAreGrouped() {
        assertEquals("3,304,120", WalletFormat.block(3_304_120))
        assertEquals("\u2014", WalletFormat.block(0))
    }

    @Test
    fun ageUsesTheLargestUnitThatFits() {
        val now = 1_764_000_000_000L
        assertEquals("now", WalletFormat.age(now - 10_000L, now))
        assertEquals("2m ago", WalletFormat.age(now - 120_000L, now))
        assertEquals("1h ago", WalletFormat.age(now - 3_600_000L, now))
        assertEquals("3d ago", WalletFormat.age(now - 3 * 86_400_000L, now))
        assertEquals("\u2014", WalletFormat.age(0L, now))
    }

    @Test
    fun stagesHaveTheWordsTheSheetShows() {
        assertEquals("PENDING", WalletFormat.stage(TxStage.PENDING))
        assertEquals("LOCKED", WalletFormat.stage(TxStage.LOCKED))
        assertEquals("UNLOCKED", WalletFormat.stage(TxStage.UNLOCKED))
    }

    @Test
    fun prioritiesReadAsSlowNormalFast() {
        assertEquals("Slow", WalletFormat.priorityLabel(WalletEngine.Priority.LOW))
        assertEquals("Normal", WalletFormat.priorityLabel(WalletEngine.Priority.DEFAULT))
        assertEquals("Normal", WalletFormat.priorityLabel(WalletEngine.Priority.MEDIUM))
        assertEquals("Fast", WalletFormat.priorityLabel(WalletEngine.Priority.HIGH))
    }
}
