package com.corejbh.shadowcore.wallet

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class WalletEngineTest {

    private var now = 1_700_000_000_000L

    private val daemon = "https://node.moneroworld.com:18089"
    private val address = "4" + "A".repeat(94)

    private fun layout(): WalletEngine.WalletLayout {
        val root = Files.createTempDirectory("shadowcore-wallet").toFile()
        return WalletEngine.WalletLayout(File(root, "wallet"), File(root, "wallet-bg"))
    }

    private fun simulated() = SimulatedWalletBackend(
        clock = { now },
        startHeight = 3_400_000L,
        targetHeight = 3_521_480L,
    )

    private fun engine(
        scope: TestScope,
        backend: WalletBackend = simulated(),
        layout: WalletEngine.WalletLayout = layout(),
    ) = WalletEngine(layout, scope.backgroundScope, backend, { now })

    private fun request(name: String = WalletMeta.DEFAULT_NAME, generate: Boolean = true) =
        WalletEngine.OpenRequest(
            name = name,
            password = "password1",
            daemon = daemon,
            useSsl = true,
            generate = generate,
        )

    @Test
    fun createsAWalletAndReportsTheEngineNumbers() = runTest {
        val engine = engine(this)
        val opened = engine.open(request())
        assertTrue(opened is WalletEngine.OpenResult.Opened)
        assertTrue(engine.isOpen)
        assertEquals(1, (opened as WalletEngine.OpenResult.Opened).generation)
        assertNotNull(opened.address)

        engine.refreshSnapshot()
        val snapshot = engine.snapshot.value
        assertEquals(WalletEngine.Status.OK, snapshot.status)
        assertTrue(snapshot.connected)
        assertEquals(snapshot.daemonHeight, snapshot.height)
        assertFalse(snapshot.syncing)
        assertEquals(4_821_500_000_000L, snapshot.balance)
        assertEquals(100, snapshot.percent)
        engine.close()
        assertFalse(engine.isOpen)
        assertEquals(0L, engine.snapshot.value.balance)
    }

    @Test
    fun aRestoredWalletScansForwardFromItsHeight() = runTest {
        val engine = engine(this)
        val seed = "lamb orbit tidal ember basin quiet vivid cobalt ridge signal harbor mossy " +
            "tundra velvet zephyr amber birch cider drift fjord glint hollow ivory juniper walnut"
        val opened = engine.open(
            WalletEngine.OpenRequest(
                name = "restored",
                password = "password1",
                daemon = daemon,
                useSsl = true,
                restore = WalletEngine.Restore(seed, 3_400_000L),
            ),
        )
        assertTrue(opened is WalletEngine.OpenResult.Opened)
        engine.refreshSnapshot()
        assertEquals(3_400_000L, engine.snapshot.value.height)
        assertTrue(engine.snapshot.value.syncing)
        val before = engine.snapshot.value.progress

        now += 20_000L // 20 s * 2,500 blocks/s
        engine.refreshSnapshot()
        assertEquals(3_450_000L, engine.snapshot.value.height)
        assertTrue(engine.snapshot.value.progress > before)
        engine.close()
    }

    @Test
    fun aRefusedCreationIsAReportedFailureNotACrash() = runTest {
        val engine = engine(this)
        val result = engine.open(request().copy(password = ""))
        assertTrue(result is WalletEngine.OpenResult.Failed)
        assertFalse(engine.isOpen)
    }

    @Test
    fun theWalletAddressAndSeedComeBackFromTheEngine() = runTest {
        val engine = engine(this)
        engine.open(request())
        val primary = engine.address(0, 0)
        assertNotNull(primary)
        assertTrue(primary!!.startsWith("4"))
        assertEquals(95, primary.length)

        val sub = engine.newSubaddress("Savings")
        assertNotNull(sub)
        assertEquals(1, sub!!.index)
        assertTrue(sub.address!!.startsWith("8"))
        assertEquals("Savings", engine.subaddressLabel(1))

        val seed = engine.seed()
        assertNotNull(seed)
        assertEquals(25, SeedPhrase.words(seed!!).size)
        engine.close()
    }

    @Test
    fun aQuoteIsPreparedAndCommittedOnceWithOneDispose() = runTest {
        val counting = CountingBackend(simulated())
        val engine = engine(this, counting)
        engine.open(request())
        val amount = 1_000_000_000_000L

        val prepared = engine.prepareSend(address, amount)
        assertTrue(prepared is WalletEngine.SendPreparation.Ready)
        val send = (prepared as WalletEngine.SendPreparation.Ready).prepared
        assertTrue(send.feeAtomic > 0)
        assertEquals(amount + send.feeAtomic, send.totalAtomic)

        val result = engine.commit(send)
        assertTrue(result is WalletEngine.SendResult.Sent)
        assertEquals(64, (result as WalletEngine.SendResult.Sent).txid.length)
        assertEquals(1, counting.disposes)

        // A second commit of the same quote is refused and disposes nothing more.
        assertTrue(engine.commit(send) is WalletEngine.SendResult.Failed)
        assertEquals(1, counting.disposes)
        engine.close()
    }

    @Test
    fun theTxidIsReadBeforeTheCommitAndNeverAfterASuccess() = runTest {
        val calls = mutableListOf<String>()
        val inner = simulated()
        val engine = engine(this, object : WalletBackend by inner {
            override fun pendingTxid(pending: Long): String? {
                calls += "txid"
                return inner.pendingTxid(pending)
            }

            override fun pendingCommit(pending: Long): Boolean {
                calls += "commit"
                return inner.pendingCommit(pending)
            }
        })
        engine.open(request())
        val quote = engine.prepareSend(address, 1_000_000L) as WalletEngine.SendPreparation.Ready
        assertTrue(engine.commit(quote.prepared) is WalletEngine.SendResult.Sent)
        assertEquals(listOf("txid", "commit"), calls)
        engine.close()
    }

    @Test
    fun aPaymentWithoutATxidIsNotSent() = runTest {
        val backend = FailingCommitBackend(simulated(), before = "", after = "", error = null)
        assertTrue(commitWith(this, backend) is WalletEngine.SendResult.Failed)
        assertEquals(0, backend.commits)
    }

    @Test
    fun onlyARefusalByTheDaemonCountsAsNotSent() = runTest {
        for (error in listOf(
            "transaction <aa> was rejected by daemon with status: Failed",
            "daemon is busy. Please try again later.",
        )) {
            val result = commitWith(this, FailingCommitBackend(simulated(), "aa", "aa", error))
            assertTrue(error, result is WalletEngine.SendResult.Failed)
        }
        for (error in listOf("no connection to daemon. Please make sure daemon is running.", "unknown error", null)) {
            val result = commitWith(this, FailingCommitBackend(simulated(), "aa", "aa", error))
            assertTrue("$error", result is WalletEngine.SendResult.Unconfirmed)
            assertEquals("aa", (result as WalletEngine.SendResult.Unconfirmed).txid)
        }
    }

    @Test
    fun aPartlyDeliveredPaymentIsNotReportedAsFailed() = runTest {
        val backend = FailingCommitBackend(
            simulated(), before = "aa,bb,cc", after = "bb,cc",
            error = "transaction <bb> was rejected by daemon with status: Failed",
        )
        val result = commitWith(this, backend)
        assertTrue(result is WalletEngine.SendResult.Unconfirmed)
        assertEquals("aa,bb,cc", (result as WalletEngine.SendResult.Unconfirmed).txid)
        assertTrue(result.message!!.contains("1 of 3"))
    }

    private suspend fun commitWith(scope: TestScope, backend: WalletBackend): WalletEngine.SendResult {
        val engine = engine(scope, backend)
        engine.open(request())
        val quote = engine.prepareSend(address, 1_000_000L) as WalletEngine.SendPreparation.Ready
        return engine.commit(quote.prepared).also { engine.close() }
    }

    /** A commit that fails the way wallet2 does: what was not delivered stays pending. */
    private class FailingCommitBackend(
        private val inner: SimulatedWalletBackend,
        private val before: String,
        private val after: String,
        private val error: String?,
    ) : WalletBackend by inner {
        var commits = 0
            private set

        override fun pendingTxid(pending: Long): String = if (commits == 0) before else after
        override fun pendingError(pending: Long): String? = error
        override fun pendingCommit(pending: Long): Boolean {
            commits++
            return false
        }
    }

    @Test
    fun aDiscardedQuoteIsDisposedOnce() = runTest {
        val counting = CountingBackend(simulated())
        val engine = engine(this, counting)
        engine.open(request())
        val prepared = engine.prepareSend(address, 500_000_000_000L) as WalletEngine.SendPreparation.Ready
        engine.discard(prepared.prepared)
        assertEquals(1, counting.disposes)
        engine.discard(prepared.prepared)
        assertEquals(1, counting.disposes)
        engine.close()
    }

    @Test
    fun anExpiredQuoteIsRefusedAndDisposed() = runTest {
        val counting = CountingBackend(simulated())
        val engine = engine(this, counting)
        engine.open(request())
        val prepared = engine.prepareSend(address, 500_000_000_000L) as WalletEngine.SendPreparation.Ready
        now += WalletEngine.QUOTE_TTL_MS + 1_000L
        val result = engine.commit(prepared.prepared)
        assertTrue(result is WalletEngine.SendResult.Failed)
        assertEquals(WalletEngine.Failure.QUOTE_EXPIRED, (result as WalletEngine.SendResult.Failed).failure)
        assertEquals(1, counting.disposes)
        engine.close()
    }

    @Test
    fun theFeeCanBeQuotedWithoutKeepingAHandle() = runTest {
        val counting = CountingBackend(simulated())
        val engine = engine(this, counting)
        engine.open(request())
        val fee = engine.estimateFee(address, 1_000_000_000_000L)
        assertNotNull(fee)
        assertTrue(fee!! > 0)
        assertEquals(1, counting.disposes)
        engine.close()
    }

    @Test
    fun anInvalidAddressIsRefusedByTheQuote() = runTest {
        val counting = CountingBackend(simulated())
        val engine = engine(this, counting)
        engine.open(request())
        val result = engine.prepareSend("4short", 1_000_000_000L)
        assertTrue(result is WalletEngine.SendPreparation.Failed)
        assertEquals(1, counting.disposes)
        engine.close()
    }

    @Test
    fun aClosedWalletRefusesAQuote() = runTest {
        val engine = engine(this)
        val result = engine.prepareSend(address, 1_000_000L)
        assertTrue(result is WalletEngine.SendPreparation.Failed)
        assertEquals(
            WalletEngine.Failure.WALLET_CLOSED,
            (result as WalletEngine.SendPreparation.Failed).failure,
        )
    }

    @Test
    fun closingTheWalletReleasesEveryLiveQuote() = runTest {
        val counting = CountingBackend(simulated())
        val engine = engine(this, counting)
        engine.open(request())
        engine.prepareSend(address, 100_000_000_000L)
        engine.prepareSend(address, 200_000_000_000L)
        engine.close()
        assertEquals(2, counting.disposes)
    }

    @Test
    fun walletFilesAreFoundAndThrowawayFilesAreRemoved() = runTest {
        val layout = layout()
        val engine = engine(this, layout = layout)
        engine.open(request())
        assertTrue(engine.walletExists(WalletMeta.DEFAULT_NAME))
        assertFalse(engine.walletExists("nothing-here"))
        engine.close()

        val tempKeys = File(layout.walletDir, "shadowcore.gen.keys").apply {
            parentFile?.mkdirs()
            writeText("x")
        }
        assertTrue(tempKeys.isFile)
        engine.forgetFiles("shadowcore.gen")
        assertFalse(tempKeys.isFile)
    }

    @Test
    fun aReconnectKeepsTheWalletOpen() = runTest {
        val engine = engine(this)
        engine.open(request())
        assertTrue(engine.reconnect("http://127.0.0.1:18081", useSsl = false, proxy = "127.0.0.1:9050"))
        assertTrue(engine.isOpen)
        engine.refreshSnapshot()
        assertEquals(WalletEngine.Status.OK, engine.snapshot.value.status)
        engine.close()
    }

    /**
     * The request has to reach the engine as the user configured it: the daemon
     * login of a `--rpc-login` monerod, the trust flag of a node the user runs,
     * and a normal (not light-wallet) scan. All three were hardcoded before.
     */
    @Test
    fun theOpenRequestReachesTheEngineWithoutBeingRewritten() = runTest {
        val recorder = RecordingBackend(simulated())
        val engine = engine(this, recorder)
        engine.open(
            request().copy(
                daemonUser = "worker",
                daemonPassword = "s3cret",
                trustedDaemon = true,
                proxy = "127.0.0.1:9050",
            ),
        )
        assertEquals("https://node.moneroworld.com:18089", recorder.lastDaemon)
        assertEquals("worker", recorder.lastUser)
        assertEquals("s3cret", recorder.lastPassword)
        assertEquals(true, recorder.lastUseSsl)
        assertEquals("127.0.0.1:9050", recorder.lastProxy)
        assertEquals(
            "light wallet must be off: a public node cannot serve output lookups",
            false, recorder.lastLightWallet,
        )
        assertEquals(true, recorder.lastTrusted)
        engine.close()
    }

    @Test
    fun aPublicNodeIsNotMarkedTrustedByDefault() = runTest {
        val recorder = RecordingBackend(simulated())
        val engine = engine(this, recorder)
        engine.open(request())
        assertEquals("", recorder.lastUser)
        assertEquals("", recorder.lastPassword)
        assertEquals(false, recorder.lastLightWallet)
        assertEquals(false, recorder.lastTrusted)
        engine.close()
    }

    @Test
    fun aReconnectCarriesTheNewDaemonLogin() = runTest {
        val recorder = RecordingBackend(simulated())
        val engine = engine(this, recorder)
        engine.open(request())
        assertTrue(
            engine.reconnect(
                "http://192.168.0.24:18081",
                useSsl = false,
                proxy = "",
                daemonUser = "me",
                daemonPassword = "pw2",
                trustedDaemon = true,
            ),
        )
        assertEquals("http://192.168.0.24:18081", recorder.lastDaemon)
        assertEquals("me", recorder.lastUser)
        assertEquals("pw2", recorder.lastPassword)
        assertEquals(false, recorder.lastLightWallet)
        assertEquals(true, recorder.lastTrusted)
        engine.close()
    }

    /** The request is logged and inspected; it must not carry the seed or a password. */
    @Test
    fun theRequestTextNeverPrintsThePasswordOrTheSeed() {
        val text = request().copy(
            daemonUser = "worker",
            daemonPassword = "s3cret",
            restore = WalletEngine.Restore("lamb orbit tidal", 3_400_000L),
        ).toString()
        assertFalse(text.contains("s3cret"))
        assertFalse(text.contains("orbit"))
        assertTrue(text.contains("<redacted>"))
    }

    /**
     * The engine counts subaddresses; the app used to scan a fixed 0..20, so the
     * 21st one could not be found. The index now comes from the count itself.
     */
    @Test
    fun subaddressNumberTwentyFiveIsFound() = runTest {
        val engine = engine(this)
        engine.open(request())
        var last: WalletEngine.NewSubaddress? = null
        for (index in 1..25) {
            last = engine.newSubaddress("Label $index")
            assertNotNull("subaddress $index was not resolved", last)
            assertEquals(index, last!!.index)
        }
        assertNotNull(last!!.address)
        engine.close()
    }

    /** Every disposal names the wallet that owns the pending handle. */
    @Test
    fun everyDisposalNamesItsWallet() = runTest {
        val probe = DisposeProbe(simulated())
        val engine = engine(this, probe)
        engine.open(request())
        val ready = engine.prepareSend(address, 1_000_000_000L) as WalletEngine.SendPreparation.Ready
        assertTrue(engine.commit(ready.prepared) is WalletEngine.SendResult.Sent)
        engine.close()
        assertEquals(1, probe.wallets.size)
        assertTrue("the dispose went out without a wallet handle", probe.wallets.all { it != 0L })
    }

    /**
     * `startSync` used to call `Wallet_startRefresh` outside the mutex, which is
     * a data race on wallet2 (it is not thread safe) and the one rule the whole
     * engine is built on. It now takes the same lock as every other call, so a
     * snapshot read cannot overlap it.
     */
    @Test
    fun startingTheScanIsSerialisedWithEveryOtherNativeCall() = runTest {
        val probe = OverlapBackend(simulated())
        val engine = engine(this, probe)
        engine.open(request())

        val sync = async(Dispatchers.IO) { engine.startSync() }
        assertTrue("startRefresh never ran", probe.entered.await(5, TimeUnit.SECONDS))
        val read = async(Dispatchers.IO) { engine.address(0, 0) }
        assertNotNull(read.await())
        sync.await()
        engine.close()

        assertEquals("two native calls ran at the same time", 1, probe.maxConcurrent)
    }

    @Test
    fun startingTheScanWithoutAWalletIsQuiet() = runTest {
        val engine = engine(this)
        engine.startSync()
        engine.pauseSync()
        assertFalse(engine.isOpen)
    }

    /**
     * The native pending handle is a heap address, and the allocator hands the
     * same address to the next quote once the previous one is disposed. A stale
     * [WalletEngine.PreparedSend] therefore must not be able to reach the quote
     * that took its place: identity is the engine's own quote number.
     */
    @Test
    fun aRecycledNativeHandleNeverRevivesAStaleQuote() = runTest {
        val recycling = RecyclingBackend(simulated())
        val engine = engine(this, recycling)
        engine.open(request())

        val first = engine.prepareSend(address, 100_000_000_000L) as WalletEngine.SendPreparation.Ready
        engine.discard(first.prepared)

        val second = engine.prepareSend(address, 200_000_000_000L) as WalletEngine.SendPreparation.Ready
        assertEquals(
            "the backend did not reuse the address, the test proves nothing",
            RecyclingBackend.HANDLE, recycling.lastHandleIssued,
        )

        // The old quote is gone by its own number, even though the address lives.
        val stale = engine.commit(first.prepared)
        assertTrue(stale is WalletEngine.SendResult.Failed)
        assertEquals(
            WalletEngine.Failure.QUOTE_EXPIRED,
            (stale as WalletEngine.SendResult.Failed).failure,
        )

        // And the quote that owns the address is still there, untouched.
        val sent = engine.commit(second.prepared)
        assertTrue(sent is WalletEngine.SendResult.Sent)
        engine.close()
        assertEquals(2, recycling.disposes)
    }

    /** Remembers what the engine was told about the network. */
    private class RecordingBackend(private val inner: SimulatedWalletBackend) : WalletBackend by inner {
        var lastDaemon: String? = null
        var lastUser: String? = null
        var lastPassword: String? = null
        var lastUseSsl: Boolean? = null
        var lastLightWallet: Boolean? = null
        var lastProxy: String? = null
        var lastTrusted: Boolean? = null

        override fun initNetwork(
            wallet: Long, daemonAddress: String, daemonUser: String, daemonPassword: String,
            useSsl: Boolean, lightWallet: Boolean, proxyAddress: String,
        ): Boolean {
            lastDaemon = daemonAddress
            lastUser = daemonUser
            lastPassword = daemonPassword
            lastUseSsl = useSsl
            lastLightWallet = lightWallet
            lastProxy = proxyAddress
            return inner.initNetwork(wallet, daemonAddress, daemonUser, daemonPassword, useSsl, lightWallet, proxyAddress)
        }

        override fun setTrustedDaemon(wallet: Long, trusted: Boolean) {
            lastTrusted = trusted
            inner.setTrustedDaemon(wallet, trusted)
        }
    }

    /** Records the wallet handle each disposal was called with. */
    private class DisposeProbe(private val inner: SimulatedWalletBackend) : WalletBackend by inner {
        val wallets = mutableListOf<Long>()

        override fun disposeTransaction(wallet: Long, pending: Long) {
            wallets += wallet
            inner.disposeTransaction(wallet, pending)
        }
    }

    /** Counts the disposals so a leak (or a double free) fails a test. */
    /**
     * v1.0.0 crashed on CREATE WALLET: the engine's `Wallet_setupBackgroundSync`
     * wrapper (monero_c 0.18.4.6-RC2) ignores the syncType argument and builds
     * std::string() from the cache password without a null check, so the null the
     * engine used to send there was strlen(NULL) inside the .so. Opening a wallet
     * must never reach that export.
     */
    @Test
    fun openingAWalletNeverCallsTheBackgroundSyncExport() = runTest {
        val backend = BackgroundSyncRecorder(simulated())
        val engine = engine(this, backend)
        assertTrue(engine.open(request()) is WalletEngine.OpenResult.Opened)
        assertEquals(0, backend.calls)

        // A re-link and a second open of the same file take the same path.
        engine.reconnect(daemon, true, "")
        engine.close()
        assertTrue(engine.open(request(generate = false)) is WalletEngine.OpenResult.Opened)
        assertEquals(0, backend.calls)
        engine.close()
    }

    private class BackgroundSyncRecorder(private val inner: SimulatedWalletBackend) : WalletBackend by inner {
        var calls = 0
            private set

        override fun setupBackgroundSync(
            wallet: Long, syncType: Int, password: String, cachePassword: String,
        ): Boolean {
            calls++
            return inner.setupBackgroundSync(wallet, syncType, password, cachePassword)
        }
    }

    private class CountingBackend(private val inner: SimulatedWalletBackend) : WalletBackend by inner {
        var disposes = 0
            private set

        override fun disposeTransaction(wallet: Long, pending: Long) {
            disposes++
            inner.disposeTransaction(wallet, pending)
        }
    }

    /** Records how many native calls were inside the backend at the same time. */
    private class OverlapBackend(private val inner: SimulatedWalletBackend) : WalletBackend by inner {
        val entered = CountDownLatch(1)
        private val active = AtomicInteger(0)
        @Volatile
        var maxConcurrent = 0
            private set

        private fun <T> tracked(block: () -> T): T {
            val now = active.incrementAndGet()
            if (now > maxConcurrent) maxConcurrent = now
            try {
                return block()
            } finally {
                active.decrementAndGet()
            }
        }

        override fun startRefresh(wallet: Long) = tracked {
            entered.countDown()
            Thread.sleep(120)
            inner.startRefresh(wallet)
        }

        override fun address(wallet: Long, account: Int, index: Int): String? = tracked {
            inner.address(wallet, account, index)
        }
    }

    /** Hands every quote the same address, the way a recycling allocator would. */
    private class RecyclingBackend(private val inner: SimulatedWalletBackend) : WalletBackend by inner {
        private val alias = HashMap<Long, Long>()
        var disposes = 0
            private set
        @Volatile
        var lastHandleIssued = 0L
            private set

        private fun real(handle: Long): Long = alias[handle] ?: handle

        override fun createTransaction(
            wallet: Long, dstAddress: String, paymentId: String, amount: Long, priority: Int,
            subaddrAccount: Int,
        ): Long {
            val handle = inner.createTransaction(wallet, dstAddress, paymentId, amount, priority, subaddrAccount)
            if (handle == 0L) return 0L
            alias[HANDLE] = handle
            lastHandleIssued = HANDLE
            return HANDLE
        }

        override fun pendingStatus(pending: Long): Int = inner.pendingStatus(real(pending))
        override fun pendingFee(pending: Long): Long = inner.pendingFee(real(pending))
        override fun pendingAmount(pending: Long): Long = inner.pendingAmount(real(pending))
        override fun pendingTxid(pending: Long): String? = inner.pendingTxid(real(pending))
        override fun pendingError(pending: Long): String? = inner.pendingError(real(pending))
        override fun pendingCommit(pending: Long): Boolean = inner.pendingCommit(real(pending))

        override fun disposeTransaction(wallet: Long, pending: Long) {
            disposes++
            inner.disposeTransaction(wallet, real(pending))
            alias.remove(pending)
        }

        companion object {
            /** Deliberately not a value the simulated backend would hand out. */
            const val HANDLE = 0xDEAD_BEEFL
        }
    }
}
