package com.corejbh.shadowcore.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.corejbh.shadowcore.model.NodeKind
import com.corejbh.shadowcore.model.NodePreset
import com.corejbh.shadowcore.model.RandomXMode
import com.corejbh.shadowcore.model.TransportKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.plus
import java.io.IOException

/**
 * Everything that is not a secret. The vault holds the pool password, both TLS
 * pin digests (node and pool) and the worker id; this file holds node/pool
 * endpoints, mining posture and the privacy switches, none of which enable a
 * connection on their own.
 *
 * A pin digest is never kept here: [pinEnabled] and [poolPinEnabled] are the
 * user's intent, and [poolPinHost] is the host a pool pin was captured for, so
 * the UI can say PIN SET · OTHER HOST instead of silently reusing it. The
 * digest itself is read from `VaultKey.NODE_TLS_PIN` / `VaultKey.POOL_TLS_PIN`.
 */
data class AppSettings(
    val nodePresetId: String = PRESET_MONEROWORLD,
    val nodeHost: String = "node.moneroworld.com",
    val nodePort: Int = 18089,
    val nodeTls: Boolean = true,
    val transport: TransportKind = TransportKind.DIRECT,
    val torHost: String = "127.0.0.1",
    val torPort: Int = 9050,
    val poolHost: String = "p2pool.io",
    val poolPort: Int = 3333,
    val poolTls: Boolean = false,
    val workerId: String = "shadowcore",
    val walletAddress: String = "",
    val threads: Int = com.corejbh.shadowcore.model.MinerConfig.defaultThreads(),
    val mode: RandomXMode = RandomXMode.LIGHT,
    val hugePages: Boolean = true,
    val dutyCycle: Double = 1.0,
    val stopBelow20: Boolean = true,
    val chargingOnly: Boolean = true,
    val priceEnabled: Boolean = true,
    val allowPublicFallback: Boolean = true,
    val allowInsecureStratum: Boolean = false,
    /** NODE tab: pin the node's certificate (digest in the vault). */
    val pinEnabled: Boolean = false,
    /** POOL card: pin the pool's certificate (digest in the vault). */
    val poolPinEnabled: Boolean = false,
    /** Host the pool pin was captured for; empty when none was ever stored. */
    val poolPinHost: String = "",
    val torCircuitHops: Int = 3,

    /**
     * Phase 2 links. [poolWalletAuto] makes the pool payout address follow the
     * wallet's primary address; a manual address turns it off. [walletNodeFollow]
     * makes the wallet sync through the NODE tab's daemon and Tor settings; an
     * override points it somewhere else without touching NODE.
     */
    val poolWalletAuto: Boolean = true,
    val walletNodeFollow: Boolean = true,
    val walletNodeHost: String = "",
    val walletNodePort: Int = 18089,
    val walletNodeTls: Boolean = true,
    val walletNodeTransport: TransportKind = TransportKind.DIRECT,

    /**
     * The NODE daemon's `--rpc-login` user name and whether the user vouches for
     * that node. The password is a secret and lives in the Keystore vault
     * (`VaultKey.NODE_RPC_PASSWORD`); the wallet's own node, when it overrides
     * the NODE tab, keeps its own pair
     * (`VaultKey.WALLET_NODE_RPC_PASSWORD`).
     *
     * Trust starts **false**: the default node is a public one, and a trusted
     * daemon gets the wallet's output lookups and its key-image state.
     */
    val nodeRpcUser: String = "",
    val nodeTrusted: Boolean = false,
    val walletNodeRpcUser: String = "",
    val walletNodeTrusted: Boolean = false,
) {
    /** stratum+tcp or stratum+ssl, exactly what nativeStart() receives. */
    val poolUrl: String
        get() = buildString {
            append(if (poolTls) "stratum+ssl://" else "stratum+tcp://")
            append(poolHost.trim())
            append(':')
            append(poolPort)
        }

    val nodePreset: NodePreset
        get() = NodePreset(
            id = nodePresetId,
            label = when (nodePresetId) {
                PRESET_MONEROWORLD -> "MoneroWorld"
                PRESET_LAN -> "LAN node"
                PRESET_ONION -> "Tor \u00B7 .onion"
                else -> "Custom RPC"
            },
            host = nodeHost,
            port = nodePort,
            kind = when (nodePresetId) {
                PRESET_LAN -> NodeKind.LAN
                PRESET_ONION -> NodeKind.ONION
                PRESET_MONEROWORLD -> NodeKind.MONEROWORLD
                else -> NodeKind.CUSTOM
            },
            tls = nodeTls,
        )

    companion object {
        const val PRESET_MONEROWORLD = "moneroworld"
        const val PRESET_LAN = "lan"
        const val PRESET_ONION = "onion"
        const val PRESET_CUSTOM = "custom"
    }
}

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "shadowcore_settings")

class SettingsRepository(context: Context, scope: CoroutineScope) {

    private val store = context.applicationContext.settingsDataStore

    val state: StateFlow<AppSettings> = store.data
        // A corrupt preferences file must not brick the app: the defaults are
        // safe (no wallet, no connection) and the next write repairs it.
        .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }
        .map { it.toSettings() }
        .stateIn(scope + Dispatchers.IO, SharingStarted.Eagerly, AppSettings())

    suspend fun update(transform: (MutablePreferences) -> Unit) {
        store.edit { transform(it) }
    }

    suspend fun setNode(preset: NodePreset) = update {
        it[Keys.PRESET_ID] = preset.id
        it[Keys.NODE_HOST] = preset.host
        it[Keys.NODE_PORT] = preset.port
        it[Keys.NODE_TLS] = preset.tls
    }

    suspend fun setNodeHost(host: String) = update {
        it[Keys.NODE_HOST] = host.trim()
        it[Keys.PRESET_ID] = AppSettings.PRESET_CUSTOM
    }

    suspend fun setNodePort(port: Int) = update {
        it[Keys.NODE_PORT] = port.coerceIn(1, 65535)
        it[Keys.PRESET_ID] = AppSettings.PRESET_CUSTOM
    }

    suspend fun setNodeTls(tls: Boolean) = update { it[Keys.NODE_TLS] = tls }

    suspend fun setTransport(transport: TransportKind) = update { it[Keys.TRANSPORT] = transport.name }

    suspend fun setTorProxy(host: String, port: Int) = update {
        it[Keys.TOR_HOST] = host.trim()
        it[Keys.TOR_PORT] = port.coerceIn(1, 65535)
    }

    suspend fun setPool(host: String, port: Int, tls: Boolean) = update {
        it[Keys.POOL_HOST] = host.trim()
        it[Keys.POOL_PORT] = port.coerceIn(1, 65535)
        it[Keys.POOL_TLS] = tls
    }

    suspend fun setWorkerId(id: String) = update { it[Keys.WORKER_ID] = id.trim() }

    /** A typed address is a manual choice: it stops following the wallet. */
    suspend fun setWalletAddress(address: String) = update {
        it[Keys.WALLET] = address.trim()
        it[Keys.WALLET_AUTO] = false
    }

    /** AUTO means "the wallet's primary address"; the linker writes the value. */
    suspend fun setPoolWalletAuto(auto: Boolean) = update { it[Keys.WALLET_AUTO] = auto }

    /** The linker's write: only lands while the address mode is AUTO. */
    suspend fun linkPoolWallet(address: String) {
        val clean = address.trim()
        if (clean.isEmpty()) return
        update { prefs ->
            if (prefs[Keys.WALLET_AUTO] ?: true) prefs[Keys.WALLET] = clean
        }
    }

    suspend fun setWalletNodeFollow(follow: Boolean) = update { it[Keys.WALLET_NODE_FOLLOW] = follow }

    suspend fun setWalletNode(host: String, port: Int, tls: Boolean, transport: TransportKind) = update {
        it[Keys.WALLET_NODE_HOST] = host.trim()
        it[Keys.WALLET_NODE_PORT] = port.coerceIn(1, 65535)
        it[Keys.WALLET_NODE_TLS] = tls
        it[Keys.WALLET_NODE_TRANSPORT] = transport.name
    }

    /** The daemon's `--rpc-login` user name; the password goes to the vault. */
    suspend fun setNodeRpcUser(user: String) = update { it[Keys.NODE_RPC_USER] = user.trim() }

    /** True only for a node the user runs: a public node must stay untrusted. */
    suspend fun setNodeTrusted(trusted: Boolean) = update { it[Keys.NODE_TRUSTED] = trusted }

    suspend fun setWalletNodeRpcUser(user: String) = update { it[Keys.WALLET_NODE_RPC_USER] = user.trim() }

    suspend fun setWalletNodeTrusted(trusted: Boolean) = update { it[Keys.WALLET_NODE_TRUSTED] = trusted }

    suspend fun setThreads(threads: Int) = update { it[Keys.THREADS] = threads.coerceIn(1, 32) }

    suspend fun setMode(mode: RandomXMode) = update { it[Keys.MODE] = mode.name }

    suspend fun setHugePages(enabled: Boolean) = update { it[Keys.HUGE_PAGES] = enabled }

    suspend fun setDuty(duty: Double) = update { it[Keys.DUTY] = duty.coerceIn(0.2, 1.0) }

    suspend fun setStopBelow20(enabled: Boolean) = update { it[Keys.STOP_BELOW_20] = enabled }

    suspend fun setChargingOnly(enabled: Boolean) = update { it[Keys.CHARGING_ONLY] = enabled }

    suspend fun setPriceEnabled(enabled: Boolean) = update { it[Keys.PRICE_ENABLED] = enabled }

    suspend fun setAllowPublicFallback(allowed: Boolean) = update { it[Keys.PUBLIC_FALLBACK] = allowed }

    suspend fun setAllowInsecureStratum(allowed: Boolean) = update { it[Keys.INSECURE_STRATUM] = allowed }

    /**
     * Only the intent: the digest is written to the vault by the caller. A pin
     * switch that turned on without a digest would claim a protection the client
     * cannot apply, so the UI reads the vault before it shows the badge.
     */
    suspend fun setNodePinEnabled(enabled: Boolean) = update { it[Keys.PIN_ENABLED] = enabled }

    /** Records the pool pin posture and the host the digest belongs to. */
    suspend fun setPoolPin(enabled: Boolean, host: String) = update {
        it[Keys.POOL_PIN_ENABLED] = enabled
        it[Keys.POOL_PIN_HOST] = host.trim()
    }

    suspend fun setPoolPinEnabled(enabled: Boolean) = update { it[Keys.POOL_PIN_ENABLED] = enabled }

    suspend fun setPoolPinHost(host: String) = update { it[Keys.POOL_PIN_HOST] = host.trim() }

    /**
     * The digest a pre-migration build left in this file (`node.pinSha256`). It
     * is read once, moved into the vault, and then deleted; see VaultMigration.
     */
    suspend fun legacyNodePin(): String =
        runCatching { store.data.first()[Keys.LEGACY_PIN_SHA256].orEmpty() }.getOrDefault("")

    suspend fun clearLegacyNodePin() = update { it.remove(Keys.LEGACY_PIN_SHA256) }

    private fun Preferences.toSettings(): AppSettings {
        val prefs = this
        fun bool(key: Preferences.Key<Boolean>, fallback: Boolean) = prefs[key] ?: fallback
        fun text(key: Preferences.Key<String>, fallback: String) =
            prefs[key]?.takeIf { it.isNotBlank() } ?: fallback
        fun number(key: Preferences.Key<Int>, fallback: Int) = prefs[key] ?: fallback
        return AppSettings(
            nodePresetId = text(Keys.PRESET_ID, AppSettings.PRESET_MONEROWORLD),
            nodeHost = text(Keys.NODE_HOST, "node.moneroworld.com"),
            nodePort = number(Keys.NODE_PORT, 18089),
            nodeTls = bool(Keys.NODE_TLS, true),
            transport = runCatching { TransportKind.valueOf(text(Keys.TRANSPORT, TransportKind.DIRECT.name)) }
                .getOrDefault(TransportKind.DIRECT),
            torHost = text(Keys.TOR_HOST, "127.0.0.1"),
            torPort = number(Keys.TOR_PORT, 9050),
            poolHost = text(Keys.POOL_HOST, "p2pool.io"),
            poolPort = number(Keys.POOL_PORT, 3333),
            poolTls = bool(Keys.POOL_TLS, false),
            workerId = text(Keys.WORKER_ID, "shadowcore"),
            walletAddress = prefs[Keys.WALLET].orEmpty(),
            threads = number(Keys.THREADS, com.corejbh.shadowcore.model.MinerConfig.defaultThreads()),
            mode = runCatching { RandomXMode.valueOf(text(Keys.MODE, RandomXMode.LIGHT.name)) }
                .getOrDefault(RandomXMode.LIGHT),
            hugePages = bool(Keys.HUGE_PAGES, true),
            dutyCycle = prefs[Keys.DUTY] ?: 1.0,
            stopBelow20 = bool(Keys.STOP_BELOW_20, true),
            chargingOnly = bool(Keys.CHARGING_ONLY, true),
            priceEnabled = bool(Keys.PRICE_ENABLED, true),
            allowPublicFallback = bool(Keys.PUBLIC_FALLBACK, true),
            allowInsecureStratum = bool(Keys.INSECURE_STRATUM, false),
            pinEnabled = bool(Keys.PIN_ENABLED, false),
            poolPinEnabled = bool(Keys.POOL_PIN_ENABLED, false),
            poolPinHost = prefs[Keys.POOL_PIN_HOST].orEmpty().trim(),
            // An existing non-empty address that predates the link key was a
            // manual choice, so it stays manual after the upgrade.
            poolWalletAuto = prefs[Keys.WALLET_AUTO]
                ?: prefs[Keys.WALLET].isNullOrBlank(),
            walletNodeFollow = bool(Keys.WALLET_NODE_FOLLOW, true),
            walletNodeHost = prefs[Keys.WALLET_NODE_HOST].orEmpty(),
            walletNodePort = number(Keys.WALLET_NODE_PORT, 18089),
            walletNodeTls = bool(Keys.WALLET_NODE_TLS, true),
            walletNodeTransport = runCatching {
                TransportKind.valueOf(text(Keys.WALLET_NODE_TRANSPORT, TransportKind.DIRECT.name))
            }.getOrDefault(TransportKind.DIRECT),
            nodeRpcUser = prefs[Keys.NODE_RPC_USER].orEmpty().trim(),
            nodeTrusted = bool(Keys.NODE_TRUSTED, false),
            walletNodeRpcUser = prefs[Keys.WALLET_NODE_RPC_USER].orEmpty().trim(),
            walletNodeTrusted = bool(Keys.WALLET_NODE_TRUSTED, false),
        )
    }

    private object Keys {
        val PRESET_ID = stringPreferencesKey("node.preset")
        val NODE_HOST = stringPreferencesKey("node.host")
        val NODE_PORT = intPreferencesKey("node.port")
        val NODE_TLS = booleanPreferencesKey("node.tls")
        val TRANSPORT = stringPreferencesKey("node.transport")
        val TOR_HOST = stringPreferencesKey("tor.host")
        val TOR_PORT = intPreferencesKey("tor.port")
        val POOL_HOST = stringPreferencesKey("pool.host")
        val POOL_PORT = intPreferencesKey("pool.port")
        val POOL_TLS = booleanPreferencesKey("pool.tls")
        val WORKER_ID = stringPreferencesKey("pool.worker")
        val WALLET = stringPreferencesKey("pool.wallet")
        val THREADS = intPreferencesKey("mining.threads")
        val MODE = stringPreferencesKey("mining.mode")
        val HUGE_PAGES = booleanPreferencesKey("mining.hugePages")
        val DUTY = doublePreferencesKey("mining.duty")
        val STOP_BELOW_20 = booleanPreferencesKey("power.stopBelow20")
        val CHARGING_ONLY = booleanPreferencesKey("power.chargingOnly")
        val PRICE_ENABLED = booleanPreferencesKey("privacy.price")
        val PUBLIC_FALLBACK = booleanPreferencesKey("privacy.publicFallback")
        val INSECURE_STRATUM = booleanPreferencesKey("privacy.insecureStratum")
        val PIN_ENABLED = booleanPreferencesKey("node.pinEnabled")
        val POOL_PIN_ENABLED = booleanPreferencesKey("pool.pinEnabled")
        val POOL_PIN_HOST = stringPreferencesKey("pool.pinHost")

        /** Pre-1.0.2 copy of the node pin digest; emptied by VaultMigration. */
        val LEGACY_PIN_SHA256 = stringPreferencesKey("node.pinSha256")
        val WALLET_AUTO = booleanPreferencesKey("pool.walletAuto")
        val WALLET_NODE_FOLLOW = booleanPreferencesKey("wallet.nodeFollow")
        val WALLET_NODE_HOST = stringPreferencesKey("wallet.nodeHost")
        val WALLET_NODE_PORT = intPreferencesKey("wallet.nodePort")
        val WALLET_NODE_TLS = booleanPreferencesKey("wallet.nodeTls")
        val WALLET_NODE_TRANSPORT = stringPreferencesKey("wallet.nodeTransport")
        val NODE_RPC_USER = stringPreferencesKey("node.rpcUser")
        val NODE_TRUSTED = booleanPreferencesKey("node.trusted")
        val WALLET_NODE_RPC_USER = stringPreferencesKey("wallet.nodeRpcUser")
        val WALLET_NODE_TRUSTED = booleanPreferencesKey("wallet.nodeTrusted")
    }
}
