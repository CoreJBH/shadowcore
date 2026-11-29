package com.corejbh.shadowcore.wallet

/**
 * The JNI surface of the wallet engine, bound symbol for symbol to
 * `libshadowcore_wallet.so` (our C shim) which links `libmonero_wallet2_api_c.so`.
 * The names are the C symbols; do not rename them without changing the shim.
 *
 * Loading is guarded once: on a build where the two `.so` files are not in
 * `jniLibs/arm64-v8a`, [available] is false with a reason, and no call is ever
 * attempted. Nothing here throws `UnsatisfiedLinkError` into the UI.
 */
internal object NativeWallet {
    const val ENGINE_LIB = "monero_wallet2_api_c"
    const val SHIM_LIB = "shadowcore_wallet"

    /** Null when both libraries loaded; the failure text otherwise. */
    val loadFailure: String? = loadOnce()

    val available: Boolean get() = loadFailure == null

    private fun loadOnce(): String? = try {
        // The shim's DT_NEEDED points at the engine, so the engine goes first.
        System.loadLibrary(ENGINE_LIB)
        System.loadLibrary(SHIM_LIB)
        null
    } catch (error: Throwable) {
        // UnsatisfiedLinkError, a 16 KB page mismatch, an ABI mismatch, or no
        // file at all — all of them end the same way for the caller.
        error.message ?: error::class.java.simpleName
    }

    // ------------------------------------------------------------ engine/manager

    external fun nativeEngineInfo(): String
    external fun nativeCreateManager(): Long
    external fun nativeManagerError(manager: Long): String?
    external fun nativeWalletExists(manager: Long, path: String): Boolean

    // ------------------------------------------------------------ create/recover/open

    external fun nativeCreateWallet(
        manager: Long, path: String, password: String, language: String, networkType: Int,
    ): Long

    external fun nativeRecoverWallet(
        manager: Long, path: String, password: String, mnemonic: String, networkType: Int,
        restoreHeight: Long, seedOffset: String,
    ): Long

    external fun nativeOpenWallet(manager: Long, path: String, password: String, networkType: Int): Long

    external fun nativeCloseWallet(manager: Long, wallet: Long, store: Boolean): Boolean
    external fun nativeStore(wallet: Long, path: String): Boolean
    external fun nativeError(wallet: Long): String?

    // ------------------------------------------------------------ network

    external fun nativeInitNetwork(
        wallet: Long, daemonAddress: String, daemonUser: String, daemonPassword: String,
        useSsl: Boolean, lightWallet: Boolean, proxyAddress: String,
    ): Boolean

    external fun nativeSetProxy(wallet: Long, proxyAddress: String): Boolean
    external fun nativeSetTrustedDaemon(wallet: Long, trusted: Boolean)
    /** `cachePassword` must not be null: the engine strlens it without a check. */
    external fun nativeSetupBackgroundSync(
        wallet: Long, syncType: Int, password: String, cachePassword: String,
    ): Boolean

    // ------------------------------------------------------------ sync/snapshot

    external fun nativeSetRefreshFromHeight(wallet: Long, height: Long)
    external fun nativeStartRefresh(wallet: Long)
    external fun nativePauseRefresh(wallet: Long)
    external fun nativeRefresh(wallet: Long): Boolean
    external fun nativeStatus(wallet: Long): Int
    external fun nativeConnected(wallet: Long): Boolean
    external fun nativeBlockChainHeight(wallet: Long): Long
    external fun nativeDaemonHeight(wallet: Long): Long

    // ------------------------------------------------------------ keys/address/balance

    external fun nativeSeed(wallet: Long, seedOffset: String): String?
    external fun nativeAddress(wallet: Long, accountIndex: Int, addressIndex: Int): String?
    external fun nativeAddressValid(address: String, networkType: Int): Boolean
    external fun nativeBalance(wallet: Long, accountIndex: Int): Long
    external fun nativeUnlockedBalance(wallet: Long, accountIndex: Int): Long
    external fun nativeAddSubaddress(wallet: Long, accountIndex: Int, label: String)
    external fun nativeSubaddressLabel(wallet: Long, accountIndex: Int, addressIndex: Int): String?

    /** `Wallet_numSubaddresses`: the primary one is included in the count. */
    external fun nativeNumSubaddresses(wallet: Long, accountIndex: Int): Long

    // ------------------------------------------------------------ send

    external fun nativeCreateTransaction(
        wallet: Long, dstAddress: String, paymentId: String, amount: Long, priority: Int,
        subaddrAccount: Int,
    ): Long

    external fun nativePendingStatus(pending: Long): Int
    external fun nativePendingFee(pending: Long): Long
    external fun nativePendingAmount(pending: Long): Long
    external fun nativePendingTxid(pending: Long): String?
    external fun nativePendingError(pending: Long): String?
    external fun nativePendingCommit(pending: Long): Boolean

    /**
     * Destroys a `PendingTransaction`. The wallet handle is part of the call:
     * the engine has no free function for this object, so the shim makes the
     * `wallet->disposeTransaction(pending)` call itself.
     */
    external fun nativeDisposeTransaction(wallet: Long, pending: Long)
}
