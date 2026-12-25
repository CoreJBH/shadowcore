package com.corejbh.shadowcore.data.rpc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpDigestTest {

    private fun answer(vararg challenges: String, password: String = "Circle Of Life") = HttpDigest.authorization(
        challenges.toList(), "Mufasa", password, "GET", "/dir/index.html", "0a4f113b",
    )

    private val nonce = "dcd98b7102dd2f0e8b11d0f600bfb0c093"

    /** The worked example of RFC 2617, section 3.5. */
    @Test
    fun matchesTheRfcExample() {
        val value = answer(
            "Digest realm=\"testrealm@host.com\", qop=\"auth,auth-int\", nonce=\"$nonce\", " +
                "opaque=\"5ccc069c403ebaf9f0171e9517f40e41\"",
        )!!
        assertTrue(value, value.contains("response=\"6629fae49393a05397450978507c4ef1\""))
        assertTrue(value, value.contains("qop=auth, nc=00000001, cnonce=\"0a4f113b\""))
        assertTrue(value, value.contains("opaque=\"5ccc069c403ebaf9f0171e9517f40e41\""))
    }

    /** The way monerod writes it: no spaces, a bare algorithm, a second MD5-sess offer. */
    @Test
    fun answersMonerodsOwnChallenge() {
        val value = answer(
            "Digest qop=\"auth\",algorithm=MD5-sess,realm=\"testrealm@host.com\",nonce=\"$nonce\",stale=false",
            "Digest qop=\"auth\",algorithm=MD5,realm=\"testrealm@host.com\",nonce=\"$nonce\",stale=false",
        )!!
        assertTrue(value, value.startsWith("Digest username=\"Mufasa\""))
        assertTrue(value, value.contains("algorithm=MD5,"))
        assertTrue(value, value.contains("response=\"6629fae49393a05397450978507c4ef1\""))
        assertFalse(value.contains("opaque"))
    }

    @Test
    fun neverPutsThePasswordInTheHeader() {
        val value = answer("Digest qop=\"auth\",realm=\"r\",nonce=\"n\"", password = "hunter2hunter2")!!
        assertFalse(value.contains("hunter2"))
    }

    @Test
    fun leavesOtherSchemesAlone() {
        assertNull(answer("Basic realm=\"proxy\""))
        assertNull(answer("Digest realm=\"r\",nonce=\"n\",algorithm=SHA-512-256"))
        assertNull(answer("Digest realm=\"r\",nonce=\"n\",qop=\"auth-int\""))
        assertEquals(null, HttpDigest.authorization(emptyList(), "u", "p", "POST", "/json_rpc", "c"))
    }
}
