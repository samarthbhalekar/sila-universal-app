package com.sila.universal.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.util.UUID

/**
 * Encrypted (Android Keystore backed) storage for per-project sync session tokens
 * and the device id. Values here are never handed to WebView JavaScript.
 */
class SecureStore(context: Context) {
    private val prefs: SharedPreferences = run {
        val key = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "sila_secure",
            key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    val deviceId: String
        get() = prefs.getString("device_id", null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString("device_id", it).apply()
        }

    fun token(projectId: String): String? = prefs.getString("token_$projectId", null)
    fun user(projectId: String): String? = prefs.getString("user_$projectId", null)

    fun saveSession(projectId: String, token: String, user: String?) {
        prefs.edit().putString("token_$projectId", token).putString("user_$projectId", user).apply()
    }

    fun clearSession(projectId: String) {
        prefs.edit().remove("token_$projectId").remove("user_$projectId").apply()
    }

    var darkMode: String
        get() = prefs.getString("dark_mode", "system") ?: "system"
        set(v) { prefs.edit().putString("dark_mode", v).apply() }
}
