package com.corejbh.shadowcore.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * The pin formats the settings screen accepts and refuses. The engine hashes the
 * whole certificate, so a Node-style SPKI pin must be rejected rather than
 * converted: a silently rewritten digest would look verified while checking
 * something else.
 */
class PoolCertificateProbeTest {

    private val digestHex = "9f" + "0a".repeat(31)
    private val spkiBase64 = Base64.getEncoder().withoutPadding().encodeToString(ByteArray(32) { it.toByte() })

    @Test
    fun aSixtyFourHexDigestIsAcceptedAndLowercased() {
        assertEquals(digestHex, PoolCertificateProbe.normalizePinHex(digestHex.uppercase()))
        assertEquals(digestHex, PoolCertificateProbe.normalizePinHex("  $digestHex "))
    }

    @Test
    fun anythingThatIsNotSixtyFourHexIsRefused() {
        assertNull(PoolCertificateProbe.normalizePinHex(""))
        assertNull(PoolCertificateProbe.normalizePinHex(digestHex.dropLast(1)))
        assertNull(PoolCertificateProbe.normalizePinHex(digestHex + "00"))
        assertNull(PoolCertificateProbe.normalizePinHex(digestHex.dropLast(2) + "zz"))
        // Colons are a common way to write a fingerprint; converting them would
        // be a silent rewrite, so they are refused instead.
        assertNull(PoolCertificateProbe.normalizePinHex("9f:0a" + "0a".repeat(29)))
    }

    @Test
    fun anSpkiBase64PinIsRecognised() {
        assertTrue(PoolCertificateProbe.isSpkiPin(spkiBase64))
        assertTrue(PoolCertificateProbe.isSpkiPin("sha256/$spkiBase64".substringAfter('/')))
        assertFalse(PoolCertificateProbe.isSpkiPin(digestHex))
        assertFalse(PoolCertificateProbe.isSpkiPin("not a pin"))
    }

    @Test
    fun theRejectionSaysWhatTheEngineActuallyCompares() {
        assertTrue(PoolCertificateProbe.SPKI_REJECTION.contains("SPKI"))
        assertTrue(PoolCertificateProbe.SPKI_REJECTION.contains("certificate's own SHA-256"))
    }

    @Test
    fun hexEncodingIsLowercaseAndFixedWidth() {
        assertEquals("00010aff", PoolCertificateProbe.hex(byteArrayOf(0, 1, 10, -1)))
        assertEquals(64, PoolCertificateProbe.hex(ByteArray(32)).length)
    }

    @Test
    fun shortPinKeepsTwelveCharacters() {
        assertEquals("0123456789ab\u2026", PoolCertificateProbe.shortPin("0123456789abcdef"))
        assertEquals("abc", PoolCertificateProbe.shortPin("abc"))
    }
}
