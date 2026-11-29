package com.corejbh.shadowcore.data.rpc

import com.corejbh.shadowcore.data.settings.AppSettings
import com.corejbh.shadowcore.model.ChainSnapshot
import com.corejbh.shadowcore.security.NetworkTransport
import com.corejbh.shadowcore.telemetry.LocalLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * The public-API fallback, used only when the configured node has failed
 * repeatedly and the user allows it. It reads xmrchain.net's public endpoints:
 * networkinfo for chain/network numbers and block/<height> for a block.
 *
 * This source is labelled PUBLIC API on PULSE and lights the PRIVACY ↓ badge:
 * the request leaves the device directly (or through Tor when Tor is on) and
 * the operator sees the IP. It never handles a wallet or a share - it is a
 * read-only chain view.
 */
class XmrChainSource(
    private val transport: NetworkTransport,
    private val log: LocalLog,
) {
    suspend fun network(settings: AppSettings): ChainPoll? = withContext(Dispatchers.IO) {
        val started = System.nanoTime()
        val root = get(settings, "$BASE/networkinfo") ?: return@withContext null
        val rttMs = (System.nanoTime() - started) / 1_000_000
        val data = root.optJSONObject("data") ?: return@withContext null
        val height = data.optLong("height", 0)
        if (height <= 0) return@withContext null
        val target = data.optLong("target_height", height).takeIf { it > 0 } ?: height
        val poolKb = data.optLong("tx_pool_size_kbytes", 0)
        val fee = FeeEstimate(
            feePerKbAtomic = data.optLong("fee_per_kb", 0),
            backlogBytes = poolKb * 1000,
            pendingTxs = data.optInt("tx_pool_size", 0),
        )
        val chain = ChainSnapshot(
            height = height,
            targetHeight = target,
            difficulty = data.optString("difficulty", "0"),
            txCount = data.optLong("tx_count", 0),
            txPoolSizeBytes = poolKb * 1000,
            outgoingConnections = data.optInt("outgoing_connections_count", 0),
            incomingConnections = data.optInt("incoming_connections_count", 0),
            status = if (data.optBoolean("status", false)) "OK" else "SYNCING",
            version = "",
            nettype = when {
                data.optBoolean("testnet", false) -> "testnet"
                data.optBoolean("stagenet", false) -> "stagenet"
                else -> "mainnet"
            },
            lastBlockHash = data.optString("top_block_hash", ""),
            rttMs = rttMs,
        )
        ChainPoll(chain = chain, block = null, fee = fee, rttMs = chain.rttMs)
    }

    suspend fun block(settings: AppSettings, height: Long): BlockInfo? = withContext(Dispatchers.IO) {
        val root = get(settings, "$BASE/block/$height") ?: return@withContext null
        val data = root.optJSONObject("data") ?: return@withContext null
        val txs = data.optJSONArray("txs")
        var reward = 0L
        var txCount = 0
        val hashes = mutableListOf<String>()
        if (txs != null) {
            for (index in 0 until txs.length()) {
                val tx = txs.optJSONObject(index) ?: continue
                txCount++
                if (tx.optBoolean("coinbase", false)) {
                    reward = tx.optLong("xmr_outputs", 0)
                } else {
                    tx.optString("tx_hash").takeIf { it.isNotBlank() }?.let { hashes += it }
                }
            }
        }
        BlockInfo(
            height = data.optLong("block_height", height),
            hash = data.optString("hash", ""),
            timestamp = data.optLong("timestamp", 0),
            difficulty = "0",
            rewardAtomic = reward,
            weightBytes = data.optLong("size", 0),
            txCount = txCount,
            txHashes = hashes.take(2),
        )
    }

    private fun get(settings: AppSettings, url: String): JSONObject? {
        val client: OkHttpClient = transport.client(settings.transport)
            .newBuilder()
            .callTimeout(10, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder().url(url).header("Accept", "application/json").build()
        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string() ?: return null
                JSONObject(body)
            }
        } catch (error: IOException) {
            log.warn("fallback", "xmrchain unreachable: ${error.message}")
            null
        } catch (error: RuntimeException) {
            log.warn("fallback", "xmrchain reply unreadable")
            null
        }
    }

    private companion object {
        const val BASE = "https://xmrchain.net/api"
    }
}
