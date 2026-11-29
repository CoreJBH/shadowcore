package com.corejbh.shadowcore.wallet

import com.corejbh.shadowcore.data.settings.AppSettings
import com.corejbh.shadowcore.model.TransportKind

/**
 * Turns the linked settings into what the wallet engine wants: a daemon URL, a
 * TLS flag and a SOCKS5 proxy string.
 *
 * Kept as the single place the wallet reads NODE, so a change of link rule only
 * has to be made in [WalletLinks].
 */
object WalletDaemon {
    fun endpoint(settings: AppSettings): String = WalletLinks.walletEndpoint(settings).url

    fun useSsl(settings: AppSettings): Boolean = WalletLinks.walletEndpoint(settings).tls

    /** Orbot's SOCKS5 endpoint when TOR is selected, an empty string otherwise. */
    fun proxy(settings: AppSettings): String = WalletLinks.proxy(settings)

    /** The daemon label the WALLET footer shows. */
    fun label(settings: AppSettings): String = WalletLinks.walletEndpoint(settings).label

    /** True when the wallet is on its own node rather than the NODE tab's. */
    fun overridden(settings: AppSettings): Boolean = !WalletLinks.walletEndpoint(settings).followed

    /** The transport the wallet actually uses, for the DIRECT/TOR chip. */
    fun transport(settings: AppSettings): TransportKind = WalletLinks.walletEndpoint(settings).transport
}
