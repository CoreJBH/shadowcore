package com.corejbh.shadowcore.data.rpc

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Replies in the shape monerod's `core_rpc_server_commands_defs.h` writes them. */
class MonerodRepliesTest {

    @Test
    fun readsAMinedTransaction() {
        val body = JSONObject(
            """{"status":"OK","txs":[{"tx_hash":"ab","as_hex":"00112233","in_pool":false,"double_spend_seen":false,
               "block_height":3304000,"as_json":"{\"version\":2,\"rct_signatures\":{\"type\":6,\"txnFee\":30640000}}"}]}""",
        )
        val tx = MonerodReplies.transaction(body, "ab")!!
        assertEquals(3_304_000L, tx.blockHeight)
        assertEquals(30_640_000L, tx.feeAtomic)
        assertEquals(4L, tx.sizeBytes)
    }

    @Test
    fun aPoolTransactionHasNoBlock() {
        val tx = MonerodReplies.transaction(
            JSONObject("""{"txs":[{"tx_hash":"ab","as_hex":"","pruned_as_hex":"0011","prunable_as_hex":"22","in_pool":true}]}"""),
            "ab",
        )!!
        assertTrue(tx.inPool)
        assertEquals(0L, tx.blockHeight)
        assertEquals(3L, tx.sizeBytes)
        assertEquals(0L, tx.feeAtomic)
    }

    @Test
    fun anUnknownTransactionIsNull() {
        assertNull(MonerodReplies.transaction(JSONObject("""{"missed_tx":["ab"],"status":"OK"}"""), "ab"))
    }

    @Test
    fun feeIsPerByteAndPoolStatsCarryBytes() {
        assertEquals(20_000_000L, MonerodReplies.feePerKb(JSONObject("""{"fee":20000,"fees":[20000,80000]}""")))
        val stats = JSONObject("""{"pool_stats":{"bytes_total":152000,"txs_total":71},"status":"OK"}""")
        assertEquals(152_000L to 71, MonerodReplies.pool(stats))
        assertEquals(0L to 0, MonerodReplies.pool(JSONObject("{}")))
    }
}
