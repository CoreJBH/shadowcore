package com.corejbh.shadowcore.wallet

import com.corejbh.shadowcore.data.settings.AppSettings
import com.corejbh.shadowcore.data.vault.KeyVault
import com.corejbh.shadowcore.model.TransportKind
import com.corejbh.shadowcore.model.VaultKey

/**
 * Turns the linked settings into what the wallet engine wants: a daemon URL, a
 * TLS flag, a SOCKS5 proxy string, and the daemon's `--rpc-login` pair.
 *
 * Kept as the single place the wallet reads NODE, so a change of link rule only
 * has to be made in [WalletLinks].
 *
 * The password is never a setting: it lives in the Keystore vault under the key
 * the endpoint names, and [rpcPassword] is the only way it leaves the vault —
 * straight into [WalletEngine.OpenRequest], never into a log, an error message
 * or the screen.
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

    /** The `--rpc-login` user name the endpoint needs, or "" for no login. */
    fun rpcUser(settings: AppSettings): String = WalletLinks.walletEndpoint(settings).user

    /** True only when the user marked this daemon as their own. */
    fun trusted(settings: AppSettings): Boolean = WalletLinks.walletEndpoint(settings).trusted

    /** Which vault entry holds this endpoint's RPC password. */
    fun passwordKey(settings: AppSettings): VaultKey = WalletLinks.walletEndpoint(settings).passwordKey

    /**
     * The endpoint's RPC password, or "" when none is stored.
     *
     * A vault that cannot open (an invalidated Keystore key) must not stop the
     * wallet from opening against a node without a login, so the failure is
     * folded into "" — and it is never logged with the value.
     */
    suspend fun rpcPassword(vault: KeyVault, settings: AppSettings): String {
        val key = passwordKey(settings)
        return runCatching { vault.getText(key) }.getOrNull().orEmpty()
    }

    /** Stores (or clears, with a blank value) the endpoint's RPC password. */
    suspend fun setRpcPassword(vault: KeyVault, key: VaultKey, password: String) {
        if (password.isBlank()) vault.remove(key) else vault.putText(key, password)
    }

    suspend fun hasRpcPassword(vault: KeyVault, key: VaultKey): Boolean =
        runCatching { vault.getText(key) }.getOrNull()?.isNotEmpty() == true
}
