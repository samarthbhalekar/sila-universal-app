package com.sila.universal.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.util.UUID

/** Abstraction so tests can use an in-memory store. */
interface TokenStore {
    val deviceId: String
    fun token(projectId: String): String?
    fun user(projectId: String): String?
    fun saveSession(projectId: String, token: String, user: String?)
    fun clearSession(projectId: String)
    var darkMode: String
}

class InMemoryTokenStore : TokenStore {
    private val m = mutableMapOf<String, String?>()
    override val deviceId = "test-device"
    override fun token(projectId: String) = m["t_$projectId"]
    override fun user(projectId: String) = m["u_$projectId"]
    override fun saveSession(projectId: String, token: String, user: String?) { m["t_$projectId"] = token; m["u_$projectId"] = user }
    override fun clearSession(projectId: String) { m.remove("t_$projectId"); m.remove("u_$projectId") }
    override var darkMode: String = "light"
}

/**
 * Encrypted (Android Keystore backed) storage for per-project sync session tokens,
 * the device id and small settings. Values here are never handed to WebView JavaScript.
 */
class SecureStore(context: Context) : TokenStore {
    private val prefs: SharedPreferences = try {
        open(context)
    } catch (e: Exception) {
        // Keystore entry can be lost (e.g. after a device restore); start a fresh encrypted file.
        context.deleteSharedPreferences(FILE)
        open(context)
    }

    private fun open(context: Context): SharedPreferences {
        val key = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            context,
            FILE,
            key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    override val deviceId: String
        get() = prefs.getString("device_id", null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString("device_id", it).apply()
        }

    override fun token(projectId: String): String? = prefs.getString("token_$projectId", null)
    override fun user(projectId: String): String? = prefs.getString("user_$projectId", null)

    override fun saveSession(projectId: String, token: String, user: String?) {
        prefs.edit().putString("token_$projectId", token).putString("user_$projectId", user).apply()
    }

    override fun clearSession(projectId: String) {
        prefs.edit().remove("token_$projectId").remove("user_$projectId").apply()
    }

    override var darkMode: String
        get() = prefs.getString("dark_mode", "light") ?: "light"
        set(v) { prefs.edit().putString("dark_mode", v).apply() }

    private companion object { const val FILE = "sila_secure" }
}
