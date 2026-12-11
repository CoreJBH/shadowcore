package com.corejbh.shadowcore.data.rpc

import com.corejbh.shadowcore.data.settings.AppSettings
import com.corejbh.shadowcore.model.ChainSnapshot
import com.corejbh.shadowcore.security.NetworkTransport
import com.corejbh.shadowcore.telemetry.LocalLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.CertificatePinner
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException

/**
 * A monerod JSON-RPC client. Restricted nodes are enough for every call here:
 * get_info, headers, blocks, transactions, fee estimate and txpool backlog are
 * all in the restricted set.
 *
 * Numbers that can exceed a Double (`difficulty`, `wide_difficulty`) are carried
 * as strings; money is carried as atomic units in Long, never as a Double.
 */
class MoneroDaemon(
    private val transport: NetworkTransport,
    private val log: LocalLog,
    /**
     * The daemon's `--rpc-login` pair for this endpoint, read per call: the
     * password lives in the Keystore vault, never in the settings. Returns
     * empty strings when the node needs no login (the default, and what the
     * tests use).
     */
    private val credentials: suspend (AppSettings) -> Pair<String, String> = { "" to "" },
    /**
     * The node's pinned certificate digest, read from the vault per call. The
     * settings only say whether pinning is on; the digest itself is a secret
     * and left the settings file in 1.0.2.
     */
    private val nodePinSha256: suspend (AppSettings) -> String = { "" },
) {
    suspend fun getInfo(settings: AppSettings): RpcResult<ChainSnapshot> {
        val result = call(settings, "get_info")
        val body = result.value ?: return RpcResult.failure(result.error?.code ?: -1, result.error?.message ?: "no reply", result.rttMs)
        val snapshot = runCatching {
            ChainSnapshot(
                height = body.optLong("height", 0),
                targetHeight = body.optLong("target_height", body.optLong("height", 0)),
                difficulty = body.optString("difficulty", "0"),
                txCount = body.optLong("tx_count", 0),
                txPoolSizeBytes = body.optLong("tx_pool_size", 0),
                outgoingConnections = body.optIntOrNull("outgoing_connections_count"),
                incomingConnections = body.optIntOrNull("incoming_connections_count"),
                status = body.optString("status", if (body.optBoolean("synchronized", false)) "OK" else "SYNCING"),
                version = body.optString("version", ""),
                nettype = body.optString("nettype", "mainnet"),
                rttMs = result.rttMs,
            )
        }.getOrElse { error ->
            return RpcResult.failure(ERROR_PARSE, error.message ?: "unreadable get_info", result.rttMs)
        }
        return RpcResult(snapshot, rttMs = result.rttMs)
    }

    suspend fun getLastBlock(settings: AppSettings): RpcResult<BlockInfo> {
        val result = call(settings, "get_last_block_header")
        val header = result.value?.optJSONObject("block_header")
            ?: return RpcResult.failure(result.error?.code ?: ERROR_PARSE, "no block_header", result.rttMs)
        return RpcResult(parseHeader(header), rttMs = result.rttMs)
    }

    suspend fun getBlock(settings: AppSettings, height: Long, withTransactions: Boolean = false): RpcResult<BlockInfo> {
        val params = JSONObject().put("height", height).put("decode_as_json", withTransactions)
        val result = call(settings, "get_block", params)
        val body = result.value ?: return RpcResult.failure(result.error?.code ?: -1, result.error?.message ?: "no reply", result.rttMs)
        val header = body.optJSONObject("block_header")
            ?: return RpcResult.failure(ERROR_PARSE, "no block_header", result.rttMs)
        val hashes = if (withTransactions) {
            runCatching {
                val decoded = JSONObject(body.optString("json", "{}"))
                val array = decoded.optJSONArray("tx_hashes") ?: return@runCatching emptyList()
                (0 until array.length()).map { array.getString(it) }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        return RpcResult(parseHeader(header).copy(txHashes = hashes), rttMs = result.rttMs)
    }

    suspend fun getTransaction(settings: AppSettings, txid: String): RpcResult<TxInfo> {
        val params = JSONObject().put("txs_hashes", listOf(txid)).put("decode_as_json", false)
        val result = call(settings, "get_transactions", params)
        val body = result.value ?: return RpcResult.failure(result.error?.code ?: -1, result.error?.message ?: "no reply", result.rttMs)
        val tx = body.optJSONArray("txs")?.optJSONObject(0)
            ?: return RpcResult.failure(ERROR_PARSE, "transaction not found", result.rttMs)
        return RpcResult(
            TxInfo(
                txid = tx.optString("tx_hash", txid),
                blockHeight = tx.optLong("block_height", 0),
                feeAtomic = tx.optLong("fee", 0),
                sizeBytes = tx.optLong("size", tx.optLong("tx_size", 0)),
                inPool = tx.optBoolean("in_pool", false),
                doubleSpend = tx.optBoolean("double_spend_seen", false),
            ),
            rttMs = result.rttMs,
        )
    }

    suspend fun getFeeAndBacklog(settings: AppSettings): RpcResult<FeeEstimate> {
        val feeResult = call(settings, "get_fee_estimate")
        val feeBody = feeResult.value
            ?: return RpcResult.failure(feeResult.error?.code ?: -1, feeResult.error?.message ?: "no reply", feeResult.rttMs)
        val fee = feeBody.optLong("fee_per_kb", feeBody.optLong("estimated_fee_per_kb", 0))
        val backlog = runCatching {
            val backlogResult = call(settings, "get_txpool_backlog")
            val array = backlogResult.value?.optJSONArray("backlog") ?: return@runCatching 0L to 0
            var total = 0L
            for (index in 0 until array.length()) {
                total += array.optJSONObject(index)?.optLong("weight", 0) ?: 0
            }
            total to array.length()
        }.getOrDefault(0L to 0)
        return RpcResult(
            FeeEstimate(feePerKbAtomic = fee, backlogBytes = backlog.first, pendingTxs = backlog.second),
            rttMs = feeResult.rttMs,
        )
    }

    /** Runs a block or transaction lookup for the NODE screen. */
    suspend fun lookup(settings: AppSettings, query: String, isTx: Boolean): RpcResult<BlockInfo> {
        if (isTx) {
            val tx = getTransaction(settings, query)
            val info = tx.value
            return if (info == null) {
                RpcResult.failure(tx.error?.code ?: -1, tx.error?.message ?: "lookup failed", tx.rttMs)
            } else {
                RpcResult(
                    BlockInfo(
                        height = info.blockHeight,
                        hash = info.txid,
                        timestamp = 0,
                        difficulty = "0",
                        rewardAtomic = info.feeAtomic,
                        weightBytes = info.sizeBytes,
                        txCount = 1,
                    ),
                    rttMs = tx.rttMs,
                )
            }
        }
        val height = query.toLongOrNull()
        return if (height != null) getBlock(settings, height) else {
            // A 64-hex string without "tx" selected is most likely a block hash;
            // restricted monerod has no by-hash lookup, so say so.
            RpcResult.failure(ERROR_PARSE, "Enter a block height or choose TX.")
        }
    }

    fun endpoint(settings: AppSettings): String {
        val host = settings.nodeHost.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore('/')
        return "$host:${settings.nodePort}"
    }

    fun baseUrl(settings: AppSettings, overrideHost: String? = null): String {
        val host = (overrideHost ?: settings.nodeHost).trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore('/')
        val scheme = if (settings.nodeTls) "https" else "http"
        return "$scheme://$host:${settings.nodePort}/json_rpc"
    }

    private suspend fun call(
        settings: AppSettings,
        method: String,
        params: JSONObject? = null,
        overrideHost: String? = null,
    ): RpcResult<JSONObject> = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", "0")
            .put("method", method)
            .apply { if (params != null) put("params", params) }

        val request = Request.Builder()
            .url(baseUrl(settings, overrideHost))
            .post(payload.toString().toRequestBody(JSON))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .apply {
                // A monerod started with --rpc-login answers 401 to everything,
                // including get_info, until the pair is presented.
                val (user, password) = credentials(settings)
                if (user.isNotEmpty() || password.isNotEmpty()) {
                    header("Authorization", Credentials.basic(user, password))
                }
            }
            .build()

        val started = System.nanoTime()
        try {
            clientFor(settings).newCall(request).execute().use { response ->
                val rtt = (System.nanoTime() - started) / 1_000_000
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    log.warn("rpc", "$method ${response.code} from ${endpoint(settings)}")
                    return@withContext RpcResult.failure(response.code, "HTTP ${response.code}", rtt)
                }
                val root = runCatching { JSONObject(text) }.getOrElse {
                    return@withContext RpcResult.failure(ERROR_PARSE, "not JSON", rtt)
                }
                val error = root.optJSONObject("error")
                if (error != null) {
                    val code = error.optInt("code", -1)
                    val message = error.optString("message", "RPC error")
                    log.warn("rpc", "$method error $code: $message")
                    return@withContext RpcResult.failure(code, message, rtt)
                }
                val result = root.optJSONObject("result")
                if (result == null) {
                    return@withContext RpcResult.failure(ERROR_PARSE, "empty result", rtt)
                }
                RpcResult(result, rttMs = rtt)
            }
        } catch (error: IOException) {
            val rtt = (System.nanoTime() - started) / 1_000_000
            log.warn("rpc", "$method failed: ${error.message ?: error.javaClass.simpleName}")
            RpcResult.failure(ERROR_IO, error.message ?: "network error", rtt)
        } catch (error: RuntimeException) {
            val rtt = (System.nanoTime() - started) / 1_000_000
            RpcResult.failure(ERROR_PARSE, error.message ?: "request failed", rtt)
        }
    }

    private suspend fun clientFor(settings: AppSettings): OkHttpClient {
        val base = transport.client(settings.transport)
        if (!settings.pinEnabled) return base
        val pin = nodePinSha256(settings).trim()
        if (pin.isBlank()) return base
        val host = settings.nodeHost.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore('/')
            .substringBefore(':')
        return runCatching {
            base.newBuilder()
                .certificatePinner(CertificatePinner.Builder().add(host, "sha256/$pin").build())
                .build()
        }.getOrDefault(base)
    }

    private fun JSONObject.optIntOrNull(key: String): Int? =
        if (has(key) && !isNull(key)) optInt(key, -1).takeIf { it >= 0 } else null
    private fun parseHeader(header: JSONObject): BlockInfo = BlockInfo(
        height = header.optLong("height", 0),
        hash = header.optString("hash", ""),
        timestamp = header.optLong("timestamp", 0),
        difficulty = header.optString("difficulty", "0"),
        rewardAtomic = header.optLong("reward", 0),
        weightBytes = header.optLong("block_weight", header.optLong("block_size", 0)),
        txCount = header.optInt("num_tx_hashes", header.optJSONArray("tx_hashes")?.length() ?: 0) + 1,
        topHash = "",
    )

    companion object {
        private val JSON = "application/json".toMediaType()
        const val ERROR_IO = -2
        const val ERROR_PARSE = -3
    }
}
