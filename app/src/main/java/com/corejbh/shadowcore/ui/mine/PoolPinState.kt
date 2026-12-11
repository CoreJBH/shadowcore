package com.corejbh.shadowcore.ui.mine

import com.corejbh.shadowcore.model.PoolHost
import com.corejbh.shadowcore.model.PoolTlsStatus
import com.corejbh.shadowcore.ui.components.ChipTone

/**
 * The eight pool-certificate badges, decided by one pure function so the state
 * on the POOL card, the chip in the header and the START gate can never
 * disagree with each other or with a unit test.
 *
 * The rule the whole feature rests on: a TLS pool is only usable with a pin the
 * user captured for *that* host. ALLOW INSECURE STRATUM is not an escape hatch
 * here — it only lets a plaintext stratum session run; it never turns a TLS pool
 * into a plaintext one and it never excuses a mismatched pin.
 */
enum class PoolPinState(
    val badge: String,
    val tone: ChipTone,
) {
    /** Plaintext pool, no pin stored: nothing to pin. */
    NoTls("NO TLS", ChipTone.Amber),

    /** Plaintext pool, a pin is stored for later. */
    NoTlsPinIdle("NO TLS \u00B7 PIN IDLE", ChipTone.Dim),

    /** TLS pool with no pin: the engine could connect but nothing is verified. */
    Unpinned("UNPINNED", ChipTone.Amber),

    /** A pin for this host is stored and the engine has not proven it yet. */
    PinSetNotVerified("PIN SET \u00B7 NOT VERIFIED", ChipTone.Dim),

    /** The engine completed a pinned handshake: the certificate matched. */
    PinnedVerified("PINNED & VERIFIED", ChipTone.Green),

    /** The engine saw a different certificate and dropped the connection. */
    PinMismatch("PIN MISMATCH \u2014 BLOCKED", ChipTone.Danger),

    /** A pin exists, but it was captured for a different host. */
    PinOtherHost("PIN SET \u00B7 OTHER HOST", ChipTone.Amber),

    /** The TLS handshake failed (no peer certificate, TLS error). */
    TlsFailed("TLS FAILED", ChipTone.Danger);

    /** A pin that does not apply to this host, or one the pool contradicted. */
    val blocksStart: Boolean
        get() = this == Unpinned || this == PinOtherHost || this == PinMismatch

    val verified: Boolean get() = this == PinnedVerified

    companion object {

        /**
         * @param pinEnabled the user's intent (settings)
         * @param pinStored a digest really is in the vault
         * @param pinHost the host the digest was captured for
         * @param poolHost the host the pool is pointed at now
         * @param engineTls what the engine reported, null when it said nothing
         */
        fun of(
            poolTls: Boolean,
            pinEnabled: Boolean,
            pinStored: Boolean,
            pinHost: String,
            poolHost: String,
            engineTls: PoolTlsStatus?,
        ): PoolPinState {
            val armed = pinEnabled && pinStored
            if (!poolTls) return if (armed) NoTlsPinIdle else NoTls
            if (!armed) return Unpinned
            if (!sameHost(pinHost, poolHost)) return PinOtherHost
            return when (engineTls) {
                PoolTlsStatus.VERIFIED -> PinnedVerified
                PoolTlsStatus.MISMATCH -> PinMismatch
                PoolTlsStatus.FAILED -> TlsFailed
                // OFF cannot happen for a TLS pool; UNVERIFIED and a missing
                // report both mean "not proven yet".
                else -> PinSetNotVerified
            }
        }

        /**
         * Host comparison that ignores case, a scheme and a port, so a pin taken
         * from `stratum+ssl://Pool.Example:3333` still matches `pool.example`.
         */
        fun sameHost(left: String, right: String): Boolean = PoolHost.same(left, right)

        fun normalizeHost(raw: String): String = PoolHost.normalize(raw)
    }
}
