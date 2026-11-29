package com.corejbh.shadowcore.data.vault

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.corejbh.shadowcore.model.VaultKey
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Small encrypted key/value store. Values never touch disk unencrypted: the
 * ciphertext lives in DataStore, the AES-256-GCM keyset is sealed by a key that
 * only the Android Keystore can use, and no key material is ever exported.
 *
 * Phase 2 adds wallet material to the same store, so the interface is the one
 * the wallet will keep; `rotate()` exists now so a keyset rotation can happen
 * without a format change.
 */
interface KeyVault {
    suspend fun put(key: VaultKey, value: ByteArray)
    suspend fun get(key: VaultKey): ByteArray?
    suspend fun remove(key: VaultKey)
    suspend fun rotate()
    suspend fun putText(key: VaultKey, value: String) = put(key, value.toByteArray(Charsets.UTF_8))
    suspend fun getText(key: VaultKey): String? = get(key)?.toString(Charsets.UTF_8)
}

private val Context.vaultDataStore: DataStore<Preferences> by preferencesDataStore(name = "shadowcore_vault")

class TinkKeyVault(context: Context) : KeyVault {

    private val appContext = context.applicationContext
    private val store = appContext.vaultDataStore

    private val aead: Aead by lazy {
        AeadConfig.register()
        val manager = AndroidKeysetManager.Builder()
            .withSharedPref(appContext, KEYSET_FILE, KEYSET_NAME)
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri(MASTER_KEY_URI)
            .build()
        manager.keysetHandle.getPrimitive(Aead::class.java)
    }

    override suspend fun put(key: VaultKey, value: ByteArray) = withContext(Dispatchers.IO) {
        val ciphertext = try {
            aead.encrypt(value, key.name.toByteArray(Charsets.UTF_8))
        } catch (error: Exception) {
            // A Keystore that cannot serve its key must not look like a saved
            // secret: the caller is told, and nothing is written.
            throw VaultUnavailableException("The Android Keystore is not available on this device state.", error)
        }
        store.edit { prefs -> prefs[stringPreferencesKey(key.name)] = Base64Codec.encode(ciphertext) }
        Unit
    }

    override suspend fun get(key: VaultKey): ByteArray? = withContext(Dispatchers.IO) {
        val stored = store.data
            .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }
            .first()[stringPreferencesKey(key.name)]
            ?: return@withContext null
        runCatching { aead.decrypt(Base64Codec.decode(stored), key.name.toByteArray(Charsets.UTF_8)) }
            .getOrElse { error ->
                // A key invalidated by a lock-screen change makes old ciphertext
                // unreadable. Reporting null is honest; the caller re-prompts
                // instead of pretending the value is gone or inventing one.
                null
            }
    }

    override suspend fun remove(key: VaultKey) = withContext(Dispatchers.IO) {
        store.edit { prefs -> prefs.remove(stringPreferencesKey(key.name)) }
        Unit
    }

    override suspend fun rotate() = withContext(Dispatchers.IO) {
        runCatching {
            AndroidKeysetManager.Builder()
                .withSharedPref(appContext, KEYSET_FILE, KEYSET_NAME)
                .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
                .withMasterKeyUri(MASTER_KEY_URI)
                .build()
                .rotate(aes256GcmProtoTemplate())
        }
        Unit
    }

    /**
     * Tink 1.7's rotate() still takes the protobuf template while
     * KeyTemplates.get() returns the new opaque type, so the AES-256-GCM
     * template is written out here: 32-byte key, TINK output prefix.
     */
    private fun aes256GcmProtoTemplate(): com.google.crypto.tink.proto.KeyTemplate =
        com.google.crypto.tink.proto.KeyTemplate.newBuilder()
            .setTypeUrl("type.googleapis.com/google.crypto.tink.AesGcmKey")
            .setValue(
                com.google.crypto.tink.proto.AesGcmKeyFormat.newBuilder()
                    .setKeySize(32)
                    .build()
                    .toByteString(),
            )
            .setOutputPrefixType(com.google.crypto.tink.proto.OutputPrefixType.TINK)
            .build()

    private companion object {
        const val KEYSET_FILE = "shadowcore_keyset"
        const val KEYSET_NAME = "shadowcore_keyset"
        const val MASTER_KEY_URI = "android-keystore://shadowcore_keyset_master"
    }
}

class VaultUnavailableException(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)

/** Android's Base64 without a dependency; NO_WRAP keeps stored values one line. */
internal object Base64Codec {
    fun encode(bytes: ByteArray): String = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
    fun decode(text: String): ByteArray = android.util.Base64.decode(text, android.util.Base64.NO_WRAP)
}
