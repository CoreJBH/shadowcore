package com.corejbh.shadowcore.wallet

import com.corejbh.shadowcore.data.settings.AppSettings
import com.corejbh.shadowcore.model.TransportKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WalletLinksTest {

    private val nodeSettings = AppSettings(
        nodeHost = "node.moneroworld.com",
        nodePort = 18089,
        nodeTls = true,
        transport = TransportKind.DIRECT,
        torHost = "127.0.0.1",
        torPort = 9050,
    )

    @Test
    fun theWalletFollowsTheNodeTabByDefault() {
        val endpoint = WalletLinks.walletEndpoint(nodeSettings)
        assertEquals("node.moneroworld.com", endpoint.host)
        assertEquals(18089, endpoint.port)
        assertTrue(endpoint.tls)
        assertTrue(endpoint.followed)
        assertEquals("https://node.moneroworld.com:18089", endpoint.url)
        assertEquals("node.moneroworld.com:18089", endpoint.label)
    }

    @Test
    fun theNodeTabsTorReachesTheWalletToo() {
        val tor = nodeSettings.copy(transport = TransportKind.TOR, nodeHost = "abc.onion", nodeTls = false)
        val endpoint = WalletLinks.walletEndpoint(tor)
        assertEquals(TransportKind.TOR, endpoint.transport)
        assertTrue(endpoint.onion)
        assertEquals("127.0.0.1:9050", WalletLinks.proxy(tor))
        assertEquals("http://abc.onion:18089", endpoint.url)
        assertNull(WalletLinks.endpointProblem(tor))
    }

    @Test
    fun anOnionWithoutTorIsReportedNotSilentlyDirect() {
        val broken = nodeSettings.copy(nodeHost = "abc.onion", transport = TransportKind.DIRECT)
        assertEquals("A .onion node needs TOR / ORBOT.", WalletLinks.endpointProblem(broken))
    }

    @Test
    fun aWalletOnlyNodeOverridesNodeAndProxy() {
        val override = nodeSettings.copy(
            walletNodeFollow = false,
            walletNodeHost = "wallet.local",
            walletNodePort = 18081,
            walletNodeTls = false,
            walletNodeTransport = TransportKind.TOR,
        )
        val endpoint = WalletLinks.walletEndpoint(override)
        assertEquals("wallet.local", endpoint.host)
        assertEquals(18081, endpoint.port)
        assertFalse(endpoint.tls)
        assertFalse(endpoint.followed)
        assertEquals(TransportKind.TOR, endpoint.transport)
        assertEquals("127.0.0.1:9050", WalletLinks.proxy(override))
        assertEquals("http://wallet.local:18081", endpoint.url)
    }

    @Test
    fun anEmptyOverrideFallsBackToNode() {
        val empty = nodeSettings.copy(walletNodeFollow = false, walletNodeHost = "  ")
        val endpoint = WalletLinks.walletEndpoint(empty)
        assertTrue(endpoint.followed)
        assertEquals("node.moneroworld.com", endpoint.host)
    }

    @Test
    fun aDirectNodeHasNoProxy() {
        assertEquals("", WalletLinks.proxy(nodeSettings))
    }

    @Test
    fun autoPayoutTakesTheWalletsPrimaryAddress() {
        val address = "4" + "A".repeat(94)
        assertEquals(address, WalletLinks.poolWallet(nodeSettings, address))
        assertEquals("AUTO \u00B7 WALLET", WalletLinks.poolWalletMode(nodeSettings, address))
    }

    @Test
    fun autoPayoutNeverWipesAConfiguredAddressBeforeAWalletExists() {
        val configured = nodeSettings.copy(walletAddress = "8" + "B".repeat(94))
        assertEquals(configured.walletAddress, WalletLinks.poolWallet(configured, null))
        assertEquals(configured.walletAddress, WalletLinks.poolWallet(configured, "  "))
        assertEquals("AUTO \u00B7 NO WALLET", WalletLinks.poolWalletMode(configured, null))
    }

    @Test
    fun manualPayoutIgnoresTheWallet() {
        val manual = nodeSettings.copy(
            poolWalletAuto = false,
            walletAddress = "8" + "B".repeat(94),
        )
        assertEquals(manual.walletAddress, WalletLinks.poolWallet(manual, "4" + "A".repeat(94)))
        assertEquals("MANUAL", WalletLinks.poolWalletMode(manual, "4" + "A".repeat(94)))
    }

    @Test
    fun theDaemonFacadeAgreesWithTheLinkRules() {
        val override = nodeSettings.copy(
            walletNodeFollow = false,
            walletNodeHost = "wallet.local",
            walletNodePort = 18081,
            walletNodeTls = true,
        )
        assertEquals("https://wallet.local:18081", WalletDaemon.endpoint(override))
        assertTrue(WalletDaemon.useSsl(override))
        assertTrue(WalletDaemon.overridden(override))
        assertFalse(WalletDaemon.overridden(nodeSettings))
    }
}
