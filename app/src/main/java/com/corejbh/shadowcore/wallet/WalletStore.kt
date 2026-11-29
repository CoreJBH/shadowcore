package com.corejbh.shadowcore.wallet

import com.corejbh.shadowcore.data.vault.KeyVault
import com.corejbh.shadowcore.model.VaultKey

/**
 * Wallet material in the existing encrypted vault.
 *
 * What is stored: the wallet file password, the metadata (name, network,
 * address, restore height, subaddress labels) and the local send journal. All
 * three are AES-256-GCM ciphertext sealed by the Android Keystore, the same
 * store the pool password already uses.
 *
 * What is never stored: the seed. It lives only inside the encrypted `.keys`
 * file the engine wrote, and is read back through `nativeSeed` while the backup
 * sheet is open. There is no plaintext copy on disk and no log line with it.
 */
class WalletStore(private val vault: KeyVault) {

    suspend fun meta(): WalletMeta? =
        vault.getText(VaultKey.WALLET_META)?.let { WalletMetaCodec.decode(it) }

    suspend fun saveMeta(meta: WalletMeta) {
        vault.putText(VaultKey.WALLET_META, WalletMetaCodec.encode(meta))
    }

    suspend fun password(): String? = vault.getText(VaultKey.WALLET_PASSWORD)

    suspend fun savePassword(password: String) {
        vault.putText(VaultKey.WALLET_PASSWORD, password)
    }

    suspend fun journal(): List<TxRecord> =
        vault.getText(VaultKey.WALLET_JOURNAL)?.let { TxJournalCodec.decode(it) } ?: emptyList()

    suspend fun appendJournal(record: TxRecord): List<TxRecord> {
        val updated = TxJournalCodec.trim(journal() + record)
        vault.putText(VaultKey.WALLET_JOURNAL, TxJournalCodec.encode(updated))
        return updated
    }

    suspend fun saveJournal(records: List<TxRecord>) {
        vault.putText(VaultKey.WALLET_JOURNAL, TxJournalCodec.encode(TxJournalCodec.trim(records)))
    }

    /** Removes every wallet key. The engine's `.keys` file is not touched. */
    suspend fun clear() {
        vault.remove(VaultKey.WALLET_PASSWORD)
        vault.remove(VaultKey.WALLET_META)
        vault.remove(VaultKey.WALLET_JOURNAL)
    }
}
