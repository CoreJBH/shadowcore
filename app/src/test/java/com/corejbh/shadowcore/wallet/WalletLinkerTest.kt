package com.corejbh.shadowcore.wallet

import com.corejbh.shadowcore.data.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WalletLinkerTest {

    private fun model(address: String, backend: BackendKind = BackendKind.NATIVE) = WalletRepository.Model(
        addresses = if (address.isBlank()) emptyMap() else mapOf(0 to address),
        backend = backend,
    )

    /** The linker runs on an unconfined test scope so emissions land at once. */
    private fun TestScope.linker(
        settings: MutableStateFlow<AppSettings>,
        wallet: MutableStateFlow<WalletRepository.Model>,
        writes: MutableList<String>,
    ): WalletLinker {
        val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        return WalletLinker(settings, wallet, { writes += it }, scope).also { it.start() }
    }

    @Test
    fun autoModeFollowsTheWalletAddress() = runTest {
        val settings = MutableStateFlow(AppSettings(poolWalletAuto = true, walletAddress = ""))
        val wallet = MutableStateFlow(WalletRepository.Model())
        val writes = mutableListOf<String>()
        linker(settings, wallet, writes)

        wallet.value = model("4" + "A".repeat(94))
        advanceUntilIdle()
        assertEquals(listOf("4" + "A".repeat(94)), writes)

        // A second emission of the same address does not write again.
        wallet.value = model("4" + "A".repeat(94))
        advanceUntilIdle()
        assertEquals(1, writes.size)
    }

    @Test
    fun aSimulatedWalletIsNeverPaidTo() = runTest {
        val settings = MutableStateFlow(AppSettings(poolWalletAuto = true, walletAddress = ""))
        val wallet = MutableStateFlow(WalletRepository.Model())
        val writes = mutableListOf<String>()
        linker(settings, wallet, writes)

        wallet.value = model("4" + "A".repeat(94), BackendKind.SIMULATED)
        advanceUntilIdle()
        assertEquals(emptyList<String>(), writes)
    }

    @Test
    fun aManualAddressIsNeverOverwritten() = runTest {
        val manual = "8" + "B".repeat(94)
        val settings = MutableStateFlow(AppSettings(poolWalletAuto = false, walletAddress = manual))
        val wallet = MutableStateFlow(WalletRepository.Model())
        val writes = mutableListOf<String>()
        linker(settings, wallet, writes)

        wallet.value = model("4" + "A".repeat(94))
        advanceUntilIdle()
        assertEquals(emptyList<String>(), writes)
    }

    @Test
    fun switchingBackToAutoAdoptsTheWallet() = runTest {
        val settings = MutableStateFlow(AppSettings(poolWalletAuto = false, walletAddress = "8" + "B".repeat(94)))
        val wallet = MutableStateFlow(model("4" + "A".repeat(94)))
        val writes = mutableListOf<String>()
        linker(settings, wallet, writes)
        assertEquals(emptyList<String>(), writes)

        settings.value = settings.value.copy(poolWalletAuto = true)
        advanceUntilIdle()
        assertEquals(listOf("4" + "A".repeat(94)), writes)
    }

    @Test
    fun noWalletYetMeansNoWrite() = runTest {
        val settings = MutableStateFlow(AppSettings(poolWalletAuto = true, walletAddress = ""))
        val wallet = MutableStateFlow(WalletRepository.Model())
        val writes = mutableListOf<String>()
        linker(settings, wallet, writes)
        wallet.value = WalletRepository.Model(meta = WalletMeta(address = ""))
        advanceUntilIdle()
        assertEquals(emptyList<String>(), writes)
    }
}
