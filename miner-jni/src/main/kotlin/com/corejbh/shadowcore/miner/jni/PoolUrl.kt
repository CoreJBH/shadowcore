package com.corejbh.shadowcore.miner.jni

/**
 * The Kotlin half of the pool-address contract, and the same rules the JNI
 * bridge applies in `native/jni/pool_url.h`:
 *
 *  - the scheme names TLS (`stratum+ssl://`, `stratum+tls://`, `tls://`,
 *    `ssl://`) or its absence (`stratum+tcp://`, `stratum://`, `tcp://`);
 *  - scheme matching is case-insensitive and the scheme is stripped before
 *    XMRig sees the address, so the bridge always writes `host:port` plus an
 *    explicit `tls` boolean that cannot disagree with the URL;
 *  - a bare `host:port` means plaintext.
 *
 * The engine is authoritative: it rejects what it cannot parse and returns the
 * message as `nativeStart()`'s error. This copy exists so SETTINGS, the
 * notification and the pre-start check agree with the engine instead of
 * guessing from an `android.net.Uri`, and so those rules are unit-testable
 * without a phone. The two lists must change together.
 */
sealed interface PoolUrlResult {

    data class Valid(val endpoint: PoolEndpoint) : PoolUrlResult

    data class Invalid(val message: String) : PoolUrlResult
}

data class PoolEndpoint(val host: String, val port: Int, val tls: Boolean) {
    val hostAndPort: String get() = "$host:$port"
}

object PoolUrl {

    const val SCHEME_HINT = "pool url scheme must be stratum+tcp://, stratum+ssl://, tls:// or host:port"

    private val tlsSchemes = setOf("stratum+ssl", "stratum+tls", "ssl", "tls")
    private val plainSchemes = setOf("stratum+tcp", "stratum", "tcp")

    fun parse(raw: String): PoolUrlResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return PoolUrlResult.Invalid("pool url is empty")

        val marker = trimmed.indexOf("://")
        val scheme = if (marker >= 0) trimmed.substring(0, marker).trim().lowercase() else ""
        var hostPort = if (marker >= 0) trimmed.substring(marker + 3).trim() else trimmed

        val tls = when {
            scheme.isEmpty() -> false
            scheme in tlsSchemes -> true
            scheme in plainSchemes -> false
            else -> return PoolUrlResult.Invalid(SCHEME_HINT)
        }

        // One trailing slash is a common paste artifact; anything else after a
        // slash is a path, not a pool address.
        if (hostPort.endsWith("/")) hostPort = hostPort.dropLast(1)
        if (hostPort.isEmpty()) return PoolUrlResult.Invalid("pool url has no host")
        if (hostPort.any { it == '/' || it == '?' || it == '#' || it == '@' || it.isWhitespace() }) {
            return PoolUrlResult.Invalid("pool url must be a bare host:port, without a path")
        }

        val host: String
        val portText: String
        if (hostPort.startsWith("[")) {
            val close = hostPort.indexOf(']')
            if (close < 0 || close + 1 >= hostPort.length || hostPort[close + 1] != ':') {
                return PoolUrlResult.Invalid("pool url IPv6 address must be [addr]:port")
            }
            host = hostPort.substring(0, close + 1)
            portText = hostPort.substring(close + 2)
        } else {
            val colon = hostPort.lastIndexOf(':')
            if (colon < 0) return PoolUrlResult.Invalid("pool url must include a port (host:port)")
            host = hostPort.substring(0, colon)
            portText = hostPort.substring(colon + 1)
            if (host.contains(':')) return PoolUrlResult.Invalid("pool url IPv6 address must be [addr]:port")
        }

        if (host.isEmpty()) return PoolUrlResult.Invalid("pool url has no host")
        if (portText.isEmpty()) return PoolUrlResult.Invalid("pool url must include a port (host:port)")
        if (!portText.all { it in '0'..'9' }) return PoolUrlResult.Invalid("pool url port must be a number")

        val port = portText.toIntOrNull()
        if (port == null || port !in 1..65535) {
            return PoolUrlResult.Invalid("pool url port must be between 1 and 65535")
        }

        return PoolUrlResult.Valid(PoolEndpoint(host = host, port = port, tls = tls))
    }

    /** The endpoint when [raw] is usable, otherwise null. */
    fun endpointOrNull(raw: String): PoolEndpoint? = (parse(raw) as? PoolUrlResult.Valid)?.endpoint
}
