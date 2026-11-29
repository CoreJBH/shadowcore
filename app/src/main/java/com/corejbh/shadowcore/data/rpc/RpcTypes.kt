package com.corejbh.shadowcore.data.rpc

import com.corejbh.shadowcore.model.ChainSnapshot

data class RpcError(val code: Int, val message: String)

data class RpcResult<T>(
    val value: T? = null,
    val error: RpcError? = null,
    val rttMs: Long = 0,
) {
    val ok: Boolean get() = value != null && error == null

    companion object {
        fun <T> failure(code: Int, message: String, rttMs: Long = 0) =
            RpcResult<T>(error = RpcError(code, message), rttMs = rttMs)
    }
}

data class BlockInfo(
    val height: Long,
    val hash: String,
    val timestamp: Long,
    val difficulty: String,
    val rewardAtomic: Long,
    val weightBytes: Long,
    val txCount: Int,
    val txHashes: List<String> = emptyList(),
    val topHash: String = "",
)

data class TxInfo(
    val txid: String,
    val blockHeight: Long,
    val feeAtomic: Long,
    val sizeBytes: Long,
    val inPool: Boolean,
    val doubleSpend: Boolean,
)

data class FeeEstimate(
    val feePerKbAtomic: Long,
    val backlogBytes: Long,
    val pendingTxs: Int = 0,
)

/** Everything PULSE needs from one poll, gathered so a screen makes one pass. */
data class ChainPoll(
    val chain: ChainSnapshot,
    val block: BlockInfo?,
    val fee: FeeEstimate?,
    val rttMs: Long,
)
