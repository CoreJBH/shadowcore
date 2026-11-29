package com.corejbh.shadowcore.miner.jni

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mirrors `native/test/pool_url_test.cpp` case for case: the engine decides TLS
 * from these rules, and anything the app accepts the engine must accept too.
 */
class PoolUrlTest {

    private fun valid(raw: String): PoolEndpoint =
        (PoolUrl.parse(raw) as? PoolUrlResult.Valid)?.endpoint
            ?: throw AssertionError("expected a valid pool url: $raw -> ${PoolUrl.parse(raw)}")

    private fun message(raw: String): String =
        (PoolUrl.parse(raw) as? PoolUrlResult.Invalid)?.message
            ?: throw AssertionError("expected a rejected pool url: $raw")

    @Test
    fun schemeNamesTls() {
        assertEquals(PoolEndpoint("p2pool.io", 3333, false), valid("stratum+tcp://p2pool.io:3333"))
        assertEquals(PoolEndpoint("pool.supportxmr.com", 443, true), valid("stratum+ssl://pool.supportxmr.com:443"))
        assertEquals(PoolEndpoint("pool.example.org", 14433, true), valid("stratum+tls://pool.example.org:14433"))
        assertEquals(PoolEndpoint("pool.example.org", 443, true), valid("tls://pool.example.org:443"))
        assertEquals(PoolEndpoint("pool.example.org", 443, true), valid("ssl://pool.example.org:443"))
        assertEquals(PoolEndpoint("10.0.0.5", 3333, false), valid("tcp://10.0.0.5:3333"))
        assertEquals(PoolEndpoint("pool.example.org", 3333, false), valid("stratum://pool.example.org:3333"))
    }

    @Test
    fun schemeIsCaseInsensitiveAndWhitespaceIsTrimmed() {
        assertEquals(PoolEndpoint("POOL.EXAMPLE.ORG", 443, true), valid("STRATUM+SSL://POOL.EXAMPLE.ORG:443"))
        assertEquals(PoolEndpoint("p2pool.io", 3333, false), valid("  Stratum+Tcp://p2pool.io:3333  "))
        assertEquals(PoolEndpoint("pool.example.org", 443, true), valid("stratum+ssl://pool.example.org:443/"))
        assertEquals(PoolEndpoint("pool.example.org", 443, true), valid("TLS://pool.example.org:443"))
    }

    @Test
    fun aTlsSchemeIsNeverDowngraded() {
        // The old bridge wrote "tls": false whatever the scheme said; both
        // directions of that mistake are what this guards.
        assertTrue(valid("stratum+ssl://pool.example.org:443").tls)
        assertFalse(valid("stratum+tcp://pool.example.org:443").tls)
        assertFalse(valid("pool.example.org:443").tls)
    }

    @Test
    fun aBareHostPortIsPlaintext() {
        assertEquals(PoolEndpoint("p2pool.io", 3333, false), valid("p2pool.io:3333"))
        assertEquals(PoolEndpoint("127.0.0.1", 18081, false), valid("127.0.0.1:18081"))
    }

    @Test
    fun ipv6NeedsBrackets() {
        assertEquals(PoolEndpoint("[::1]", 3333, false), valid("[::1]:3333"))
        assertEquals(PoolEndpoint("[2001:db8::1]", 443, true), valid("stratum+ssl://[2001:db8::1]:443"))
        assertEquals("pool url IPv6 address must be [addr]:port", message("::1:3333"))
        assertEquals("pool url IPv6 address must be [addr]:port", message("stratum+ssl://[::1]"))
    }

    @Test
    fun badAddressesAreRejectedWithTheEnginesMessages() {
        assertEquals("pool url is empty", message(""))
        assertEquals("pool url is empty", message("   "))
        assertEquals(PoolUrl.SCHEME_HINT, message("https://pool.example.org:443"))
        assertEquals(PoolUrl.SCHEME_HINT, message("http://pool.example.org:3333"))
        assertEquals(PoolUrl.SCHEME_HINT, message("stratum+udp://pool.example.org:3333"))
        assertEquals("pool url has no host", message("stratum+ssl://"))
        assertEquals("pool url must include a port (host:port)", message("stratum+ssl://pool.example.org"))
        assertEquals("pool url must include a port (host:port)", message("pool.example.org"))
        assertEquals("pool url must include a port (host:port)", message("pool.example.org:"))
        assertEquals("pool url port must be between 1 and 65535", message("pool.example.org:0"))
        assertEquals("pool url port must be between 1 and 65535", message("pool.example.org:65536"))
        assertEquals("pool url port must be a number", message("pool.example.org:44a"))
        assertEquals("pool url must be a bare host:port, without a path", message("stratum+ssl://pool.example.org:443/stratum"))
        assertEquals("pool url must be a bare host:port, without a path", message("stratum+ssl://pool.example.org:443?tls=1"))
    }

    @Test
    fun endpointOrNullIsTheShortForm() {
        assertNull(PoolUrl.endpointOrNull("pool.example.org"))
        assertEquals(PoolEndpoint("p2pool.io", 3333, false), PoolUrl.endpointOrNull("p2pool.io:3333"))
    }

    @Test
    fun whatTheSettingsBuildParsesBothWays() {
        // AppSettings.poolUrl / MinerConfig.poolUrl build exactly this pair.
        assertEquals(PoolEndpoint("p2pool.io", 3333, false), valid("stratum+tcp://p2pool.io:3333"))
        assertEquals(PoolEndpoint("pool.example.org", 443, true), valid("stratum+ssl://pool.example.org:443"))
    }
}
