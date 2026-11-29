package com.corejbh.shadowcore.wallet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WalletMetaTest {

    @Test
    fun roundTripsEveryField() {
        val meta = WalletMeta(
            name = "../odd name",
            network = WalletNetwork.TESTNET,
            address = "4" + "A".repeat(94),
            createdAtEpochMs = 1_764_000_000_000L,
            restoreHeight = 3_300_000L,
            passphrase = true,
            seedBackedUp = true,
            subaddresses = listOf(SubaddressMeta(0, "Primary"), SubaddressMeta(2, "Savings")),
        )
        val decoded = WalletMetaCodec.decode(WalletMetaCodec.encode(meta))
        assertEquals(meta, decoded)
    }

    @Test
    fun defaultsAreSafeForAWalletWithNoSubaddresses() {
        val decoded = WalletMetaCodec.decode("""{"v":1,"name":"shadowcore"}""")
        assertEquals(WalletMeta.DEFAULT_NAME, decoded!!.name)
        assertEquals(WalletNetwork.MAINNET, decoded.network)
        assertEquals(listOf(SubaddressMeta(0, "Primary")), decoded.subaddresses)
        assertFalse(decoded.passphrase)
        assertFalse(decoded.seedBackedUp)
    }

    @Test
    fun aBrokenDocumentIsNullNotAGuess() {
        assertNull(WalletMetaCodec.decode(""))
        assertNull(WalletMetaCodec.decode("not json"))
        assertNull(WalletMetaCodec.decode("[]"))
    }

    @Test
    fun networkLabelsSurviveAnUnknownValue() {
        assertEquals(WalletNetwork.TESTNET, WalletNetwork.of("TESTNET"))
        assertEquals(WalletNetwork.MAINNET, WalletNetwork.of("STAGENET"))
        assertEquals(WalletNetwork.MAINNET, WalletNetwork.of(""))
        assertEquals(0, WalletNetwork.MAINNET.jniValue)
        assertEquals(1, WalletNetwork.TESTNET.jniValue)
    }

    @Test
    fun theSeedIsNotPartOfTheMetadata() {
        val fields = WalletMeta::class.java.declaredFields.map { it.name.lowercase() }
        assertTrue(fields.none { it.contains("seed") && !it.contains("backed") })
    }
}
