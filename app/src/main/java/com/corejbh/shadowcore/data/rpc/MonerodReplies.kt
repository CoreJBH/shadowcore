package com.corejbh.shadowcore.data.rpc

import org.json.JSONObject

/** Reads monerod's replies whose fields are not what their names suggest. */
internal object MonerodReplies {

    /** One entry of `/get_transactions`, or null when the node does not know the id. */
    fun transaction(body: JSONObject, txid: String): TxInfo? {
        val tx = body.optJSONArray("txs")?.optJSONObject(0) ?: return null
        val inPool = tx.optBoolean("in_pool", false)
        // The reply has no fee or size field: the fee is inside the decoded
        // transaction and the size is the length of its hex form.
        val decoded = runCatching { JSONObject(tx.optString("as_json", "")) }.getOrNull()
        val hexLength = tx.optString("as_hex", "").length.takeIf { it > 0 }
            ?: (tx.optString("pruned_as_hex", "").length + tx.optString("prunable_as_hex", "").length)
        return TxInfo(
            txid = tx.optString("tx_hash", txid),
            // A transaction in the pool has no block; the field is absent then.
            blockHeight = if (inPool) 0 else tx.optLong("block_height", 0),
            feeAtomic = decoded?.optJSONObject("rct_signatures")?.optLong("txnFee", 0) ?: 0,
            sizeBytes = hexLength / 2L,
            inPool = inPool,
            doubleSpend = tx.optBoolean("double_spend_seen", false),
        )
    }

    /** `get_fee_estimate` answers in atomic units per byte; the app shows them per kB. */
    fun feePerKb(body: JSONObject): Long = body.optLong("fee", 0) * 1000

    /** Bytes and count from `/get_transaction_pool_stats`. */
    fun pool(body: JSONObject): Pair<Long, Int> {
        val stats = body.optJSONObject("pool_stats") ?: return 0L to 0
        return stats.optLong("bytes_total", 0) to stats.optInt("txs_total", 0)
    }
}
