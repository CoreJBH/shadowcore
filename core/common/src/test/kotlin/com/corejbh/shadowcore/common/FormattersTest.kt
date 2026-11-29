package com.corejbh.shadowcore.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class FormattersTest {

    @Test
    fun hashrateKeepsTheUnitTheValueDeserves() {
        assertEquals("612" to "H/s", Hashrate.split(612.4))
        assertEquals("5.42" to "GH/s", Hashrate.split(5_420_000_000.0))
        assertEquals("12.5" to "kH/s", Hashrate.split(12_500.0))
        assertEquals("\u2014" to "H/s", Hashrate.split(null))
        assertEquals("0" to "H/s", Hashrate.split(0.0))
    }

    @Test
    fun usdUsesDotAndTwoDecimals() {
        assertEquals("$412.80", Usd.format(412.8))
        assertEquals("$1,234.50", Usd.format(1234.5))
        assertEquals("$0.013", Usd.precise(0.013))
        assertEquals("$0.0002", Usd.precise(0.000153))
        assertEquals("\u2014", Usd.format(null))
    }

    @Test
    fun usdCompactUsesMarketSuffixes() {
        assertEquals("184.2 M", Usd.compact(184_200_000.0))
        assertEquals("7.68 B", Usd.compact(7_680_000_000.0))
        assertEquals("412.80", Usd.compact(412.8))
    }

    @Test
    fun feeIsTrimmedNotRounded() {
        assertEquals("0.000032", Xmr.formatAtomic(32_000_000L))
        assertEquals("0.6000", Xmr.formatAtomic(600_000_000_000L, minDecimals = 4))
        assertEquals("1", Xmr.format(BigDecimal.ONE, minDecimals = 0))
    }

    @Test
    fun difficultyIsGroupedInThousands() {
        assertEquals("421.6" to "G", Difficulty.split("421600000000"))
        assertEquals("1.2" to "M", Difficulty.split("1200000"))
        assertEquals("812" to "", Difficulty.split("812"))
    }

    @Test
    fun bytesUseSiUnits() {
        assertEquals("847 B", ByteText.format(847))
        assertEquals("1.60 kB", ByteText.format(1600))
        assertEquals("18.8 MB", ByteText.format(18_800_000))
        assertEquals("1.04 GB", ByteText.format(1_040_000_000))
    }

    @Test
    fun percentIsSignedWithAnArrow() {
        assertEquals("\u25B2 2.4%", Percent.signed(2.42))
        assertEquals("\u25BC 0.9%", Percent.signed(-0.9))
        assertEquals("\u2014", Percent.signed(null))
    }

    @Test
    fun numbersAreGroupedInUsStyle() {
        assertEquals("3,342,118", Numbers.grouped(3_342_118L))
    }

    @Test
    fun backoffDoublesAndCapsAtSixty() {
        assertEquals(listOf(2, 4, 8, 16, 32, 60, 60), (0..6).map { Backoff.seconds(it) })
    }

    @Test
    fun addressCheckAccepts95And106AndRefusesATypo() {
        val standard = "4" + "A".repeat(94)
        val integrated = "4" + "B".repeat(105)
        assertTrue(MoneroAddress.isPlausible(standard))
        assertTrue(MoneroAddress.isPlausible(integrated))
        assertFalse(MoneroAddress.isPlausible(""))
        assertFalse(MoneroAddress.isPlausible("4" + "A".repeat(93)))
        assertFalse(MoneroAddress.isPlausible("3" + "A".repeat(94)))
        assertFalse(MoneroAddress.isPlausible("4" + "0".repeat(94)))
    }

    @Test
    fun elideKeepsBothEnds() {
        assertEquals("8f2a\u2026c019", Text.elideMiddle("8f2a00000000000000000000000000000000000000000000000000000000c019", 4, 4))
        assertEquals("short", Text.elideMiddle("short"))
    }
}
