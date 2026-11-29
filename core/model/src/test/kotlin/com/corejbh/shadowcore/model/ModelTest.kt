package com.corejbh.shadowcore.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MinerTransitionsTest {

    @Test
    fun startOnlyFromIdleOrError() {
        assertEquals(MinerState.STARTING, MinerTransitions.startRequested(MinerState.IDLE))
        assertEquals(MinerState.STARTING, MinerTransitions.startRequested(MinerState.ERROR))
        assertNull(MinerTransitions.startRequested(MinerState.STARTING))
        assertNull(MinerTransitions.startRequested(MinerState.MINING))
        assertNull(MinerTransitions.startRequested(MinerState.STOPPING))
    }

    @Test
    fun aSecondStartWhileRunningIsRefused() {
        var state = MinerState.IDLE
        state = MinerTransitions.startRequested(state)!!
        state = MinerTransitions.startSucceeded(state)!!
        assertEquals(MinerState.MINING, state)
        assertNull(MinerTransitions.startRequested(state))
    }

    @Test
    fun stopIsForwardOnlyAndFinishesIdle() {
        var state = MinerState.MINING
        state = MinerTransitions.stopRequested(state)!!
        assertEquals(MinerState.STOPPING, state)
        assertNull(MinerTransitions.stopRequested(state))
        state = MinerTransitions.stopFinished(state)!!
        assertEquals(MinerState.STOPPED, state)
        assertNull(MinerTransitions.stopFinished(state))
        assertEquals(MinerState.STARTING, MinerTransitions.startRequested(state))
    }

    @Test
    fun aStuckTransitionTimesOutToError() {
        assertEquals(MinerState.ERROR, MinerTransitions.timedOut(MinerState.STARTING))
        assertEquals(MinerState.ERROR, MinerTransitions.timedOut(MinerState.STOPPING))
        assertNull(MinerTransitions.timedOut(MinerState.MINING))
        assertNull(MinerTransitions.timedOut(MinerState.IDLE))
    }
}

class PowerGateStateTest {

    @Test
    fun coolAndPluggedIsAllOk() {
        val state = PowerGateState(temperatureC = 38.5, batteryPercent = 82, charging = true)
        assertEquals(GateVerdict.ALL_OK, state.verdict)
        assertEquals(6, state.effectiveThreads(6))
    }

    @Test
    fun fortyDegreesHalvesTheThreads() {
        val state = PowerGateState(temperatureC = 40.2, batteryPercent = 82, charging = true)
        assertEquals(GateVerdict.THROTTLED, state.verdict)
        assertEquals(3, state.effectiveThreads(6))
        assertEquals(1, state.effectiveThreads(1))
    }

    @Test
    fun fortyThreeDegreesPauses() {
        val state = PowerGateState(temperatureC = 43.0, batteryPercent = 82, charging = true)
        assertEquals(GateVerdict.PAUSED_THERMAL, state.verdict)
    }

    @Test
    fun severeThermalStatusPausesEvenWithoutAReading() {
        val state = PowerGateState(thermalStatus = ThermalStatus.SEVERE, batteryPercent = 90, charging = true)
        assertEquals(GateVerdict.PAUSED_THERMAL, state.verdict)
    }

    @Test
    fun lowBatteryPausesUnlessCharging() {
        val unplugged = PowerGateState(temperatureC = 35.0, batteryPercent = 12, charging = false)
        assertEquals(GateVerdict.PAUSED_CHARGER, unplugged.verdict)
        val allowed = unplugged.copy(chargingOnly = false)
        assertEquals(GateVerdict.PAUSED_BATTERY, allowed.verdict)
        val charging = unplugged.copy(charging = true)
        assertEquals(GateVerdict.ALL_OK, charging.verdict)
    }

    @Test
    fun powerSavePauses() {
        val state = PowerGateState(temperatureC = 35.0, batteryPercent = 80, charging = true, powerSaveMode = true)
        assertEquals(GateVerdict.PAUSED_POWER_SAVE, state.verdict)
    }
}

class ModelTextTest {

    @Test
    fun clockShowsHoursOnlyWhenThereAreHours() {
        assertEquals("00:43", DurationText.clock(43))
        assertEquals("01:47:14", DurationText.clock(6434))
        assertEquals("00:00", DurationText.clock(-5))
    }

    @Test
    fun snapshotDashIsNotAZero() {
        assertEquals("\u2014", MiningSnapshot().lastShareLabel)
        assertEquals("00:41", MiningSnapshot(lastShareSeconds = 41).lastShareLabel)
    }

    @Test
    fun threadsAreClampedToTheDevice() {
        assertEquals(6, MinerConfig.clampThreads(9, 6))
        assertEquals(1, MinerConfig.clampThreads(0, 6))
        assertEquals(32, MinerConfig.clampThreads(64, 64))
    }

    @Test
    fun restrictedPeersFallBackToAnHonestLabel() {
        assertEquals("N/A (restricted)", ChainSnapshot().peersLabel)
        assertEquals("N/A (restricted)", ChainSnapshot(outgoingConnections = 0, incomingConnections = 0).peersLabel)
        assertEquals("32 out \u00B7 11 in", ChainSnapshot(outgoingConnections = 32, incomingConnections = 11).peersLabel)
    }

    @Test
    fun chainSyncPercentIsBounded() {
        assertEquals(100, ChainSnapshot(height = 100, targetHeight = 100).syncPercent)
        assertEquals(50, ChainSnapshot(height = 50, targetHeight = 100).syncPercent)
        assertEquals(0, ChainSnapshot().syncPercent)
    }
}
