package com.sila.universal.web

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.sila.universal.SilaApp
import com.sila.universal.sync.SyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Message bridge between the existing Apps Script HTML (via SilaOfflineAdapter.html) and the app.
 *
 * Security:
 *  - Exposed with addWebMessageListener and an origin allow-list, so only pages served from
 *    script.google.com / *.googleusercontent.com (Apps Script's sandbox) can see the object.
 *  - Every message is scoped to the project the WebView was opened for.
 *  - No Google credentials, OAuth tokens or app session tokens are ever sent to JavaScript.
 *
 * Protocol: page sends JSON {id, method, args}; app replies {id, ok, result | error}.
 * The app also pushes {event:"status", ...} when connectivity or the queue changes.
 */
class NativeBridge(
    private val app: SilaApp,
    private val projectId: String,
    private val scope: CoroutineScope,
    private val onOpenOffline: () -> Unit,
) {
    private val proxies = mutableSetOf<JavaScriptReplyProxy>()

    @SuppressLint("RequiresFeature")
    fun install(webView: WebView): Boolean {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return false
        WebViewCompat.addWebMessageListener(webView, OBJECT_NAME, ALLOWED_ORIGINS, listener)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(webView, Downloads.PAGE_HOOK, ALLOWED_ORIGINS)
        }
        return true
    }

    private val listener = WebViewCompat.WebMessageListener { _: WebView, message: WebMessageCompat, origin: Uri, _: Boolean, reply: JavaScriptReplyProxy ->
        if (!isAllowedOrigin(origin)) return@WebMessageListener
        proxies += reply
        val req = runCatching { JSONObject(message.data ?: "") }.getOrNull() ?: return@WebMessageListener
        val id = req.opt("id")
        scope.launch {
            val res = JSONObject().put("id", id)
            try {
                res.put("ok", true).put("result", handle(req.optString("method"), req.optJSONObject("args") ?: JSONObject()))
            } catch (e: Exception) {
                res.put("ok", false).put("error", e.message ?: "Error")
            }
            runCatching { reply.postMessage(res.toString()) }
        }
    }

    private suspend fun handle(method: String, args: JSONObject): Any {
        val g = app.graph
        return when (method) {
            "getStatus" -> status()
            "queueRecord" -> {
                val entity = args.getString("entity")
                val data = args.getJSONObject("data")
                val recordId = args.optString("recordId").ifEmpty { null }
                val base = args.optLong("baseVersion", 0)
                if (recordId != null && base > 0) g.offline.seedIfMissing(projectId, entity, recordId, base)
                val id = g.offline.save(projectId, entity, recordId, data)
                app.graph.syncNow(projectId)
                JSONObject().put("recordId", id).put("queued", true)
            }
            "deleteRecord" -> {
                g.offline.delete(projectId, args.getString("entity"), args.getString("recordId"))
                app.graph.syncNow(projectId)
                JSONObject().put("queued", true)
            }
            "registerForms" -> {
                g.offline.cacheSchemas(projectId, args.optJSONArray("entities") ?: JSONArray())
                g.projects.setOfflineCapable(projectId, true)
                JSONObject().put("registered", true)
            }
            "cacheRecords" -> {
                g.offline.applyServerRecords(projectId, args.getString("entity"), args.optJSONArray("records") ?: JSONArray())
                JSONObject().put("cached", true)
            }
            "linkSession" -> {
                // A sync token issued by this project's own silaAuthenticate(); stored encrypted, never returned to JS.
                val token = args.getString("token")
                g.secure.saveSession(projectId, token, args.optString("user").ifEmpty { null })
                app.graph.syncNow(projectId)
                JSONObject().put("linked", true)
            }
            "saveFile" -> {
                val (detected, bytes) = Downloads.decodeDataUrl(args.getString("dataUrl"))
                val mime = args.optString("mime").ifEmpty { detected }
                val name = Downloads.fileName(args.optString("name"), mime)
                val uri = Downloads.save(app, name, mime, bytes)
                android.widget.Toast.makeText(app, "Saved to Downloads: $name", android.widget.Toast.LENGTH_SHORT).show()
                Downloads.open(app, uri, mime)
                JSONObject().put("saved", name)
            }
            "syncNow" -> { app.graph.syncNow(projectId); JSONObject().put("scheduled", true) }
            "openOffline" -> { onOpenOffline(); JSONObject() }
            else -> throw IllegalArgumentException("Unknown method: $method")
        }
    }

    suspend fun status(): JSONObject {
        val g = app.graph
        return JSONObject()
            .put("app", "SILA Universal")
            .put("bridgeVersion", 1)
            .put("online", g.connectivity.online.value)
            .put("pending", g.offline.openOpCount(projectId).first())
            .put("pendingPhotos", g.offline.pendingPhotoCount(projectId).first())
            .put("hasSession", g.secure.token(projectId) != null)
    }

    /** Push a status event to every page frame that has talked to us. Call on the main thread. */
    fun pushStatus() {
        scope.launch {
            val msg = JSONObject().put("event", "status").put("status", status()).toString()
            proxies.toList().forEach { p -> runCatching { p.postMessage(msg) }.onFailure { proxies -= p } }
        }
    }

    companion object {
        const val OBJECT_NAME = "SilaNativeBridge"
        val ALLOWED_ORIGINS = setOf("https://script.google.com", "https://*.googleusercontent.com")

        fun isAllowedOrigin(origin: Uri): Boolean {
            if (origin.scheme != "https") return false
            val h = origin.host ?: return false
            return h == "script.google.com" || h.endsWith(".googleusercontent.com")
        }
    }
}
