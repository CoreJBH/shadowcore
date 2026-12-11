package com.corejbh.shadowcore.ui.node

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.corejbh.shadowcore.core.AppGraph
import com.corejbh.shadowcore.data.rpc.MoneroDaemon
import com.corejbh.shadowcore.model.RpcRoute
import com.corejbh.shadowcore.data.settings.AppSettings
import com.corejbh.shadowcore.model.ChainSnapshot
import com.corejbh.shadowcore.model.LookupKind
import com.corejbh.shadowcore.model.NodeKind
import com.corejbh.shadowcore.model.NodePreset
import com.corejbh.shadowcore.model.RpcLookupResult
import com.corejbh.shadowcore.model.TransportKind
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class NodeUiState(
    val settings: AppSettings = AppSettings(),
    val chain: ChainSnapshot = ChainSnapshot(),
    val connected: Boolean = false,
    val version: String = "",
    val rttMs: Long? = null,
    val rttHistory: List<Double> = emptyList(),
    val requests: Long = 0,
    val sessionStart: Long = 0,
    val error: String? = null,
    val route: RpcRoute = RpcRoute.NODE,
    val torAvailable: Boolean? = null,
    val lookupQuery: String = "",
    val lookupKind: LookupKind = LookupKind.BLOCK,
    val lookupBusy: Boolean = false,
    val lookupResult: RpcLookupResult? = null,
    /** True when an RPC password for this daemon is in the vault (never the value). */
    val rpcPasswordSet: Boolean = false,
    /** True when a node TLS pin digest is in the vault. */
    val nodePinStored: Boolean = false,
) {
    val presets: List<NodePreset>
        get() = listOf(
            NodePreset(
                id = AppSettings.PRESET_MONEROWORLD,
                label = "MoneroWorld",
                host = "node.moneroworld.com",
                port = 18089,
                kind = NodeKind.MONEROWORLD,
                tls = true,
                note = "community",
            ),
            NodePreset(
                id = AppSettings.PRESET_LAN,
                label = "LAN node",
                host = settings.nodeHost.takeIf { settings.nodePresetId == AppSettings.PRESET_LAN }
                    ?: "192.168.0.24",
                port = 18089,
                kind = NodeKind.LAN,
                tls = true,
                note = "TLS",
            ),
            NodePreset(
                id = AppSettings.PRESET_ONION,
                label = "Tor \u00B7 .onion",
                host = settings.nodeHost.takeIf { settings.nodeHost.endsWith(".onion") }
                    ?: "your .onion node",
                port = 18089,
                kind = NodeKind.ONION,
                tls = false,
                note = "Orbot :9050",
            ),
        )

    val selectedId: String get() = settings.nodePresetId

    val hostLabel: String get() = "${settings.nodeHost}:${settings.nodePort}"

    val sessionLabel: String
        get() = if (sessionStart <= 0) "\u2014" else com.corejbh.shadowcore.model.DurationText.compact(
            (System.currentTimeMillis() - sessionStart) / 1000,
        )
}

class NodeViewModel(private val graph: AppGraph) : ViewModel() {

    private val _state = MutableStateFlow(NodeUiState())
    val state: StateFlow<NodeUiState> = _state.asStateFlow()

    private var pollJob: Job? = null

    init {
        viewModelScope.launch {
            graph.settings.collect { settings ->
                _state.update { it.copy(settings = settings) }
                // The NODE tab's login is always the NODE daemon's own entry,
                // even while the wallet points somewhere else.
                val stored = com.corejbh.shadowcore.wallet.WalletDaemon.hasRpcPassword(
                    graph.vault,
                    com.corejbh.shadowcore.model.VaultKey.NODE_RPC_PASSWORD,
                )
                _state.update { it.copy(rpcPasswordSet = stored) }
                // The digest is in the vault, not in the settings flow, so the
                // chip follows the vault rather than pinEnabled alone.
                val pin = runCatching {
                    graph.vault.getText(com.corejbh.shadowcore.model.VaultKey.NODE_TLS_PIN)
                }.getOrNull()
                _state.update { it.copy(nodePinStored = !pin.isNullOrBlank()) }
            }
        }
        viewModelScope.launch {
            graph.chain.route.collect { route -> _state.update { it.copy(route = route) } }
        }
        viewModelScope.launch {
            graph.chain.chain.collect { chain -> _state.update { it.copy(chain = chain) } }
        }
    }

    fun setActive(active: Boolean) {
        if (active) {
            pollJob?.cancel()
            pollJob = viewModelScope.launch {
                while (isActive) {
                    test()
                    delay(10_000)
                }
            }
        } else {
            pollJob?.cancel()
        }
    }

    fun selectPreset(preset: NodePreset) {
        viewModelScope.launch {
            graph.settingsRepository.setNode(preset)
            if (preset.kind == NodeKind.ONION) {
                graph.settingsRepository.setTransport(TransportKind.TOR)
            }
            test()
        }
    }

    fun setCustom(host: String, port: Int, tls: Boolean) {
        viewModelScope.launch {
            graph.settingsRepository.setNodeHost(host)
            graph.settingsRepository.setNodePort(port)
            graph.settingsRepository.setNodeTls(tls)
            test()
        }
    }

    fun setTransport(transport: TransportKind) {
        viewModelScope.launch {
            graph.settingsRepository.setTransport(transport)
            test()
        }
    }

    /**
     * The daemon's `--rpc-login`. An empty password clears the stored one; a
     * blank user with a password set is fine (the login is the pair, and some
     * nodes ask for a user name of "" with a password).
     */
    fun setRpcLogin(user: String, password: String) {
        viewModelScope.launch {
            graph.settingsRepository.setNodeRpcUser(user)
            com.corejbh.shadowcore.wallet.WalletDaemon.setRpcPassword(
                graph.vault,
                com.corejbh.shadowcore.model.VaultKey.NODE_RPC_PASSWORD,
                password,
            )
            _state.update { it.copy(rpcPasswordSet = password.isNotBlank()) }
            // A vault write is invisible to the settings flow, so the open
            // session is re-pointed here.
            graph.wallet.relink()
            test()
        }
    }

    fun clearRpcPassword() {
        viewModelScope.launch {
            com.corejbh.shadowcore.wallet.WalletDaemon.setRpcPassword(
                graph.vault,
                com.corejbh.shadowcore.model.VaultKey.NODE_RPC_PASSWORD,
                "",
            )
            _state.update { it.copy(rpcPasswordSet = false) }
            graph.wallet.relink()
            test()
        }
    }

    /** Trusted means "a node I run": only then is the daemon told it is trusted. */
    fun setTrusted(trusted: Boolean) {
        viewModelScope.launch { graph.settingsRepository.setNodeTrusted(trusted) }
    }

    fun checkTor() {
        viewModelScope.launch {
            _state.update { it.copy(torAvailable = graph.nodeReachable()) }
        }
    }

    /** Pings the configured node itself; the fallback route is a PULSE concern. */
    fun test() {
        viewModelScope.launch {
            val settings = graph.settings.value
            val info = daemonInstance.getInfo(settings)
            val value = info.value
            _state.update { current ->
                current.copy(
                    connected = info.ok,
                    version = value?.version?.ifBlank { "\u2014" } ?: "\u2014",
                    rttMs = info.rttMs.takeIf { it > 0 && info.ok },
                    rttHistory = if (info.ok && info.rttMs > 0) {
                        (current.rttHistory + info.rttMs.toDouble()).takeLast(60)
                    } else {
                        current.rttHistory
                    },
                    requests = current.requests + 1,
                    sessionStart = current.sessionStart.takeIf { it > 0 } ?: System.currentTimeMillis(),
                    error = if (info.ok) null else (info.error?.message ?: "Node did not answer"),
                )
            }
            val now = System.currentTimeMillis()
            if (now - lastChainRefresh > 30_000L) {
                lastChainRefresh = now
                graph.chain.refresh(forceBlock = false)
            }
        }
    }

    fun setLookupQuery(query: String) = _state.update { it.copy(lookupQuery = query) }

    fun setLookupKind(kind: LookupKind) = _state.update { it.copy(lookupKind = kind) }

    fun lookup() {
        val query = _state.value.lookupQuery.trim()
        if (query.isBlank()) return
        val kind = _state.value.lookupKind
        viewModelScope.launch {
            _state.update { it.copy(lookupBusy = true) }
            val daemon = daemon()
            val settings = graph.settings.value
            val result = daemon.lookup(settings, query, kind == LookupKind.TX)
            val block = result.value
            _state.update {
                it.copy(
                    lookupBusy = false,
                    lookupResult = if (block != null) {
                        RpcLookupResult(
                            query = query,
                            kind = kind,
                            height = block.height,
                            hash = block.hash,
                            weightBytes = block.weightBytes,
                            txCount = block.txCount,
                            feeAtomic = block.rewardAtomic,
                            verified = true,
                        )
                    } else {
                        RpcLookupResult(
                            query = query,
                            kind = kind,
                            error = result.error?.message ?: "not found",
                        )
                    },
                )
            }
        }
    }

    private fun daemon(): MoneroDaemon {
        // The graph owns one daemon; a second instance is cheap and keeps the
        // graph's construction order explicit. Both share the transport.
        return daemonInstance
    }

    private val daemonInstance: MoneroDaemon by lazy { graph.daemonForUi() }

    private var lastChainRefresh = 0L
}
