package com.corejbh.shadowcore.security

import com.corejbh.shadowcore.data.settings.AppSettings
import com.corejbh.shadowcore.model.TransportKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class OkHttpTransportTest {

    @Test
    fun theDirectClientIsBuiltOnce() {
        val transport = OkHttpTransport { AppSettings() }
        assertSame(transport.client(TransportKind.DIRECT), transport.client(TransportKind.DIRECT))
        assertNull("DIRECT must not go through a proxy", transport.client(TransportKind.DIRECT).proxy)
    }

    @Test
    fun theTorClientFollowsTheConfiguredPort() {
        var settings = AppSettings(torHost = "127.0.0.1", torPort = 9050)
        val transport = OkHttpTransport { settings }

        val first = transport.client(TransportKind.TOR)
        assertSame("an unchanged endpoint reuses the client", first, transport.client(TransportKind.TOR))
        assertSocks(first, "127.0.0.1", 9050)

        // The bug this replaces: a `by lazy` client kept 9050 for the process
        // lifetime, so Orbot on another port was unreachable until a restart.
        settings = settings.copy(torPort = 9150)
        val second = transport.client(TransportKind.TOR)
        assertTrue("a changed port must build a client", first !== second)
        assertSocks(second, "127.0.0.1", 9150)
        assertSame(second, transport.client(TransportKind.TOR))
    }

    @Test
    fun theTorClientFollowsTheConfiguredHost() {
        var settings = AppSettings(torHost = "127.0.0.1", torPort = 9050)
        val transport = OkHttpTransport { settings }

        val first = transport.client(TransportKind.TOR)
        settings = settings.copy(torHost = "10.0.0.2")
        val second = transport.client(TransportKind.TOR)
        assertTrue(first !== second)
        assertSocks(second, "10.0.0.2", 9050)

        // A host written with padding or capitals is the same endpoint.
        settings = settings.copy(torHost = " 10.0.0.2 ")
        assertSame(second, transport.client(TransportKind.TOR))
    }

    @Test
    fun switchingBackAndForthAlwaysUsesTheCurrentEndpoint() {
        var settings = AppSettings(torPort = 9050)
        val transport = OkHttpTransport { settings }
        repeat(20) { index ->
            settings = settings.copy(torPort = if (index % 2 == 0) 9050 else 9150)
            assertSocks(transport.client(TransportKind.TOR), "127.0.0.1", settings.torPort)
        }
    }

    @Test
    fun concurrentCallersAgreeOnOneClientPerEndpoint() {
        val settings = AppSettings(torPort = 9050)
        val transport = OkHttpTransport { settings }
        val pool = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        val clients = java.util.Collections.synchronizedList(mutableListOf<okhttp3.OkHttpClient>())
        repeat(64) {
            pool.execute {
                start.await()
                clients += transport.client(TransportKind.TOR)
            }
        }
        start.countDown()
        pool.shutdown()
        assertTrue(pool.awaitTermination(20, TimeUnit.SECONDS))
        assertEquals(1, clients.distinct().size)
        assertSocks(clients.first(), "127.0.0.1", 9050)
    }

    @Test
    fun theOnionRouteStillCarriesTheHostnameToTor() {
        // OnionDns is private; the behaviour that matters is visible through the
        // request path: a .onion literal must not need a local resolver. The
        // proxy address is the part this transport owns, so assert that and the
        // DNS hook's placeholder through the client's dns setting.
        val transport = OkHttpTransport { AppSettings(torPort = 9050) }
        val client = transport.client(TransportKind.TOR)
        assertNotNull(client.proxy)
        val resolved = client.dns.lookup("abcdefghijklmnop.onion")
        assertEquals(1, resolved.size)
        assertEquals("0.0.0.0", resolved.first().hostAddress)
    }

    private fun assertSocks(client: okhttp3.OkHttpClient, host: String, port: Int) {
        val proxy = client.proxy
        assertNotNull(proxy)
        assertEquals(Proxy.Type.SOCKS, proxy!!.type())
        val address = proxy.address() as InetSocketAddress
        assertEquals(host, address.hostString)
        assertEquals(port, address.port)
    }
}
