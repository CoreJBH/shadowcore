package com.corejbh.shadowcore.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.corejbh.shadowcore.BuildConfig
import com.corejbh.shadowcore.core.AppGraph
import com.corejbh.shadowcore.data.settings.AppSettings
import com.corejbh.shadowcore.model.RandomXMode
import com.corejbh.shadowcore.model.PoolHost
import com.corejbh.shadowcore.model.TransportKind
import com.corejbh.shadowcore.model.VaultKey
import com.corejbh.shadowcore.security.PoolCertificate
import com.corejbh.shadowcore.security.PoolCertificateProbe
import com.corejbh.shadowcore.ui.mine.PoolPinState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val engineAvailable: Boolean = false,
    val poolPasswordSet: Boolean = false,
    val workerIdSet: Boolean = false,
    val pinStored: Boolean = false,
    /** A pool pin digest is in the vault (never the value). */
    val poolPinStored: Boolean = false,
    /** The pool certificate fetch dialog and its one-shot result. */
    val certFetch: CertFetchState = CertFetchState(),
    val logs: List<String> = emptyList(),
    val notice: String? = null,
    val cores: Int = 8,
    val versionName: String = BuildConfig.VERSION_NAME,
    val commit: String = "dev",
    val abi: Int = 1,
    /** The open wallet's primary address, for the AUTO payout row. */
    val walletPrimary: String = "",
) {
    val payoutWallet: String get() = com.corejbh.shadowcore.wallet.WalletLinks.poolWallet(settings, walletPrimary)

    val payoutMode: String get() = com.corejbh.shadowcore.wallet.WalletLinks.poolWalletMode(settings, walletPrimary)

    val poolPinState: PoolPinState
        get() = PoolPinState.of(
            poolTls = settings.poolTls,
            pinEnabled = settings.poolPinEnabled,
            pinStored = poolPinStored,
            pinHost = settings.poolPinHost,
            poolHost = settings.poolHost,
            engineTls = null,
        )
}

/** The certificate fetch dialog's state: it shows, never silently saves. */
data class CertFetchState(
    val open: Boolean = false,
    val loading: Boolean = false,
    val certificate: PoolCertificate? = null,
    val error: String? = null,
)

class SettingsViewModel(private val graph: AppGraph) : ViewModel() {

    private val _state = MutableStateFlow(SettingsUiState(cores = graph.cores()))
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        _state.update {
            it.copy(
                engineAvailable = graph.miner.isEngineAvailable(),
                versionName = BuildConfig.VERSION_NAME,
                commit = BuildConfig.GIT_COMMIT,
                abi = BuildConfig.MINER_ABI_VERSION,
            )
        }
        viewModelScope.launch { graph.settings.collect { settings -> _state.update { it.copy(settings = settings) } } }
        viewModelScope.launch { graph.log.lines.collect { lines -> _state.update { it.copy(logs = lines) } } }
        viewModelScope.launch {
            graph.wallet.state.collect { model ->
                _state.update { it.copy(walletPrimary = model.addresses[0] ?: model.meta?.address.orEmpty()) }
            }
        }
        refreshVault()
    }

    fun refreshVault() {
        viewModelScope.launch(Dispatchers.IO) {
            val password = graph.vault.getText(VaultKey.POOL_PASSWORD)
            val worker = graph.vault.getText(VaultKey.WORKER_ID)
            val pin = graph.vault.getText(VaultKey.NODE_TLS_PIN)
            val poolPin = graph.vault.getText(VaultKey.POOL_TLS_PIN)
            _state.update {
                it.copy(
                    poolPasswordSet = password != null,
                    workerIdSet = worker != null,
                    pinStored = pin != null,
                    poolPinStored = poolPin != null,
                )
            }
        }
    }

    fun setNode(host: String, port: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            graph.settingsRepository.setNodeHost(host)
            graph.settingsRepository.setNodePort(port)
        }
    }

    fun setNodeTls(tls: Boolean) {
        viewModelScope.launch(Dispatchers.IO) { graph.settingsRepository.setNodeTls(tls) }
    }

    fun setPool(host: String, port: Int, tls: Boolean) {
        viewModelScope.launch(Dispatchers.IO) { graph.settingsRepository.setPool(host, port, tls) }
    }

    fun savePoolPassword(password: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (password.isBlank()) graph.vault.remove(VaultKey.POOL_PASSWORD)
                else graph.vault.putText(VaultKey.POOL_PASSWORD, password)
                refreshVault()
            } catch (error: IllegalStateException) {
                _state.update { it.copy(notice = error.message ?: "The vault is unavailable.") }
            }
        }
    }

    fun saveWorkerId(worker: String) {
        viewModelScope.launch(Dispatchers.IO) {
            graph.settingsRepository.setWorkerId(worker)
            try {
                if (worker.isBlank()) graph.vault.remove(VaultKey.WORKER_ID)
                else graph.vault.putText(VaultKey.WORKER_ID, worker)
            } catch (error: IllegalStateException) {
                _state.update { it.copy(notice = error.message ?: "The vault is unavailable.") }
            }
            refreshVault()
        }
    }

    fun setWalletAddress(address: String) {
        viewModelScope.launch(Dispatchers.IO) { graph.settingsRepository.setWalletAddress(address) }
    }

    /** Back to AUTO: the payout address follows the wallet's primary address. */
    fun useWalletAddress() {
        viewModelScope.launch(Dispatchers.IO) {
            graph.settingsRepository.setPoolWalletAuto(true)
            val primary = _state.value.walletPrimary
            if (primary.isNotBlank()) graph.settingsRepository.linkPoolWallet(primary)
        }
    }

    fun setPoolWalletAuto(auto: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            graph.settingsRepository.setPoolWalletAuto(auto)
            if (auto) {
                val primary = _state.value.walletPrimary
                if (primary.isNotBlank()) graph.settingsRepository.linkPoolWallet(primary)
            }
        }
    }

    fun setThreads(threads: Int) {
        val clamped = threads.coerceIn(1, graph.cores())
        viewModelScope.launch(Dispatchers.IO) {
            graph.settingsRepository.setThreads(clamped)
            graph.miner.setThreads(clamped)
        }
    }

    fun setMode(mode: RandomXMode) {
        viewModelScope.launch(Dispatchers.IO) { graph.settingsRepository.setMode(mode) }
        if (mode == RandomXMode.FAST) {
            _state.update {
                it.copy(notice = "Fast mode allocates a 2 GB dataset. Light is the safe default on a phone.")
            }
        }
    }

    fun setHugePages(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) { graph.settingsRepository.setHugePages(enabled) }
    }


    fun setStopBelow20(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            graph.settingsRepository.setStopBelow20(enabled)
            graph.miner.updateGates(enabled, _state.value.settings.chargingOnly)
        }
    }

    fun setChargingOnly(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            graph.settingsRepository.setChargingOnly(enabled)
            graph.miner.updateGates(_state.value.settings.stopBelow20, enabled)
        }
    }

    fun setPriceEnabled(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) { graph.settingsRepository.setPriceEnabled(enabled) }
    }

    fun setAllowPublicFallback(allowed: Boolean) {
        viewModelScope.launch(Dispatchers.IO) { graph.settingsRepository.setAllowPublicFallback(allowed) }
    }

    fun setAllowInsecureStratum(allowed: Boolean) {
        viewModelScope.launch(Dispatchers.IO) { graph.settingsRepository.setAllowInsecureStratum(allowed) }
    }

    fun setNodePinEnabled(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) { graph.settingsRepository.setNodePinEnabled(enabled) }
    }

    /**
     * The NODE tab pin is an SPKI base64 pin (OkHttp). It is stored in the vault
     * only; a blank value clears both the digest and the switch.
     */
    fun saveNodePin(pin: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val clean = pin.trim()
            try {
                if (clean.isEmpty()) {
                    graph.vault.remove(VaultKey.NODE_TLS_PIN)
                    graph.settingsRepository.setNodePinEnabled(false)
                } else {
                    graph.vault.putText(VaultKey.NODE_TLS_PIN, clean)
                    graph.settingsRepository.setNodePinEnabled(true)
                }
            } catch (error: IllegalStateException) {
                _state.update { it.copy(notice = error.message ?: "The vault is unavailable.") }
            }
            refreshVault()
        }
    }

    // ---- pool certificate pin ------------------------------------------------

    fun openPoolCertificateFetch() = _state.update {
        it.copy(certFetch = CertFetchState(open = true))
    }

    fun closePoolCertificateFetch() = _state.update { it.copy(certFetch = CertFetchState()) }

    fun fetchPoolCertificate() {
        val settings = _state.value.settings
        _state.update { it.copy(certFetch = it.certFetch.copy(loading = true, error = null, certificate = null)) }
        viewModelScope.launch(Dispatchers.IO) {
            val result = PoolCertificateProbe.fetch(settings.poolHost, settings.poolPort)
            _state.update { current ->
                current.copy(
                    certFetch = result.fold(
                        onSuccess = { cert -> current.certFetch.copy(loading = false, certificate = cert, error = null) },
                        onFailure = { error ->
                            current.certFetch.copy(
                                loading = false,
                                certificate = null,
                                error = error.message ?: "the fetch failed",
                            )
                        },
                    ),
                )
            }
        }
    }

    /**
     * Saves the digest the dialog showed, and remembers which host it belongs to.
     * A typed base64 SPKI pin is refused with the reason instead of being
     * converted: the engine compares the certificate's own SHA-256.
     */
    fun savePoolPin(pin: String, host: String) {
        val target = host.trim()
        val hex = PoolCertificateProbe.normalizePinHex(pin)
        if (hex == null) {
            _state.update {
                it.copy(
                    notice = if (PoolCertificateProbe.isSpkiPin(pin)) {
                        PoolCertificateProbe.SPKI_REJECTION
                    } else {
                        "A pool pin must be the certificate's SHA-256: 64 hex characters."
                    },
                )
            }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val written = runCatching { graph.vault.putText(VaultKey.POOL_TLS_PIN, hex) }.isSuccess
            if (!written) {
                _state.update { it.copy(notice = "The vault is unavailable, so the pin was not saved.") }
                return@launch
            }
            graph.settingsRepository.setPoolPin(true, target)
            _state.update {
                it.copy(
                    certFetch = CertFetchState(),
                    notice = "Pool pin saved for ${PoolHost.normalize(target)}.",
                )
            }
            refreshVault()
        }
    }

    fun clearPoolPin() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { graph.vault.remove(VaultKey.POOL_TLS_PIN) }
            graph.settingsRepository.setPoolPin(false, "")
            refreshVault()
        }
    }

    fun setTransport(transport: TransportKind) {
        viewModelScope.launch(Dispatchers.IO) { graph.settingsRepository.setTransport(transport) }
    }

    fun setTorProxy(host: String, port: Int) {
        viewModelScope.launch(Dispatchers.IO) { graph.settingsRepository.setTorProxy(host, port) }
    }

    fun exportLog(): String = graph.log.export()

    fun clearNotice() = _state.update { it.copy(notice = null) }
}
