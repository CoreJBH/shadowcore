package com.corejbh.shadowcore.miner.jni

import com.corejbh.shadowcore.model.EngineKind
import com.corejbh.shadowcore.model.GateVerdict
import com.corejbh.shadowcore.model.MinerState
import com.corejbh.shadowcore.model.StopReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineJsonTest {

    private val sample = """
        {"state":"MINING","hashrateHs":412.3,"hashrateHs60":398.1,"hashrateHs15m":0.0,
         "accepted":3,"rejected":1,"totalShares":4,"hashesTotal":1048576,
         "difficulty":60000,"activeThreads":6,"jitActive":true,"execMemMode":0,
         "algo":"rx/0","pool":"pool.supportxmr.com:3333","uptimeSec":128}
    """.trimIndent()

    @Test
    fun readsTheNativeContract() {
        val stats = EngineJson.parse(sample)
        assertEquals(MinerState.MINING, stats.state)
        assertEquals(412.3, stats.hashrateHs!!, 0.0001)
        assertEquals(398.1, stats.hashrateHs60!!, 0.0001)
        assertNull("0.0 means no sample yet, not a measured zero", stats.hashrateHs15m)
        assertEquals(3, stats.accepted)
        assertEquals(1, stats.rejected)
        assertEquals(4, stats.totalShares)
        assertEquals(1_048_576, stats.hashesTotal)
        assertEquals(60_000, stats.difficulty)
        assertEquals(6, stats.activeThreads)
        assertTrue(stats.jitActive)
        assertEquals(0, stats.execMemMode)
        assertEquals("rx/0", stats.algo)
        assertEquals("pool.supportxmr.com:3333", stats.pool)
        assertEquals(128, stats.uptimeSec)
        assertEquals(EngineKind.NATIVE, stats.engine)
    }

    @Test
    fun connectingStateAndMissingNumbersAreHonest() {
        val stats = EngineJson.parse("""{"state":"CONNECTING","accepted":0}""")
        assertEquals(MinerState.CONNECTING, stats.state)
        assertNull(stats.hashrateHs)
        assertEquals(0, stats.activeThreads)
        // No "tls" key means the engine did not report one; the UI must not
        // read that as OFF.
        assertNull(stats.tls)
    }

    @Test
    fun readsTheTlsVerdictIncludingAMismatch() {
        val pinned = EngineJson.parse(sample.replace("\"uptimeSec\"", "\"tls\":\"VERIFIED\",\"uptimeSec\""))
        assertEquals(com.corejbh.shadowcore.model.PoolTlsStatus.VERIFIED, pinned.tls)

        val blocked = EngineJson.parse(sample.replace("\"uptimeSec\"", "\"tls\":\"MISMATCH\",\"uptimeSec\""))
        assertEquals(com.corejbh.shadowcore.model.PoolTlsStatus.MISMATCH, blocked.tls)

        val plain = EngineJson.parse(sample.replace("\"uptimeSec\"", "\"tls\":\"OFF\",\"uptimeSec\""))
        assertEquals(com.corejbh.shadowcore.model.PoolTlsStatus.OFF, plain.tls)
    }

    @Test
    fun theSnapshotCarriesTheTlsVerdictToTheScreen() {
        val json = sample.replace("\"uptimeSec\"", "\"tls\":\"VERIFIED\",\"uptimeSec\"")
        val snapshot = EngineJson.toSnapshot(json)
        assertEquals(com.corejbh.shadowcore.model.PoolTlsStatus.VERIFIED, snapshot.tls)
    }

    @Test
    fun aBrokenLineKeepsThePreviousValueRatherThanZero() {
        val previous = EngineJson.parse(sample)
        val stats = EngineJson.parse("{not json", previous = previous)
        assertEquals(MinerState.MINING, stats.state)
        assertEquals(412.3, stats.hashrateHs!!, 0.0001)
    }

    @Test
    fun theSnapshotFileCarriesGatesAndStopReason() {
        val file = """
            {"state":"STOPPED","hashrateHs":0.0,"accepted":7,"rejected":0,
             "activeThreads":0,"jitActive":false,"execMemMode":2,"uptimeSec":0,
             "engine":"simulated","peak":612.4,"last_share_s":41,
             "lastError":"","stop":"THERMAL",
             "power":{"temp_c":43.2,"thermal":"SEVERE","batt":82,"charging":true,
                      "stop_below20":true,"charging_only":true,"power_save":false}}
        """.trimIndent()
        val snapshot = EngineJson.fromFile(file)
        assertEquals(MinerState.STOPPED, snapshot.state)
        assertEquals(EngineKind.SIMULATED, snapshot.engine)
        assertEquals(612.4, snapshot.peakHashrate!!, 0.0001)
        assertEquals(41L, snapshot.lastShareSeconds)
        assertEquals(StopReason.THERMAL, snapshot.stopReason)
        assertEquals(43.2, snapshot.power.temperatureC!!, 0.0001)
        assertEquals(GateVerdict.PAUSED_THERMAL, snapshot.power.verdict)
        assertEquals(7, snapshot.accepted)
    }

    @Test
    fun jitBadgeFollowsExecMemMode() {
        assertEquals(com.corejbh.shadowcore.model.ExecBadge.JIT, EngineJson.fromFile(sample).execBadge)
        val wx = sample.replace("\"jitActive\":true", "\"jitActive\":false").replace("\"execMemMode\":0", "\"execMemMode\":1")
        assertEquals(com.corejbh.shadowcore.model.ExecBadge.INTERPRETER, EngineJson.fromFile(wx).execBadge)
        val blocked = sample.replace("\"jitActive\":true", "\"jitActive\":false").replace("\"execMemMode\":0", "\"execMemMode\":2")
        assertEquals(com.corejbh.shadowcore.model.ExecBadge.BLOCKED, EngineJson.fromFile(blocked).execBadge)
    }
}

class SimulatedEngineTest {

    @Test
    fun startConnectsThenMinesAndStops() {
        val engine = SimulatedEngine()
        assertEquals("", engine.start("stratum+tcp://p2pool.io:3333", "", "shadowcore", 2, true, "/tmp", ""))
        assertTrue(engine.isMining() == false)
        Thread.sleep(2_500)
        val stats = EngineJson.parse(engine.stats())
        assertEquals(MinerState.MINING, stats.state)
        assertEquals(EngineKind.SIMULATED, stats.engine)
        assertNotNull(stats.hashrateHs)
        assertEquals(2, stats.activeThreads)
        assertTrue(engine.isMining())
        assertTrue(engine.stop())
        val stopped = EngineJson.parse(engine.stats())
        assertEquals(MinerState.STOPPED, stopped.state)
    }

    @Test
    fun aBadPoolUrlIsRefusedWithAMessage() {
        val engine = SimulatedEngine()
        val error = engine.start("p2pool.io:3333", "", "x", 1, true, "/tmp", "")
        assertTrue(error.isNotEmpty())
        assertFalse(engine.isMining())
    }
}
