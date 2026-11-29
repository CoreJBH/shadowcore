package com.corejbh.shadowcore.wallet

import org.json.JSONArray
import org.json.JSONObject

/** The engine's `MONERO_NetworkType_*` values, as the JNI contract passes them. */
enum class WalletNetwork(val jniValue: Int, val label: String) {
    MAINNET(0, "MAINNET"),
    TESTNET(1, "TESTNET");

    companion object {
        fun of(label: String): WalletNetwork =
            entries.firstOrNull { it.name == label } ?: MAINNET
    }
}

/** A subaddress this device created; the label lives here because the engine has no index. */
data class SubaddressMeta(val index: Int, val label: String)

/**
 * Everything about the wallet that is not a secret and not a number the engine
 * reports. It is stored encrypted in the vault, next to the wallet password.
 *
 * The seed is deliberately absent: it stays inside the encrypted `.keys` file
 * the engine owns, and is read back only through `nativeSeed` while the backup
 * screen is open.
 */
data class WalletMeta(
    val name: String = DEFAULT_NAME,
    val network: WalletNetwork = WalletNetwork.MAINNET,
    val address: String = "",
    val createdAtEpochMs: Long = 0L,
    val restoreHeight: Long = 0L,
    /** True when the seed carries a 25th-word passphrase instead of a checksum. */
    val passphrase: Boolean = false,
    val seedBackedUp: Boolean = false,
    val subaddresses: List<SubaddressMeta> = listOf(SubaddressMeta(0, "Primary")),
) {
    companion object {
        /**
         * No extension: the JNI shim appends `.keys` / `.cache` itself, exactly
         * as `WalletManager_walletExists` expects.
         */
        const val DEFAULT_NAME = "shadowcore"
        const val PRIMARY_LABEL = "Primary"
    }
}

object WalletMetaCodec {
    fun encode(meta: WalletMeta): String = JSONObject().apply {
        put("v", 1)
        put("name", meta.name)
        put("network", meta.network.name)
        put("address", meta.address)
        put("createdAt", meta.createdAtEpochMs)
        put("restoreHeight", meta.restoreHeight)
        put("passphrase", meta.passphrase)
        put("seedBackedUp", meta.seedBackedUp)
        put("subaddresses", JSONArray().apply {
            meta.subaddresses.forEach { entry ->
                put(JSONObject().put("i", entry.index).put("l", entry.label))
            }
        })
    }.toString()

    fun decode(text: String): WalletMeta? = runCatching {
        val json = JSONObject(text)
        val subaddresses = sequence {
            val array = json.optJSONArray("subaddresses") ?: JSONArray()
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                yield(SubaddressMeta(item.optInt("i", 0), item.optString("l", "")))
            }
        }.toList()
        WalletMeta(
            name = json.optString("name", WalletMeta.DEFAULT_NAME).ifBlank { WalletMeta.DEFAULT_NAME },
            network = WalletNetwork.of(json.optString("network", WalletNetwork.MAINNET.name)),
            address = json.optString("address", ""),
            createdAtEpochMs = json.optLong("createdAt", 0L),
            restoreHeight = json.optLong("restoreHeight", 0L),
            passphrase = json.optBoolean("passphrase", false),
            seedBackedUp = json.optBoolean("seedBackedUp", false),
            subaddresses = subaddresses
                .ifEmpty { listOf(SubaddressMeta(0, WalletMeta.PRIMARY_LABEL)) }
                .sortedBy { it.index },
        )
    }.getOrNull()
}
