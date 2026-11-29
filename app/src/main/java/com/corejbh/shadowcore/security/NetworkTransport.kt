package com.corejbh.shadowcore.security

import com.corejbh.shadowcore.data.settings.AppSettings
import com.corejbh.shadowcore.model.TransportKind
import okhttp3.ConnectionSpec
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.UnknownServiceException
import java.util.concurrent.TimeUnit

/**
 * The allowlist for plaintext, enforced in code because the network security
 * config can only name hosts, not ranges: loopback, .onion, and nothing else.
 * A LAN node is reached over TLS on 18089 - the platform's cleartext policy
 * cannot be overridden for a private range, and silently downgrading a LAN
 * connection to http would be exactly the privacy hole this app avoids.
 */
class CleartextPolicy : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.scheme == "http") {
            val host = request.url.host.lowercase()
            val allowed = host == "localhost" ||
                host == "127.0.0.1" ||
                host == "::1" ||
                host.endsWith(".onion")
            if (!allowed) {
                throw UnknownServiceException(
                    "Cleartext HTTP to $host is not permitted. Use https on 18089, or a .onion/Tor address.",
                )
            }
        }
        return chain.proceed(request)
    }
}

/**
 * DNS for .onion with a SOCKS5 proxy. OkHttp resolves every route before it
 * connects; a .onion name would fail that lookup locally and never reach Tor.
 * Returning a placeholder keeps the route alive without leaking the name to a
 * resolver - the SOCKS5 handshake carries the hostname, which Tor resolves.
 */
private object OnionDns : Dns {
    private val placeholder = InetAddress.getByAddress(byteArrayOf(0, 0, 0, 0))

    override fun lookup(hostname: String): List<InetAddress> =
        if (hostname.endsWith(".onion")) listOf(placeholder) else Dns.SYSTEM.lookup(hostname)
}

interface NetworkTransport {
    fun client(transport: TransportKind): OkHttpClient
    /** A short confirmation that Orbot's SOCKS port accepts a connection. */
    suspend fun torReachable(settings: AppSettings): Boolean
}

class OkHttpTransport(private val settings: () -> AppSettings) : NetworkTransport {

    private val cleartext = CleartextPolicy()

    private val direct: OkHttpClient by lazy {
        base()
            .addInterceptor(cleartext)
            .build()
    }

    /**
     * One cached Tor client, keyed by the endpoint it was built for.
     *
     * The proxy address is read from settings at construction time, so a client
     * built for `127.0.0.1:9050` would keep that proxy for the whole process if
     * it were a plain `by lazy`. Changing the host or port in SETTINGS now
     * builds a client for the new endpoint on the next request; the old one is
     * dropped (OkHttp keeps its own connections until they idle out).
     */
    @Volatile
    private var tor: TorClient? = null

    private class TorClient(val key: String, val client: OkHttpClient)

    override fun client(transport: TransportKind): OkHttpClient = when (transport) {
        TransportKind.DIRECT -> direct
        TransportKind.TOR -> {
            val current = settings()
            torClient(current.torHost, current.torPort)
        }
    }

    private fun torClient(host: String, port: Int): OkHttpClient {
        val key = "${host.trim().lowercase()}:$port"
        tor?.let { if (it.key == key) return it.client }

        return synchronized(this) {
            val current = tor
            if (current != null && current.key == key) {
                current.client
            } else {
                val built = base()
                    .proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress(host.trim(), port)))
                    .dns(OnionDns)
                    .addInterceptor(cleartext)
                    .build()
                tor = TorClient(key, built)
                built
            }
        }
    }

    override suspend fun torReachable(settings: AppSettings): Boolean {
        return try {
            val socket = java.net.Socket()
            socket.connect(InetSocketAddress(settings.torHost, settings.torPort), 1000)
            socket.close()
            true
        } catch (error: IOException) {
            false
        }
    }

    private fun base(): OkHttpClient.Builder = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.CLEARTEXT))
        .followRedirects(false)
        .followSslRedirects(false)
}
