package com.corejbh.shadowcore.ui.mine

import com.corejbh.shadowcore.model.PoolTlsStatus
import com.corejbh.shadowcore.model.PoolHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The eight pool-certificate badges. Each test names one badge and the exact
 * inputs that produce it, because this table is what the POOL card, the header
 * chip and the START gate all read.
 */
class PoolPinStateTest {

    private fun state(
        poolTls: Boolean = true,
        pinEnabled: Boolean = true,
        pinStored: Boolean = true,
        pinHost: String = "pool.example",
        poolHost: String = "pool.example",
        engineTls: PoolTlsStatus? = null,
    ) = PoolPinState.of(poolTls, pinEnabled, pinStored, pinHost, poolHost, engineTls)

    @Test
    fun plaintextPoolWithNoPinIsNoTls() {
        val result = state(poolTls = false, pinEnabled = false, pinStored = false, pinHost = "")
        assertEquals(PoolPinState.NoTls, result)
        assertEquals("NO TLS", result.badge)
        assertFalse(result.blocksStart)
    }

    @Test
    fun plaintextPoolWithAStoredPinIsNoTlsPinIdle() {
        val result = state(poolTls = false)
        assertEquals(PoolPinState.NoTlsPinIdle, result)
        assertEquals("NO TLS \u00B7 PIN IDLE", result.badge)
        assertFalse(result.blocksStart)
    }

    @Test
    fun tlsPoolWithoutAPinIsUnpinnedAndBlocksStart() {
        val result = state(pinStored = false)
        assertEquals(PoolPinState.Unpinned, result)
        assertEquals("UNPINNED", result.badge)
        assertTrue(result.blocksStart)
    }

    @Test
    fun aPinThatIsSwitchedOffCountsAsNoPin() {
        val result = state(pinEnabled = false)
        assertEquals(PoolPinState.Unpinned, result)
        assertTrue(result.blocksStart)
    }

    @Test
    fun pinForThisHostWithoutAnEngineVerdictIsNotVerified() {
        val noReport = state(engineTls = null)
        assertEquals("PIN SET \u00B7 NOT VERIFIED", noReport.badge)
        assertFalse(noReport.verified)
        assertFalse(noReport.blocksStart)

        val reported = state(engineTls = PoolTlsStatus.UNVERIFIED)
        assertEquals(PoolPinState.PinSetNotVerified, reported)
    }

    @Test
    fun aPinnedHandshakeTheEngineCompletedIsVerified() {
        val result = state(engineTls = PoolTlsStatus.VERIFIED)
        assertEquals(PoolPinState.PinnedVerified, result)
        assertEquals("PINNED & VERIFIED", result.badge)
        assertTrue(result.verified)
        assertFalse(result.blocksStart)
    }

    @Test
    fun aDifferentCertificateIsAMismatchAndBlocksStart() {
        val result = state(engineTls = PoolTlsStatus.MISMATCH)
        assertEquals(PoolPinState.PinMismatch, result)
        assertEquals("PIN MISMATCH \u2014 BLOCKED", result.badge)
        assertTrue(result.blocksStart)
    }

    @Test
    fun aPinCapturedForAnotherHostIsNeverReused() {
        val result = state(pinHost = "old.example", poolHost = "new.example")
        assertEquals(PoolPinState.PinOtherHost, result)
        assertEquals("PIN SET \u00B7 OTHER HOST", result.badge)
        assertTrue(result.blocksStart)
    }

    @Test
    fun aFailedHandshakeIsItsOwnBadge() {
        val result = state(engineTls = PoolTlsStatus.FAILED)
        assertEquals(PoolPinState.TlsFailed, result)
        assertEquals("TLS FAILED", result.badge)
        // A failure is not a verdict about the pin: the user may retry.
        assertFalse(result.blocksStart)
    }

    @Test
    fun anOffVerdictOnATlsPoolIsTreatedAsNotProven() {
        assertEquals(PoolPinState.PinSetNotVerified, state(engineTls = PoolTlsStatus.OFF))
    }

    @Test
    fun hostComparisonIgnoresSchemePortAndCase() {
        assertTrue(PoolHost.same("stratum+ssl://Pool.Example:3333", "pool.example"))
        assertTrue(PoolHost.same(" POOL.example ", "pool.example:443"))
        assertFalse(PoolHost.same("pool.example", "pool.example.org"))
        assertFalse(PoolHost.same("", ""))
    }

    @Test
    fun engineContractNamesRoundTrip() {
        assertEquals(PoolTlsStatus.VERIFIED, PoolTlsStatus.parse("verified"))
        assertEquals(PoolTlsStatus.MISMATCH, PoolTlsStatus.parse("MISMATCH"))
        assertEquals(PoolTlsStatus.OFF, PoolTlsStatus.parse("OFF"))
        assertNull(PoolTlsStatus.parse(null))
        assertNull(PoolTlsStatus.parse(""))
        assertNull(PoolTlsStatus.parse("SOMETHING"))
    }
}
