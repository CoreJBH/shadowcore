package com.corejbh.shadowcore.wallet

import com.corejbh.shadowcore.data.settings.AppSettings
import com.corejbh.shadowcore.data.vault.KeyVault
import com.corejbh.shadowcore.model.VaultKey
import com.corejbh.shadowcore.telemetry.LocalLog
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** An in-memory stand-in for the Tink vault, the same interface the app uses. */private class FakeVault : KeyVault {
    val values = mutableMapOf<VaultKey, ByteArray>()

    override suspend fun put(key: VaultKey, value: ByteArray) {
        values[key] = value
    }

    override suspend fun get(key: VaultKey): ByteArray? = values[key]

    override suspend fun remove(key: VaultKey) {
        values.remove(key)
    }

    override suspend fun rotate() = Unit
}

@OptIn(ExperimentalCoroutinesApi::class)
class WalletRepositoryTest {

    private var now = 1_700_000_000_000L
    private val seed25 = "lamb orbit tidal ember basin quiet vivid cobalt ridge signal harbor mossy " +
        "tundra velvet zephyr amber birch cider drift fjord glint hollow ivory juniper walnut"

private class Harness(
        val vault: FakeVault,
        val settings: MutableStateFlow<AppSettings>,
        val engine: WalletEngine,
        val linked: MutableList<String>,
        val repository: WalletRepository,
    )

    private fun harness(
        scope: TestScope,
        settings: MutableStateFlow<AppSettings> = MutableStateFlow(AppSettings()),
        /** Wraps the simulated backend, for tests that watch the engine calls. */
        wrap: ((WalletBackend) -> WalletBackend)? = null,
    ): Harness {
        val root = Files.createTempDirectory("shadowcore-repo").toFile()
        val simulated = SimulatedWalletBackend(
            clock = { now },
            startHeight = 3_400_000L,
            targetHeight = 3_521_480L,
        )
        val backend: WalletBackend = wrap?.invoke(simulated) ?: simulated
        val engine = WalletEngine(
            layout = WalletEngine.WalletLayout(File(root, "wallet"), File(root, "wallet-bg")),
            io = scope.backgroundScope,
            backend = backend,
            clock = { now },
        )
        val vault = FakeVault()
        val linked = mutableListOf<String>()
        val repository = WalletRepository(
            engine = engine,
            store = WalletStore(vault),
            vault = vault,
            settings = settings,
            log = LocalLog(),
            scope = scope.backgroundScope,
            clock = { now },
            onWalletAddress = { address -> linked += address },
        )
        return Harness(vault, settings, engine, linked, repository)
    }

    @Test
    fun createsAWalletStoresTheSecretAndLinksMining() = runTest {
        // The simulated engine, reporting itself as the real one.
        val h = harness(this, wrap = { inner ->
            object : WalletBackend by inner {
                override val kind = BackendKind.NATIVE
            }
        })
        val created = h.repository.create("password1", "")
        assertTrue(created is WalletRepository.Created.Ok)
        val seed = (created as WalletRepository.Created.Ok).seed
        assertEquals(25, SeedPhrase.words(seed).size)

        h.engine.refreshSnapshot()
        val model = h.repository.state.value
        assertEquals(WalletPhase.READY, model.phase)
        assertTrue(model.open)
        assertEquals(4_821_500_000_000L, h.engine.snapshot.value.balance)

        // The password is in the vault; the seed is not.
        assertEquals("password1", h.vault.getText(VaultKey.WALLET_PASSWORD))
        assertNull(h.vault.getText(VaultKey.WALLET_SEED_REF))
        val stored = h.vault.getText(VaultKey.WALLET_META)
        assertNotNull(stored)
        assertFalse(stored!!.contains("lamb"))
        assertFalse(stored.contains("orbit"))

        val meta = WalletMetaCodec.decode(stored)!!
        assertEquals(meta.address, model.meta!!.address)
        assertTrue(meta.address.startsWith("4"))
        assertEquals(1, meta.subaddresses.size)

        // WALLET -> MINE: the address reached the link exactly once.
        assertEquals(listOf(meta.address), h.linked)
        assertEquals(meta.address, model.payoutAddress)
    }

    @Test
    fun aSimulatedWalletNeverBecomesTheMiningPayout() = runTest {
        val h = harness(this)
        h.repository.create("password1", "")
        assertTrue(h.repository.state.value.meta!!.address.isNotBlank())
        assertEquals("", h.repository.state.value.payoutAddress)
        assertEquals(emptyList<String>(), h.linked)
    }

    @Test
    fun creatingWithAPassphraseRecoversTheSameSeedWithAnOffset() = runTest {
        val h = harness(this)
        val created = h.repository.create("password1", "correcthorse")
        assertTrue(created is WalletRepository.Created.Ok)
        val seed = (created as WalletRepository.Created.Ok).seed
        val words = SeedPhrase.words(seed)
        assertEquals(25, words.size)
        assertEquals("correcthorse", words.last())
        assertTrue(h.repository.state.value.meta!!.passphrase)
        assertEquals(WalletPhase.READY, h.repository.state.value.phase)
    }

    @Test
    fun restoresFromASeedAtTheChosenHeight() = runTest {
        val h = harness(this)
        val created = h.repository.restore(seed25, 3_300_000L, "", "password1")
        assertTrue(created is WalletRepository.Created.Ok)
        val meta = h.repository.state.value.meta!!
        assertEquals(3_300_000L, meta.restoreHeight)
        assertFalse(meta.passphrase)
        assertEquals("password1", h.vault.getText(VaultKey.WALLET_PASSWORD))
    }

    @Test
    fun refusesASeedThatIsNotTwentyFiveWords() = runTest {
        val h = harness(this)
        val created = h.repository.restore("lamb orbit tidal", 3_300_000L, "", "password1")
        assertTrue(created is WalletRepository.Created.Failed)
        assertFalse(h.repository.state.value.open)
        assertNull(h.vault.getText(VaultKey.WALLET_META))
    }

    @Test
    fun refusesAWeakWalletPassword() = runTest {
        val h = harness(this)
        assertTrue(h.repository.create("short", "") is WalletRepository.Created.Failed)
        assertTrue(h.repository.create("12345678", "") is WalletRepository.Created.Failed)
        assertTrue(h.repository.restore(seed25, 3_300_000L, "", "short") is WalletRepository.Created.Failed)
    }

    @Test
    fun quotesAndSendsAPaymentIntoTheJournal() = runTest {
        val h = harness(this)
        h.repository.create("password1", "")
        val address = "4" + "B".repeat(94)
        val quote = h.repository.quote(address, 420_000_000_000L, WalletEngine.Priority.MEDIUM)
        assertTrue(quote is WalletRepository.QuoteResult.Ok)
        val prepared = (quote as WalletRepository.QuoteResult.Ok).prepared

        val sent = h.repository.send(prepared)
        assertTrue(sent is WalletRepository.SendOutcome.Ok)
        val result = sent as WalletRepository.SendOutcome.Ok
        assertEquals(64, result.txid.length)
        assertEquals(1, result.journal.size)
        assertEquals(TxDirection.SENT, result.journal.first().direction)
        assertEquals(address, result.journal.first().counterparty)
        assertEquals(420_000_000_000L, result.journal.first().amountAtomic)
        assertTrue(result.feeAtomic > 0)

        val stored = h.vault.getText(VaultKey.WALLET_JOURNAL)
        assertNotNull(stored)
        assertEquals(1, TxJournalCodec.decode(stored!!).size)
    }

    @Test
    fun aPaymentTheNodeNeverConfirmedStaysInTheJournalWithItsTxid() = runTest {
        val h = harness(this, wrap = { inner ->
            object : WalletBackend by inner {
                override fun pendingCommit(pending: Long) = false
                override fun pendingError(pending: Long) =
                    "no connection to daemon. Please make sure daemon is running."
            }
        })
        h.repository.create("password1", "")
        val address = "4" + "B".repeat(94)
        val quote = h.repository.quote(address, 420_000_000_000L, WalletEngine.Priority.MEDIUM)
        val sent = h.repository.send((quote as WalletRepository.QuoteResult.Ok).prepared)

        assertTrue(sent is WalletRepository.SendOutcome.Unconfirmed)
        val stored = TxJournalCodec.decode(h.vault.getText(VaultKey.WALLET_JOURNAL)!!)
        assertEquals(1, stored.size)
        assertEquals((sent as WalletRepository.SendOutcome.Unconfirmed).txid, stored.first().txid)
        assertTrue(stored.first().unconfirmed)
    }

    @Test
    fun aFailedQuoteLeavesNoJournalEntry() = runTest {
        val h = harness(this)
        h.repository.create("password1", "")
        val quote = h.repository.quote("4short", 420_000_000_000L, WalletEngine.Priority.MEDIUM)
        assertTrue(quote is WalletRepository.QuoteResult.Failed)
        assertTrue(h.repository.state.value.journal.isEmpty())
    }

    @Test
    fun subaddressesAreLabelledAndPersisted() = runTest {
        val h = harness(this)
        h.repository.create("password1", "")
        val added = h.repository.addSubaddress("Savings")
        assertTrue(added is WalletRepository.SubaddressResult.Ok)
        val entry = (added as WalletRepository.SubaddressResult.Ok).entry
        assertEquals(1, entry.index)
        assertEquals("Savings", entry.label)
        assertTrue(added.address!!.startsWith("8"))

        val meta = WalletMetaCodec.decode(h.vault.getText(VaultKey.WALLET_META)!!)!!
        assertEquals(2, meta.subaddresses.size)
        assertEquals("Savings", meta.subaddresses[1].label)

        assertTrue(h.repository.addSubaddress("savings") is WalletRepository.SubaddressResult.Failed)
    }

    @Test
    fun theRpcLoginFromTheNodeTabReachesTheEngine() = runTest {
        lateinit var recorder: RecordingBackend
        val settings = MutableStateFlow(AppSettings(nodeRpcUser = "worker", nodeTrusted = true))
        val h = harness(this, settings) { inner -> RecordingBackend(inner).also { recorder = it } }
        h.vault.putText(VaultKey.NODE_RPC_PASSWORD, "s3cret")

        h.repository.create("password1", "")

        assertEquals("worker", recorder.user)
        assertEquals("s3cret", recorder.password)
        assertEquals(true, recorder.trusted)
        assertEquals(
            "the standard scan is the only one a public-facing node can serve",
            false, recorder.lightWallet,
        )
    }

    @Test
    fun aWalletOnlyNodeKeepsItsOwnLogin() = runTest {
        lateinit var recorder: RecordingBackend
        val settings = MutableStateFlow(
            AppSettings(
                nodeRpcUser = "noderpc",
                nodeTrusted = false,
                walletNodeFollow = false,
                walletNodeHost = "192.168.0.24",
                walletNodeRpcUser = "walletrpc",
                walletNodeTrusted = true,
            ),
        )
        val h = harness(this, settings) { inner -> RecordingBackend(inner).also { recorder = it } }
        h.vault.putText(VaultKey.WALLET_NODE_RPC_PASSWORD, "walletpw")
        h.vault.putText(VaultKey.NODE_RPC_PASSWORD, "nodepw")

        h.repository.create("password1", "")

        assertEquals("walletrpc", recorder.user)
        assertEquals("walletpw", recorder.password)
        assertEquals(true, recorder.trusted)
    }

    @Test
    fun theMaxAmountLeavesTheFeeBack() = runTest {        val h = harness(this)
        h.repository.create("password1", "")
        val max = h.repository.maxSpendable("4" + "B".repeat(94), WalletEngine.Priority.MEDIUM)
        assertNotNull(max)
        assertTrue(max!! > 0)
        assertTrue(max < 4_821_500_000_000L)
        // The amount quoted for spending exactly that much still fits.
        val quote = h.repository.quote("4" + "B".repeat(94), max, WalletEngine.Priority.MEDIUM)
        assertTrue(quote is WalletRepository.QuoteResult.Ok)
    }

    @Test
    fun aSecondStartReopensTheStoredWallet() = runTest {
        val settings = MutableStateFlow(AppSettings())
        val first = harness(this, settings)
        val created = first.repository.create("password1", "") as WalletRepository.Created.Ok
        val address = created.meta.address
        first.repository.closeWallet()
        assertEquals(WalletPhase.NO_WALLET, first.repository.state.value.phase)

        // Same vault and engine, a fresh repository: this is what a relaunch does.
        val reopened = WalletRepository(
            engine = first.engine,
            store = WalletStore(first.vault),
            vault = first.vault,
            settings = settings,
            log = LocalLog(),
            scope = backgroundScope,
            clock = { now },
        )
        reopened.bootstrap()
        advanceUntilIdle()
        assertEquals(WalletPhase.READY, reopened.state.value.phase)
        assertEquals(address, reopened.state.value.meta!!.address)
    }

    @Test
    fun anUnreadablePasswordIsReportedNotGuessed() = runTest {
        val h = harness(this)
        h.repository.create("password1", "")
        h.repository.closeWallet()
        // A Keystore rotation makes the ciphertext unreadable: the vault returns null.
        h.vault.remove(VaultKey.WALLET_PASSWORD)

        val reopened = WalletRepository(
            engine = h.engine,
            store = WalletStore(h.vault),
            vault = h.vault,
            settings = h.settings,
            log = LocalLog(),
            scope = backgroundScope,
            clock = { now },
        )
        reopened.bootstrap()
        advanceUntilIdle()
        assertEquals(WalletPhase.ERROR, reopened.state.value.phase)
        assertNotNull(reopened.state.value.error)
    }

    @Test
    fun markingTheSeedBackedUpSurvivesInTheVault() = runTest {
        val h = harness(this)
        h.repository.create("password1", "")
        h.repository.markSeedBackedUp()
        assertTrue(h.repository.state.value.meta!!.seedBackedUp)
        val meta = WalletMetaCodec.decode(h.vault.getText(VaultKey.WALLET_META)!!)!!
        assertTrue(meta.seedBackedUp)
    }
}

/** Watches the network the engine was told to use, for the RPC-login tests. */
private class RecordingBackend(private val inner: WalletBackend) : WalletBackend by inner {
    var user: String? = null
        private set
    var password: String? = null
        private set
    var trusted: Boolean? = null
        private set
    var lightWallet: Boolean? = null
        private set
    var daemon: String? = null
        private set

    override fun initNetwork(
        wallet: Long, daemonAddress: String, daemonUser: String, daemonPassword: String,
        useSsl: Boolean, lightWallet: Boolean, proxyAddress: String,
    ): Boolean {
        daemon = daemonAddress
        user = daemonUser
        password = daemonPassword
        this.lightWallet = lightWallet
        return inner.initNetwork(wallet, daemonAddress, daemonUser, daemonPassword, useSsl, lightWallet, proxyAddress)
    }

    override fun setTrustedDaemon(wallet: Long, trusted: Boolean) {
        this.trusted = trusted
        inner.setTrustedDaemon(wallet, trusted)
    }
}
