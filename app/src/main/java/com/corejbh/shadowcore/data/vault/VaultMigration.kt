package com.corejbh.shadowcore.data.vault

import com.corejbh.shadowcore.data.settings.SettingsRepository
import com.corejbh.shadowcore.model.VaultKey
import com.corejbh.shadowcore.telemetry.LocalLog

/**
 * One-time repairs that move secrets to the single place they belong.
 *
 * 1.0.1 kept the node's TLS pin digest twice: `node.pinSha256` in the settings
 * file and `NODE_TLS_PIN` in the Keystore vault. The copy in the settings tile
 * was plaintext and could disagree with the vault, so the vault becomes the only
 * source and the settings copy is deleted — but only after the vault really has
 * the value. A Keystore that refuses the write leaves the old copy in place; a
 * pin that vanished is worse than a pin that is in the wrong file.
 */
object VaultMigration {

    suspend fun moveLegacyNodePin(settings: SettingsRepository, vault: KeyVault, log: LocalLog) {
        val legacy = runCatching { settings.legacyNodePin() }.getOrDefault("").trim()
        if (legacy.isEmpty()) return

        val stored = runCatching { vault.getText(VaultKey.NODE_TLS_PIN) }.getOrNull()
        if (stored.isNullOrBlank()) {
            val moved = runCatching { vault.putText(VaultKey.NODE_TLS_PIN, legacy) }.isSuccess
            if (!moved) {
                log.warn("vault", "node TLS pin stays in the settings file: the vault refused the write")
                return
            }
        }

        runCatching { settings.clearLegacyNodePin() }
        log.info("vault", "node TLS pin now lives only in the vault")
    }
}
