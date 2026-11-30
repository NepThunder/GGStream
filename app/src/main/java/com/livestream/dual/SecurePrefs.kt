package com.livestream.dual

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys

/**
 * Single access point for `stream_prefs`.
 *
 * Tokens, stream keys and OAuth state live here, so the file must not be
 * readable from a backup or a plain-text dump (audit S4). Values are stored
 * in EncryptedSharedPreferences (AES-256-GCM, key in the Android Keystore).
 *
 * On first use after the switch, any values still in the old plaintext
 * `stream_prefs` file are copied over once and the old file is cleared, so
 * an update does not sign the user out or lose the saved livestream.
 * If encrypted storage cannot be created on a device, we fall back to the
 * plaintext file rather than breaking sign-in / streaming.
 */
object SecurePrefs {
    private const val TAG = "SecurePrefs"
    private const val LEGACY_NAME = "stream_prefs"
    private const val ENCRYPTED_NAME = "stream_prefs_enc"

    @Volatile
    private var cached: SharedPreferences? = null

    @Volatile
    private var migrated = false

    fun prefs(context: Context): SharedPreferences {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val created = try {
                // security-crypto 1.0.0 API: MasterKey (Builder) only exists
                // from 1.1.0-alpha; here the key alias comes from MasterKeys.
                val masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
                EncryptedSharedPreferences.create(
                    ENCRYPTED_NAME,
                    masterKeyAlias,
                    context,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
            } catch (e: Exception) {
                Log.e(TAG, "Encrypted prefs unavailable, falling back to plaintext", e)
                null
            }
            val result = created ?: context.getSharedPreferences(
                LEGACY_NAME, Context.MODE_PRIVATE
            )
            cached = result
            if (created != null) migrateOnce(context, created)
            return result
        }
    }

    private fun migrateOnce(context: Context, encrypted: SharedPreferences) {
        if (migrated) return
        migrated = true
        try {
            val legacy = context.getSharedPreferences(LEGACY_NAME, Context.MODE_PRIVATE)
            val legacyEntries = legacy.all
            if (legacyEntries.isEmpty()) return
            if (encrypted.all.isNotEmpty()) {
                // Already migrated on a previous run; just clear the legacy copy.
                legacy.edit().clear().apply()
                return
            }
            val edit = encrypted.edit()
            for ((key, value) in legacyEntries) {
                when (value) {
                    is String -> edit.putString(key, value)
                    is Long -> edit.putLong(key, value)
                    is Int -> edit.putInt(key, value)
                    is Boolean -> edit.putBoolean(key, value)
                    is Float -> edit.putFloat(key, value)
                    is Set<*> -> {
                        @Suppress("UNCHECKED_CAST")
                        edit.putStringSet(key, value as Set<String>)
                    }
                }
            }
            edit.apply()
            legacy.edit().clear().apply()
            Log.d(TAG, "Migrated ${legacyEntries.size} entries from plaintext prefs")
        } catch (e: Exception) {
            Log.e(TAG, "Prefs migration failed, keeping legacy values in place", e)
        }
    }
}
