package com.corejbh.shadowcore.wallet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class XmrAmountTest {

    @Test
    fun parsesPlainAndGroupedAmounts() {
        assertEquals(1_000_000_000_000L, XmrAmount.parse("1"))
        assertEquals(420_000_000_000L, XmrAmount.parse("0.42"))
        assertEquals(420_000_000_000L, XmrAmount.parse(" 0.42 "))
        assertEquals(1_250_000_000_000_000L, XmrAmount.parse("1,250"))
        assertEquals(1L, XmrAmount.parse("0.000000000001"))
        assertEquals(4_821_500_000_000L, XmrAmount.parse("4.8215"))
    }

    @Test
    fun refusesAmountsThatWouldBeRoundedOrGuessed() {
        assertNull(XmrAmount.parse(""))
        assertNull(XmrAmount.parse("   "))
        assertNull(XmrAmount.parse("abc"))
        assertNull(XmrAmount.parse("-1"))
        assertNull(XmrAmount.parse("+1"))
        assertNull(XmrAmount.parse("0"))
        assertNull(XmrAmount.parse("0.0000000000001"))
        assertNull(XmrAmount.parse("1e12"))
        assertNull(XmrAmount.parse("999999999999999"))
        assertNull(XmrAmount.parse("0.123456789012345"))
    }

    @Test
    fun formatsWithABoundedNumberOfDecimals() {
        assertEquals("1.000000", XmrAmount.format(1_000_000_000_000L, 6, 6))
        assertEquals("0.000030", XmrAmount.format(30_000_000L, 6, 6))
        assertEquals("4.8215", XmrAmount.format(4_821_500_000_000L, 1, 12))
        assertEquals("0.000000000001", XmrAmount.format(1L, 1, 12))
    }

    @Test
    fun usdIsADisplayEstimate() {
        val usd = XmrAmount.toUsd(4_821_500_000_000L, 165.0)
        assertEquals("795.55", String.format(java.util.Locale.US, "%.2f", usd))
        assertEquals(0.0, XmrAmount.toUsd(1_000_000_000_000L, 0.0), 0.0)
        assertEquals(0.0, XmrAmount.toUsd(1_000_000_000_000L, Double.NaN), 0.0)
    }

    @Test
    fun maxSpendableKeepsTheFeeBack() {
        assertEquals(4_800_000_000_000L, XmrAmount.maxSpendable(4_830_000_000_000L, 30_000_000_000L))
        assertEquals(0L, XmrAmount.maxSpendable(10_000_000L, 30_000_000L))
        assertTrue(XmrAmount.covers(1_000_000_000_000L, 20_000_000_000L, 1_020_000_000_000L))
        assertTrue(!XmrAmount.covers(1_000_000_000_000L, 20_000_000_000L, 1_000_000_000_000L))
    }

    @Test
    fun conversionsNeverPassThroughADouble() {
        // 0.1 XMR is exactly 1e11 atomic; a Double round-trip would drift.
        val atomic = XmrAmount.parse("0.1")!!
        assertEquals(100_000_000_000L, atomic)
        assertEquals(BigDecimal("0.1"), BigDecimal.valueOf(atomic).movePointLeft(12).stripTrailingZeros())
    }
}
