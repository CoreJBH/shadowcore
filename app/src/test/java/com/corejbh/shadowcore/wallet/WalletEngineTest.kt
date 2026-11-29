package com.corejbh.shadowcore.wallet

import kotlinx.coroutines.ExperimentalCoroutinesApi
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

    /** Counts the disposals so a leak (or a double free) fails a test. */
    private class CountingBackend(private val inner: SimulatedWalletBackend) : WalletBackend by inner {
        var disposes = 0
            private set

        override fun disposeTransaction(pending: Long) {
            disposes++
            inner.disposeTransaction(pending)
        }
    }
}
