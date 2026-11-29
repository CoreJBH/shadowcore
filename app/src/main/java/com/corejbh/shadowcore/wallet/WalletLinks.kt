package com.corejbh.shadowcore.wallet

import com.corejbh.shadowcore.data.settings.AppSettings
import com.corejbh.shadowcore.model.TransportKind
import com.corejbh.shadowcore.model.VaultKey

/**
 * The two automatic links between the tabs, and the rules that let a user break
 * them on purpose.
 *
 * NODE <-> WALLET: by default the wallet syncs through whatever daemon the NODE
 * tab has selected, including its Tor setting. A wallet-only override exists so
 * a light wallet can follow a different node without moving the app's chain view.
 *
 * WALLET <-> MINE: by default the pool payout address is the wallet's primary
 * address. Typing an address turns the link off; "USE WALLET ADDRESS" turns it
 * back on.
 */
object WalletLinks {

    /** Where the wallet connects, and how it gets there. */
    data class Endpoint(
        val host: String,
        val port: Int,
        val tls: Boolean,
        val transport: TransportKind,
        val followed: Boolean,
        /** The daemon's `--rpc-login` user name; empty means no login. */
        val user: String = "",
        /** True only for a node the user runs and vouches for. */
        val trusted: Boolean = false,
        /** Vault key of that daemon's RPC password (never the password itself). */
        val passwordKey: VaultKey = VaultKey.NODE_RPC_PASSWORD,
    ) {
        val url: String
            get() = "${if (tls) "https" else "http"}://$host:$port"

        val label: String get() = "$host:$port"

        /** True for a `.onion` daemon: it is only reachable through the proxy. */
        val onion: Boolean get() = host.endsWith(".onion")
    }

    /**
     * The wallet's daemon: the override when it is on and has a host, otherwise
     * the NODE tab's selection. An empty override falls back rather than
     * producing a wallet that points at nothing.
     */
    fun walletEndpoint(settings: AppSettings): Endpoint {
        val overrideHost = settings.walletNodeHost.trim()
        val useOverride = !settings.walletNodeFollow && overrideHost.isNotEmpty()
        return if (useOverride) {
            Endpoint(
                host = overrideHost,
                port = settings.walletNodePort,
                tls = settings.walletNodeTls,
                transport = settings.walletNodeTransport,
                followed = false,
                user = settings.walletNodeRpcUser.trim(),
                trusted = settings.walletNodeTrusted,
                passwordKey = VaultKey.WALLET_NODE_RPC_PASSWORD,
            )
        } else {
            Endpoint(
                host = settings.nodeHost.trim(),
                port = settings.nodePort,
                tls = settings.nodeTls,
                transport = settings.transport,
                followed = true,
                user = settings.nodeRpcUser.trim(),
                trusted = settings.nodeTrusted,
                passwordKey = VaultKey.NODE_RPC_PASSWORD,
            )
        }
    }

    /** Orbot's SOCKS5 endpoint, or an empty string for a direct connection. */
    fun proxy(settings: AppSettings): String {
        val endpoint = walletEndpoint(settings)
        return if (endpoint.transport == TransportKind.TOR) {
            "${settings.torHost.trim()}:${settings.torPort}"
        } else {
            ""
        }
    }

    /**
     * The address MINE should mine to. In AUTO the wallet's primary address wins;
     * with no wallet yet the stored value is left alone (it is what the user
     * would have typed, and it keeps a configured address from being wiped by a
     * wallet that has not opened yet).
     */
    fun poolWallet(settings: AppSettings, walletPrimary: String?): String =
        if (settings.poolWalletAuto) {
            walletPrimary?.trim()?.takeIf { it.isNotEmpty() } ?: settings.walletAddress.trim()
        } else {
            settings.walletAddress.trim()
        }

    /** What the MINE/SETTINGS row calls the current mode. */
    fun poolWalletMode(settings: AppSettings, walletPrimary: String?): String = when {
        !settings.poolWalletAuto -> "MANUAL"
        walletPrimary.isNullOrBlank() -> "AUTO \u00B7 NO WALLET"
        else -> "AUTO \u00B7 WALLET"
    }

    /** A `.onion` NODE with TOR off cannot work; the WALLET footer says why. */
    fun endpointProblem(settings: AppSettings): String? {
        val endpoint = walletEndpoint(settings)
        return when {
            endpoint.host.isBlank() -> "No node host is set."
            endpoint.onion && endpoint.transport != TransportKind.TOR -> "A .onion node needs TOR / ORBOT."
            else -> null
        }
    }
}
