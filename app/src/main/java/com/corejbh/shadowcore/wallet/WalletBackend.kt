package com.corejbh.shadowcore.wallet

import com.corejbh.shadowcore.common.MoneroAddress
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

enum class BackendKind { NATIVE, SIMULATED }

/**
 * The 38 engine calls the wallet needs, as Kotlin sees them.
 *
 * Two implementations: [NativeWalletBackend] over JNI, and
 * [SimulatedWalletBackend] for the development builds and unit tests where the
 * two `.so` files are not present. The engine only ever talks to this interface,
 * so the whole send/receive flow can be tested without a phone, a chain or a
 * native library, and a missing library cannot reach the JVM as a crash.
 */
interface WalletBackend {
    val kind: BackendKind
    val engineInfo: String

    fun createManager(): Long
    fun managerError(manager: Long): String?
    fun walletExists(manager: Long, path: String): Boolean

    fun createWallet(manager: Long, path: String, password: String, language: String, network: Int): Long
    fun recoverWallet(
        manager: Long, path: String, password: String, mnemonic: String, network: Int,
        restoreHeight: Long, seedOffset: String,
    ): Long
    fun openWallet(manager: Long, path: String, password: String, network: Int): Long
    fun closeWallet(manager: Long, wallet: Long, store: Boolean): Boolean
    fun store(wallet: Long, path: String): Boolean
    fun error(wallet: Long): String?

    fun initNetwork(
        wallet: Long, daemonAddress: String, daemonUser: String, daemonPassword: String,
        useSsl: Boolean, lightWallet: Boolean, proxyAddress: String,
    ): Boolean
    fun setProxy(wallet: Long, proxyAddress: String): Boolean
    fun setTrustedDaemon(wallet: Long, trusted: Boolean)
    /**
     * `cachePassword` is not nullable on purpose: the engine's wrapper calls
     * std::string() on it without a null check, so a null here is a segfault in
     * libmonero_wallet2_api_c.so. "" means "no custom cache password".
     */
    fun setupBackgroundSync(wallet: Long, syncType: Int, password: String, cachePassword: String): Boolean

    fun setRefreshFromHeight(wallet: Long, height: Long)
    fun startRefresh(wallet: Long)
    fun pauseRefresh(wallet: Long)
    fun refresh(wallet: Long): Boolean
    fun status(wallet: Long): Int
    fun connected(wallet: Long): Boolean
    fun blockChainHeight(wallet: Long): Long
    fun daemonHeight(wallet: Long): Long

    fun seed(wallet: Long, seedOffset: String): String?
    fun address(wallet: Long, account: Int, index: Int): String?
    fun addressValid(address: String, network: Int): Boolean
    fun balance(wallet: Long, account: Int): Long
    fun unlockedBalance(wallet: Long, account: Int): Long
    fun addSubaddress(wallet: Long, account: Int, label: String)
    fun subaddressLabel(wallet: Long, account: Int, index: Int): String?

    /** The account's subaddress count, the primary one included; 0 when unknown. */
    fun numSubaddresses(wallet: Long, account: Int): Long

    fun createTransaction(
        wallet: Long, dstAddress: String, paymentId: String, amount: Long, priority: Int,
        subaddrAccount: Int,
    ): Long
    fun pendingStatus(pending: Long): Int
    fun pendingFee(pending: Long): Long
    fun pendingAmount(pending: Long): Long
    fun pendingTxid(pending: Long): String?
    fun pendingError(pending: Long): String?
    fun pendingCommit(pending: Long): Boolean

    /** Releases a pending transaction. Always called with its wallet's handle. */
    fun disposeTransaction(wallet: Long, pending: Long)
}

/**
 * JNI binding. Every call is guarded twice: once by [NativeWallet.available]
 * (the library set did not load) and once by a `Throwable` catch, so a broken
 * symbol reports a failure instead of taking the process down.
 */
class NativeWalletBackend : WalletBackend {
    override val kind: BackendKind = BackendKind.NATIVE
    override val engineInfo: String
        get() = guard("") { NativeWallet.nativeEngineInfo() }

    @Volatile
    private var lastFailure: String? = null

    val failure: String? get() = lastFailure

    private inline fun <T> guard(fallback: T, block: () -> T): T {
        if (!NativeWallet.available) {
            lastFailure = NativeWallet.loadFailure
            return fallback
        }
        return try {
            block()
        } catch (error: Throwable) {
            lastFailure = error.message ?: error::class.java.simpleName
            fallback
        }
    }

    override fun createManager(): Long = guard(0L) { NativeWallet.nativeCreateManager() }
    override fun managerError(manager: Long): String? = guard(null) { NativeWallet.nativeManagerError(manager) }
    override fun walletExists(manager: Long, path: String): Boolean =
        guard(false) { NativeWallet.nativeWalletExists(manager, path) }

    override fun createWallet(manager: Long, path: String, password: String, language: String, network: Int): Long =
        guard(0L) { NativeWallet.nativeCreateWallet(manager, path, password, language, network) }

    override fun recoverWallet(
        manager: Long, path: String, password: String, mnemonic: String, network: Int,
        restoreHeight: Long, seedOffset: String,
    ): Long = guard(0L) {
        NativeWallet.nativeRecoverWallet(manager, path, password, mnemonic, network, restoreHeight, seedOffset)
    }

    override fun openWallet(manager: Long, path: String, password: String, network: Int): Long =
        guard(0L) { NativeWallet.nativeOpenWallet(manager, path, password, network) }

    override fun closeWallet(manager: Long, wallet: Long, store: Boolean): Boolean =
        guard(false) { NativeWallet.nativeCloseWallet(manager, wallet, store) }

    override fun store(wallet: Long, path: String): Boolean = guard(false) { NativeWallet.nativeStore(wallet, path) }
    override fun error(wallet: Long): String? = guard(null) { NativeWallet.nativeError(wallet) }

    override fun initNetwork(
        wallet: Long, daemonAddress: String, daemonUser: String, daemonPassword: String,
        useSsl: Boolean, lightWallet: Boolean, proxyAddress: String,
    ): Boolean = guard(false) {
        NativeWallet.nativeInitNetwork(wallet, daemonAddress, daemonUser, daemonPassword, useSsl, lightWallet, proxyAddress)
    }

    override fun setProxy(wallet: Long, proxyAddress: String): Boolean =
        guard(false) { NativeWallet.nativeSetProxy(wallet, proxyAddress) }

    override fun setTrustedDaemon(wallet: Long, trusted: Boolean) {
        guard(Unit) { NativeWallet.nativeSetTrustedDaemon(wallet, trusted) }
    }

    override fun setupBackgroundSync(wallet: Long, syncType: Int, password: String, cachePassword: String): Boolean =
        guard(false) { NativeWallet.nativeSetupBackgroundSync(wallet, syncType, password, cachePassword) }

    override fun setRefreshFromHeight(wallet: Long, height: Long) {
        guard(Unit) { NativeWallet.nativeSetRefreshFromHeight(wallet, height) }
    }

    override fun startRefresh(wallet: Long) {
        guard(Unit) { NativeWallet.nativeStartRefresh(wallet) }
    }

    override fun pauseRefresh(wallet: Long) {
        guard(Unit) { NativeWallet.nativePauseRefresh(wallet) }
    }

    override fun refresh(wallet: Long): Boolean = guard(false) { NativeWallet.nativeRefresh(wallet) }
    override fun status(wallet: Long): Int = guard(1) { NativeWallet.nativeStatus(wallet) }
    override fun connected(wallet: Long): Boolean = guard(false) { NativeWallet.nativeConnected(wallet) }
    override fun blockChainHeight(wallet: Long): Long = guard(0L) { NativeWallet.nativeBlockChainHeight(wallet) }
    override fun daemonHeight(wallet: Long): Long = guard(0L) { NativeWallet.nativeDaemonHeight(wallet) }

    override fun seed(wallet: Long, seedOffset: String): String? = guard(null) { NativeWallet.nativeSeed(wallet, seedOffset) }
    override fun address(wallet: Long, account: Int, index: Int): String? =
        guard(null) { NativeWallet.nativeAddress(wallet, account, index) }

    override fun addressValid(address: String, network: Int): Boolean =
        guard(false) { NativeWallet.nativeAddressValid(address, network) }

    override fun balance(wallet: Long, account: Int): Long = guard(0L) { NativeWallet.nativeBalance(wallet, account) }
    override fun unlockedBalance(wallet: Long, account: Int): Long =
        guard(0L) { NativeWallet.nativeUnlockedBalance(wallet, account) }

    override fun addSubaddress(wallet: Long, account: Int, label: String) {
        guard(Unit) { NativeWallet.nativeAddSubaddress(wallet, account, label) }
    }

    override fun subaddressLabel(wallet: Long, account: Int, index: Int): String? =
        guard(null) { NativeWallet.nativeSubaddressLabel(wallet, account, index) }

    override fun numSubaddresses(wallet: Long, account: Int): Long =
        guard(0L) { NativeWallet.nativeNumSubaddresses(wallet, account) }

    override fun createTransaction(
        wallet: Long, dstAddress: String, paymentId: String, amount: Long, priority: Int, subaddrAccount: Int,
    ): Long = guard(0L) {
        NativeWallet.nativeCreateTransaction(wallet, dstAddress, paymentId, amount, priority, subaddrAccount)
    }

    override fun pendingStatus(pending: Long): Int = guard(1) { NativeWallet.nativePendingStatus(pending) }
    override fun pendingFee(pending: Long): Long = guard(0L) { NativeWallet.nativePendingFee(pending) }
    override fun pendingAmount(pending: Long): Long = guard(0L) { NativeWallet.nativePendingAmount(pending) }
    override fun pendingTxid(pending: Long): String? = guard(null) { NativeWallet.nativePendingTxid(pending) }
    override fun pendingError(pending: Long): String? = guard(null) { NativeWallet.nativePendingError(pending) }
    override fun pendingCommit(pending: Long): Boolean = guard(false) { NativeWallet.nativePendingCommit(pending) }
    override fun disposeTransaction(wallet: Long, pending: Long) {
        guard(Unit) { NativeWallet.nativeDisposeTransaction(wallet, pending) }
    }
}

/**
 * A deterministic wallet that never touches a chain.
 *
 * It exists so the screens, the fee path and the send path can run before the
 * engine `.so` ships, and so unit tests can drive exact numbers with an injected
 * clock. Everything it produces is labelled SIM on screen; it holds no keys and
 * cannot move real funds.
 */
class SimulatedWalletBackend(
    private val clock: () -> Long = System::currentTimeMillis,
    private val blocksPerSecond: Long = 2_500L,
    private val startHeight: Long = 3_402_000L,
    private val targetHeight: Long = 3_521_480L,
    private val feeBaseAtomic: Long = 30_000_000L,
    /** The demo balance a simulated wallet starts with, so the screens can be walked. */
    private val initialBalanceAtomic: Long = DEFAULT_BALANCE_ATOMIC,
) : WalletBackend {

    override val kind: BackendKind = BackendKind.SIMULATED
    override val engineInfo: String = "simulated wallet (no native library)"

    private class SimWallet(
        val path: String,
        val seed: String,
        var openedAtMs: Long,
        var start: Long,
        val labels: MutableMap<Int, String> = mutableMapOf(0 to WalletMeta.PRIMARY_LABEL),
        var nextIndex: Int = 1,
        var balanceAtomic: Long = 0L,
        var unlockedAtomic: Long = 0L,
    )

    private class SimPending(
        val wallet: Long,
        val to: String,
        val amountAtomic: Long,
        val feeAtomic: Long,
        var committed: Boolean = false,
        var txid: String? = null,
        var error: String? = null,
    )

    private val lock = Any()
    private val handles = AtomicLong(1_000L)
    private val pendingHandles = AtomicLong(500_000L)
    private val manager = AtomicLong(0L)
    private val wallets = ConcurrentHashMap<Long, SimWallet>()
    private val byPath = ConcurrentHashMap<String, SimWallet>()
    private val pendings = ConcurrentHashMap<Long, SimPending>()
    private val failure = AtomicReference<String?>(null)

    /** Test/preview hook: gives a simulated wallet a balance to draw. */
    fun fund(wallet: Long, atomic: Long, unlocked: Long = atomic) {
        wallets[wallet]?.let {
            it.balanceAtomic = atomic
            it.unlockedAtomic = unlocked
        }
    }

    override fun createManager(): Long {
        val existing = manager.get()
        if (existing != 0L) return existing
        manager.compareAndSet(0L, 1L)
        return manager.get()
    }

    override fun managerError(manager: Long): String? = failure.get()

    override fun walletExists(manager: Long, path: String): Boolean = byPath.containsKey(path)

    override fun createWallet(manager: Long, path: String, password: String, language: String, network: Int): Long {
        if (password.isBlank()) {
            failure.set("password must not be empty")
            return 0L
        }
        val wallet = SimWallet(
            path = path,
            seed = simulatedSeed(path),
            openedAtMs = clock(),
            // A freshly created wallet starts at the top of the chain.
            start = targetHeight,
            balanceAtomic = initialBalanceAtomic,
            unlockedAtomic = initialBalanceAtomic,
        )
        return register(wallet)
    }

    override fun recoverWallet(
        manager: Long, path: String, password: String, mnemonic: String, network: Int,
        restoreHeight: Long, seedOffset: String,
    ): Long {
        if (!SeedPhrase.isValid(mnemonic)) {
            failure.set("invalid mnemonic")
            return 0L
        }
        val wallet = SimWallet(
            path = path,
            seed = SeedPhrase.normalize(mnemonic),
            openedAtMs = clock(),
            start = restoreHeight.coerceIn(0L, targetHeight),
            balanceAtomic = initialBalanceAtomic,
            unlockedAtomic = initialBalanceAtomic,
        )
        return register(wallet)
    }

    override fun openWallet(manager: Long, path: String, password: String, network: Int): Long {
        val known = byPath[path]
        if (known == null) {
            failure.set("wallet not found")
            return 0L
        }
        if (password.isBlank()) {
            failure.set("invalid password")
            return 0L
        }
        return register(known)
    }

    private fun register(wallet: SimWallet): Long {
        val handle = handles.incrementAndGet()
        wallet.labels.putIfAbsent(0, WalletMeta.PRIMARY_LABEL)
        wallets[handle] = wallet
        byPath[wallet.path] = wallet
        return handle
    }

    override fun closeWallet(manager: Long, wallet: Long, store: Boolean): Boolean = wallets.remove(wallet) != null

    override fun store(wallet: Long, path: String): Boolean = wallets.containsKey(wallet)

    override fun error(wallet: Long): String? = failure.get()

    override fun initNetwork(
        wallet: Long, daemonAddress: String, daemonUser: String, daemonPassword: String,
        useSsl: Boolean, lightWallet: Boolean, proxyAddress: String,
    ): Boolean = wallets.containsKey(wallet)

    override fun setProxy(wallet: Long, proxyAddress: String): Boolean = wallets.containsKey(wallet)

    override fun setTrustedDaemon(wallet: Long, trusted: Boolean) = Unit

    override fun setupBackgroundSync(wallet: Long, syncType: Int, password: String, cachePassword: String): Boolean =
        wallets.containsKey(wallet)

    override fun setRefreshFromHeight(wallet: Long, height: Long) {
        wallets[wallet]?.let {
            it.start = height.coerceIn(0L, targetHeight)
            it.openedAtMs = clock()
        }
    }

    override fun startRefresh(wallet: Long) = Unit

    override fun pauseRefresh(wallet: Long) = Unit

    override fun refresh(wallet: Long): Boolean = wallets.containsKey(wallet)

    override fun status(wallet: Long): Int = if (wallets.containsKey(wallet)) 0 else 1

    override fun connected(wallet: Long): Boolean = wallets.containsKey(wallet)

    override fun blockChainHeight(wallet: Long): Long {
        val entry = wallets[wallet] ?: return 0L
        val elapsed = ((clock() - entry.openedAtMs) / 1000L).coerceAtLeast(0L)
        return (entry.start + elapsed * blocksPerSecond).coerceAtMost(targetHeight)
    }

    override fun daemonHeight(wallet: Long): Long = if (wallets.containsKey(wallet)) targetHeight else 0L

    override fun seed(wallet: Long, seedOffset: String): String? = wallets[wallet]?.seed

    override fun address(wallet: Long, account: Int, index: Int): String? {
        val entry = wallets[wallet] ?: return null
        return simulatedAddress(entry.path, index)
    }

    override fun addressValid(address: String, network: Int): Boolean = MoneroAddress.isPlausible(address)

    override fun balance(wallet: Long, account: Int): Long = wallets[wallet]?.balanceAtomic ?: 0L

    override fun unlockedBalance(wallet: Long, account: Int): Long = wallets[wallet]?.unlockedAtomic ?: 0L

    override fun addSubaddress(wallet: Long, account: Int, label: String) {
        val entry = wallets[wallet] ?: return
        synchronized(lock) {
            val index = entry.nextIndex++
            entry.labels[index] = label.ifBlank { "Subaddress $index" }
        }
    }

    override fun subaddressLabel(wallet: Long, account: Int, index: Int): String? =
        wallets[wallet]?.labels?.get(index)

    override fun numSubaddresses(wallet: Long, account: Int): Long {
        val entry = wallets[wallet] ?: return 0L
        return synchronized(lock) { entry.nextIndex.toLong() }
    }

    override fun createTransaction(
        wallet: Long, dstAddress: String, paymentId: String, amount: Long, priority: Int, subaddrAccount: Int,
    ): Long {
        val entry = wallets[wallet] ?: return 0L
        // wallet2's fee follows the transaction's size and the chosen priority,
        // not the amount: the same inputs cost the same for 0.01 or 1,000 XMR.
        val fee = when (priority) {
            1 -> feeBaseAtomic * 8 / 10
            3 -> feeBaseAtomic * 2
            else -> feeBaseAtomic
        }
        val pending = SimPending(wallet = wallet, to = dstAddress, amountAtomic = amount, feeAtomic = fee)
        if (!MoneroAddress.isPlausible(dstAddress)) pending.error = "invalid address"
        if (amount <= 0L) pending.error = "amount must be positive"
        if (entry.unlockedAtomic > 0L && amount + fee > entry.unlockedAtomic) pending.error = "not enough money"
        val handle = pendingHandles.incrementAndGet()
        if (pending.error == null) pending.txid = simulatedTxid(dstAddress, amount, handle)
        pendings[handle] = pending
        // A failed pending still carries a handle, exactly like wallet2: the
        // caller reads status/error and disposes it.
        return handle
    }

    override fun pendingStatus(pending: Long): Int = if (pendings[pending]?.error == null) 0 else 1

    override fun pendingFee(pending: Long): Long = pendings[pending]?.feeAtomic ?: 0L

    override fun pendingAmount(pending: Long): Long = pendings[pending]?.amountAtomic ?: 0L

    // Like wallet2: a built payment knows its txid, a delivered one has left the
    // pending list and reports an empty string.
    override fun pendingTxid(pending: Long): String? = pendings[pending]?.let { if (it.committed) "" else it.txid }

    override fun pendingError(pending: Long): String? = pendings[pending]?.error

    override fun pendingCommit(pending: Long): Boolean {
        val entry = pendings[pending] ?: return false
        if (entry.error != null) return false
        val wallet = wallets[entry.wallet] ?: return false
        synchronized(lock) {
            if (wallet.unlockedAtomic > 0L && entry.amountAtomic + entry.feeAtomic > wallet.unlockedAtomic) {
                entry.error = "not enough money"
                return false
            }
            if (wallet.unlockedAtomic > 0L) {
                wallet.balanceAtomic -= entry.amountAtomic + entry.feeAtomic
                wallet.unlockedAtomic -= entry.amountAtomic + entry.feeAtomic
            }
            entry.committed = true
        }
        return true
    }

    override fun disposeTransaction(wallet: Long, pending: Long) {
        pendings.remove(pending)
    }

    // ---------------------------------------------------------------- fixtures

    private fun simulatedSeed(path: String): String {
        val source = mutableListOf(
            "lamb", "orbit", "tidal", "ember", "basin", "quiet", "vivid", "cobalt",
            "ridge", "signal", "harbor", "mossy", "ember", "tundra", "velvet", "zephyr",
            "amber", "birch", "cider", "drift", "fjord", "glint", "hollow", "ivory",
            "juniper",
        )
        val salt = path.hashCode()
        return source.mapIndexed { index, word -> if ((salt shr (index % 16)) and 1 == 1 && index < 24) flip(word) else word }
            .joinToString(" ")
    }

    private fun flip(word: String): String = if (word.first() <= 'm') "z$word" else "b$word"

    private fun simulatedAddress(path: String, index: Int): String {
        val digest = MessageDigest.getInstance("SHA-256").digest("$path/$index".toByteArray())
        val alphabet = BASE58
        val builder = StringBuilder(95)
        builder.append(if (index == 0) '4' else '8')
        var counter = 0
        while (builder.length < 95) {
            val byte = digest[counter % digest.size].toInt() and 0xFF
            builder.append(alphabet[byte % alphabet.length])
            counter++
        }
        return builder.toString()
    }

    private fun simulatedTxid(to: String, amount: Long, pending: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$to:$amount:$pending".toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val BASE58 = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
        const val DEFAULT_BALANCE_ATOMIC = 4_821_500_000_000L
    }
}
