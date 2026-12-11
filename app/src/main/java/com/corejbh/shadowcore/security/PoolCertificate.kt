package com.corejbh.shadowcore.security

import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.Locale
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * One pool certificate, as the two formats this app needs it in.
 *
 * [derSha256Hex] is SHA-256 over the certificate's DER encoding, 64 lowercase
 * hex characters. That is exactly what XMRig's `tls-fingerprint` compares, so it
 * is the value the pool engine is given.
 *
 * [spkiSha256Base64] is SHA-256 over the SubjectPublicKeyInfo, base64 encoded:
 * the shape the NODE tab's OkHttp `CertificatePinner` pin takes. Keeping both on
 * the same screen is deliberate — a user who has seen one pin field should not
 * have to guess which digest the other one wants.
 *
 * [chainTrusted] is whether this device's own trust store accepts the chain for
 * that host. A public pool should be true, and then the fetch itself was not
 * exposed to a man in the middle. A pool on a self-signed certificate is false,
 * and the digest then has to be confirmed out of band — the screen says so
 * instead of letting the user believe the fetch proved anything.
 */
data class PoolCertificate(
    val host: String,
    val port: Int,
    val derSha256Hex: String,
    val spkiSha256Base64: String,
    val subject: String,
    val issuer: String,
    val notAfter: String,
    val chainTrusted: Boolean,
)

/**
 * Reads the certificate a pool presents and turns it into the digest formats
 * above.
 *
 * The probe is not an authentication step. It sends nothing to the pool — no
 * login, no wallet, no worker — and it connects once. The handshake itself is
 * permissive only so a self-signed pool (the normal case for a P2Pool node) can
 * be pinned at all; whether this device would have trusted the certificate is
 * then judged offline from the session it already received. The only thing that
 * makes the displayed digest trustworthy is the user's own confirmation that
 * they typed the right address, which is why the dialog asks for that
 * confirmation before it saves anything.
 */
object PoolCertificateProbe {

    /** The engine's own comparison value: DER SHA-256 as 64 lowercase hex. */
    fun derSha256Hex(certificate: X509Certificate): String =
        hex(MessageDigest.getInstance("SHA-256").digest(certificate.encoded))

    /** The NODE tab's pin shape: SHA-256 of the SPKI, base64 without padding. */
    fun spkiSha256Base64(certificate: X509Certificate): String =
        Base64.getEncoder().withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(certificate.publicKey.encoded))

    /**
     * A pin the engine accepts: exactly 64 hex characters. Anything else is
     * null — no trimming of separators, no case folding beyond ASCII case, no
     * quiet conversion of a base64 pin into a hex one.
     */
    fun normalizePinHex(raw: String): String? {
        val text = raw.trim()
        if (text.length != PIN_HEX_LENGTH) return null
        if (!text.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        return text.lowercase(Locale.US)
    }

    /**
     * True when the text is a base64 SHA-256 digest (the shape a NODE SPKI pin
     * has), which the pool engine would never match: it hashes the whole
     * certificate, not the public key.
     */
    fun isSpkiPin(raw: String): Boolean {
        val text = raw.trim()
        if (text.length !in 42..44) return false
        if (text.any { it.isWhitespace() }) return false
        val bytes = runCatching { Base64.getDecoder().decode(text.trimEnd('=')) }.getOrNull() ?: return false
        return bytes.size == 32
    }

    /**
     * Reads the certificate in one handshake and judges it offline: the chain
     * against this device's trust store, and the hostname against the session's
     * certificate. One connection is enough, and the pool sees nothing but a TLS
     * client that goes away.
      */
    fun fetch(host: String, port: Int, timeoutMs: Int = 10_000): Result<PoolCertificate> {
        val cleanHost = host.trim().removePrefix("stratum+ssl://").removePrefix("stratum+tcp://")
            .substringBefore('/').substringBefore(':')
        if (cleanHost.isEmpty()) return Result.failure(IllegalArgumentException("enter a pool host first"))
        if (port !in 1..65535) return Result.failure(IllegalArgumentException("pool port is out of range"))

        return runCatching {
            val context = SSLContext.getInstance("TLS")
            context.init(null, arrayOf<TrustManager>(PROBE_TRUST), SecureRandom())
            val socket = context.socketFactory.createSocket() as SSLSocket
            try {
                socket.soTimeout = timeoutMs
                socket.connect(InetSocketAddress(cleanHost, port), timeoutMs)
                if (!isIpLiteral(cleanHost)) {
                    val params = socket.sslParameters
                    params.serverNames = listOf(SNIHostName(cleanHost))
                    socket.sslParameters = params
                }
                socket.startHandshake()

                val session = socket.session
                val certificate = session.peerCertificates.firstOrNull() as? X509Certificate
                    ?: error("the pool presented no certificate")
                PoolCertificate(
                    host = cleanHost,
                    port = port,
                    derSha256Hex = derSha256Hex(certificate),
                    spkiSha256Base64 = spkiSha256Base64(certificate),
                    subject = certificate.subjectX500Principal.name,
                    issuer = certificate.issuerX500Principal.name,
                    notAfter = certificate.notAfter.toString(),
                    chainTrusted = chainTrusted(session, cleanHost),
                )
            } finally {
                runCatching { socket.close() }
            }
        }.recoverCatching { error ->
            throw IllegalStateException(
                error.message?.takeIf { it.isNotBlank() } ?: "the TLS handshake did not complete",
                error,
            )
        }
    }

    /**
     * Whether Android's own trust store accepts this chain for this host. Asked
     * of the received session, not of a second connection: the probe already has
     * the chain, and a duplicated handshake would only tell the pool twice that
     * someone is looking.
     */
    private fun chainTrusted(session: javax.net.ssl.SSLSession, host: String): Boolean {
        val chain = runCatching {
            session.peerCertificates.map { it as X509Certificate }.toTypedArray()
        }.getOrNull() ?: return false
        val store = runCatching {
            val factory = javax.net.ssl.TrustManagerFactory.getInstance(
                javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm(),
            )
            factory.init(null as java.security.KeyStore?)
            factory.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
        }.getOrNull() ?: return false
        val verified = runCatching { store.checkServerTrusted(chain, chain.first().publicKey.algorithm) }
            .isSuccess
        if (!verified) return false
        if (isIpLiteral(host)) return true
        return runCatching {
            javax.net.ssl.HttpsURLConnection.getDefaultHostnameVerifier().verify(host, session)
        }.getOrDefault(false)
    }

    fun hex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        for (byte in bytes) {
            val value = byte.toInt() and 0xFF
            append(HEX[value ushr 4])
            append(HEX[value and 0x0F])
        }
    }

    private fun isIpLiteral(host: String): Boolean =
        host.count { it == ':' } > 1 || host.all { it.isDigit() || it == '.' }

    const val PIN_HEX_LENGTH = 64

    /** Shown when a base64 SPKI pin is typed into the pool pin field. */
    const val SPKI_REJECTION =
        "That is an SPKI pin. The pool engine compares the certificate's own SHA-256."

    /** Short form for a card row: first 12 hex, then an ellipsis. */
    fun shortPin(hex: String): String =
        if (hex.length > 12) hex.take(12) + "\u2026" else hex

    private const val HEX = "0123456789abcdef"

    /**
     * Accepts every certificate, on purpose, and only in the probe: the point is
     * to *show* a fingerprint to the user, never to decide whether it is valid.
     * Chain trust is measured separately with the platform trust manager, no
     * traffic ever uses this context, and nothing is sent to the pool. Suppressed
     * because lint cannot tell this read-only probe from a client that would
     * trust a bank.
     */
    @Suppress("CustomX509TrustManager")
    private val PROBE_TRUST = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
}
