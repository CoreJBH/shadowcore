package com.corejbh.shadowcore.data.rpc

import java.security.MessageDigest

/**
 * The client half of HTTP Digest login (RFC 7616), which is what a monerod
 * started with `--rpc-login` asks for. It never accepts Basic.
 *
 * Only what monerod offers is supported: MD5 with `qop=auth`, or the older form
 * without a qop.
 */
internal object HttpDigest {

    /**
     * The `Authorization` value that answers [challenges] (every
     * `WWW-Authenticate` value of one 401), or null when none of them is a
     * Digest challenge this can answer.
     */
    fun authorization(
        challenges: List<String>,
        user: String,
        password: String,
        method: String,
        uri: String,
        cnonce: String,
    ): String? = challenges.firstNotNullOfOrNull { answer(it, user, password, method, uri, cnonce) }

    private fun answer(
        challenge: String,
        user: String,
        password: String,
        method: String,
        uri: String,
        cnonce: String,
    ): String? {
        if (!challenge.trimStart().startsWith(SCHEME, ignoreCase = true)) return null
        val fields = parse(challenge.trimStart().substring(SCHEME.length))
        val realm = fields["realm"] ?: return null
        val nonce = fields["nonce"] ?: return null
        val algorithm = fields["algorithm"] ?: "MD5"
        if (!algorithm.equals("MD5", ignoreCase = true)) return null
        val offered = fields["qop"]?.split(',')?.map { it.trim() }.orEmpty()
        val useQop = offered.any { it.equals("auth", ignoreCase = true) }
        if (offered.isNotEmpty() && !useQop) return null

        val secret = md5("$user:$realm:$password")
        val request = md5("$method:$uri")
        val response = if (useQop) {
            md5("$secret:$nonce:$FIRST_USE:$cnonce:auth:$request")
        } else {
            md5("$secret:$nonce:$request")
        }
        return buildString {
            append("Digest username=\"").append(user)
            append("\", realm=\"").append(realm)
            append("\", nonce=\"").append(nonce)
            append("\", uri=\"").append(uri)
            append("\", algorithm=").append(algorithm)
            append(", response=\"").append(response).append('"')
            if (useQop) append(", qop=auth, nc=").append(FIRST_USE).append(", cnonce=\"").append(cnonce).append('"')
            fields["opaque"]?.takeIf { it.isNotEmpty() }?.let { append(", opaque=\"").append(it).append('"') }
        }
    }

    /** `name=token` and `name="quoted, text"` pairs, names in lower case. */
    private fun parse(text: String): Map<String, String> =
        FIELD.findAll(text).associate { match ->
            val (name, quoted, token) = match.destructured
            name.lowercase() to quoted.ifEmpty { token }
        }

    private fun md5(text: String): String =
        MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private const val SCHEME = "Digest "

    /** Every request answers a fresh challenge, so its nonce is used once. */
    private const val FIRST_USE = "00000001"

    private val FIELD = Regex("""([A-Za-z]+)\s*=\s*(?:"([^"]*)"|([^\s,"]+))""")
}
