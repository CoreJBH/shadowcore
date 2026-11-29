package com.corejbh.shadowcore.wallet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The generated table is shared with the native PoC; these pin its shape. */
class RestoreHeightsTest {

    @Test
    fun monthTableStartsAt2016AndOnlyGrows() {
        val keys = RestoreHeights.monthKeys()
        assertEquals("2016-01", keys.first())
        assertEquals("2026-11", keys.last())
        assertEquals(131, keys.size)
        val heights = keys.map { key ->
            RestoreHeights.exactMonthHeight(key.substringBefore('-').toInt(), key.substringAfter('-').toInt())!!
        }
        heights.zipWithNext().forEach { (a, b) -> assertTrue("heights must increase: $a -> $b", b > a) }
    }

    @Test
    fun knownMonthsMatchTheNativeTable() {
        assertEquals(892866L, RestoreHeights.forMonth(2016, 1))
        assertEquals(2307078L, RestoreHeights.forMonth(2021, 3))
        assertEquals(3051991L, RestoreHeights.forMonth(2024, 1))
        assertEquals(3796486L, RestoreHeights.forMonth(2026, 11))
    }

    @Test
    fun marginIsOneDayOfBlocksAndNeverNegative() {
        assertEquals(892866L - 720L, RestoreHeights.withMargin(892866L))
        assertEquals(0L, RestoreHeights.withMargin(100L))
    }

    @Test
    fun unknownMonthFallsBackToTheYearThenToTheNewestBlock() {
        // A month the table does not carry falls back to the year's first block.
        assertEquals(3577881L, RestoreHeights.forMonth(2026, 12))
        // Before the table starts, scanning starts at genesis.
        assertEquals(0L, RestoreHeights.forMonth(2015, 12))
        // A year without a yearly entry uses the newest height the app knows.
        assertEquals(RestoreHeights.newestHeight(), RestoreHeights.forMonth(2030, 1))
    }

    @Test
    fun newestHeightIsTheLastMonth() {
        assertEquals(3796486L, RestoreHeights.newestHeight())
        assertNull(RestoreHeights.exactMonthHeight(2027, 1))
    }
}
