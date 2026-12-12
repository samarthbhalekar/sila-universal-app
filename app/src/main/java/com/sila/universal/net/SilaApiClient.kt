package com.sila.universal.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiException(message: String, val retryable: Boolean) : Exception(message)

data class PingResult(val reachable: Boolean, val offlineCapable: Boolean, val message: String)

/** Sync API used by the engine; an interface so tests can plug in a fake server. */
interface SilaApi {
    suspend fun ping(execUrl: String): PingResult
    override suspend fun call(execUrl: String, action: String, payload: JSONObject, token: String?, deviceId: String): JSONObject
}

/**
 * Talks to the SILA Sync API exposed by an Apps Script Web App (see apps-script/SilaSync.gs).
 * Requests are JSON POSTs to the /exec URL. Apps Script answers a POST with a 302 to
 * script.googleusercontent.com which must be fetched with GET — OkHttp does exactly that.
 */
class SilaApiClient : SilaApi {
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(false) // never downgrade to http
        .build()

    override suspend fun ping(execUrl: String): PingResult = withContext(Dispatchers.IO) {
        val base = execUrl.toHttpUrlOrNull()
            ?: return@withContext PingResult(false, false, "Invalid URL")
        val url = base.newBuilder().addQueryParameter("sila", "ping").build()
        try {
            http.newCall(Request.Builder().url(url).get().build()).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) return@withContext PingResult(false, false, "HTTP ${res.code}")
                val json = runCatching { JSONObject(body) }.getOrNull()
                if (json?.optBoolean("sila") == true) {
                    PingResult(true, true, "Connected. SILA Sync API v${json.optString("version")} found – offline mode available.")
                } else if (res.request.url.host == "accounts.google.com") {
                    PingResult(true, false, "Reachable, but Google sign-in is required. Offline sync needs the Web App deployed with access 'Anyone'.")
                } else {
                    PingResult(true, false, "Web App reachable. Offline adapter not installed yet – app will work online only.")
                }
            }
        } catch (e: IOException) {
            PingResult(false, false, "Network error: ${e.message}")
        }
    }

    /** Generic API call. Throws ApiException(retryable) on failure. */
    override suspend fun call(execUrl: String, action: String, payload: JSONObject, token: String?, deviceId: String): JSONObject =
        withContext(Dispatchers.IO) {
            if (!execUrl.startsWith("https://")) throw ApiException("HTTPS required", false)
            val body = JSONObject()
                .put("sila", 1)
                .put("action", action)
                .put("token", token ?: JSONObject.NULL)
                .put("deviceId", deviceId)
                .put("payload", payload)
                .toString()
                .toRequestBody("text/plain; charset=utf-8".toMediaType())
            val req = Request.Builder().url(execUrl).post(body).build()
            val text = try {
                http.newCall(req).execute().use { res ->
                    if (res.code == 429 || res.code >= 500) throw ApiException("Server busy (HTTP ${res.code})", true)
                    if (!res.isSuccessful) throw ApiException("HTTP ${res.code}", false)
                    res.body?.string().orEmpty()
                }
            } catch (e: IOException) {
                throw ApiException("Network: ${e.message}", true)
            }
            val json = try { JSONObject(text) } catch (e: Exception) {
                throw ApiException(
                    if (text.contains("accounts.google.com") || text.contains("<html", true))
                        "Server returned a web page instead of API data. Check that the script has doPost() → silaHandlePost(e) and is deployed with access 'Anyone'."
                    else "Bad response from server", false
                )
            }
            if (!json.optBoolean("ok")) {
                val code = json.optString("code")
                throw ApiException(json.optString("error", "Server error"), code == "BUSY" || code == "LOCK")
            }
            json
        }
}
