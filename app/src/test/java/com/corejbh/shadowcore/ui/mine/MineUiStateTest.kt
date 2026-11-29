package com.corejbh.shadowcore.ui.mine

import com.corejbh.shadowcore.data.settings.AppSettings
import com.corejbh.shadowcore.model.MinerState
import com.corejbh.shadowcore.model.MiningSnapshot
import com.corejbh.shadowcore.model.NetworkStats
import com.corejbh.shadowcore.model.PriceQuote
import com.corejbh.shadowcore.model.StopReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MineUiStateTest {

    @Test
    fun payoutIsHashrateOverNetworkTimesRewardPerDay() {
        val state = MineUiState(
            snapshot = MiningSnapshot(state = MinerState.MINING, hashrate10s = 600.0),
            network = NetworkStats(hashrateHs = 5_400_000_000.0),
            price = PriceQuote(usd = 400.0),
        )
        val expectedXmr = 600.0 / 5_400_000_000.0 * 0.6 * 720.0
        assertEquals(expectedXmr, state.payoutXmrPerDay!!, 1e-12)
        assertEquals(expectedXmr * 400.0, state.payoutUsdPerDay!!, 1e-9)
    }

    @Test
    fun payoutIsNullWithoutANetworkReading() {
        val state = MineUiState(snapshot = MiningSnapshot(hashrate10s = 600.0))
        assertNull(state.payoutXmrPerDay)
        assertNull(state.payoutUsdPerDay)
    }

    @Test
    fun labelsTellTheTruthAboutConnectingAndStaleSessions() {
        val connecting = MineUiState(snapshot = MiningSnapshot(state = MinerState.CONNECTING), fresh = true)
        assertEquals("CONNECTING", connecting.statusLabel)
        assertTrue(connecting.running)

        val stale = MineUiState(snapshot = MiningSnapshot(state = MinerState.MINING), fresh = false)
        assertEquals("ENGINE OFFLINE", stale.statusLabel)

        val paused = MineUiState(
            snapshot = MiningSnapshot(state = MinerState.STOPPED, stopReason = StopReason.THERMAL),
            fresh = true,
        )
        assertEquals("PAUSED \u2014 THERMAL", paused.statusLabel)
    }

    @Test
    fun plaintextStratumNeedsTheConsentSwitch() {
        val blocked = MineUiState(settings = AppSettings(poolTls = false, allowInsecureStratum = false))
        assertTrue(blocked.plaintextBlocked)
        val allowed = blocked.copy(settings = blocked.settings.copy(allowInsecureStratum = true))
        assertTrue(!allowed.plaintextBlocked)
    }

    @Test
    fun chartOnlyShowsTheSelectedWindow() {
        val history = (1..600).map { it.toDouble() }
        val state = MineUiState(history = history, range = ChartRange.OneMinute)
        assertEquals(60, state.chart.size)
        assertEquals(541.0, state.chart.first(), 0.0)
        assertEquals(600.0, state.chart.last(), 0.0)
    }
}
