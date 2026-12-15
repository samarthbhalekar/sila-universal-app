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
    private val onOpenPrint: () -> Unit = {},
    /** Origins allowed to use the bridge; tests pass their own local test origin. */
    private val origins: Set<String> = ALLOWED_ORIGINS,
) {
    private val proxies = mutableSetOf<JavaScriptReplyProxy>()

    @SuppressLint("RequiresFeature")
    fun install(webView: WebView): Boolean {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return false
        WebViewCompat.addWebMessageListener(webView, OBJECT_NAME, origins, listener)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(webView, Downloads.PAGE_HOOK, origins)
        }
        return true
    }

    private val listener = WebViewCompat.WebMessageListener { _: WebView, message: WebMessageCompat, origin: Uri, _: Boolean, reply: JavaScriptReplyProxy ->
        if (!isAllowedOrigin(origin) && "${origin.scheme}://${origin.host}" !in origins) return@WebMessageListener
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

    internal suspend fun handle(method: String, args: JSONObject): Any {
        val g = app.graph
        return when (method) {
            "getStatus" -> status()
            "hello" -> JSONObject().put("ok", true)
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
                val d = g.downloads.record(projectId, args.optString("name"), mime, bytes)
                android.widget.Toast.makeText(app, "Downloaded: ${d.fileName}", android.widget.Toast.LENGTH_SHORT).show()
                openDownload(app, d)
                JSONObject().put("saved", d.fileName).put("downloadId", d.id)
            }
            "print" -> {
                PrintJobs.pending = PrintRequest(
                    projectId = projectId,
                    html = args.getString("html"),
                    title = args.optString("title").ifEmpty { "Report" },
                    baseUrl = args.optString("baseUrl").ifEmpty { null },
                )
                onOpenPrint()
                JSONObject().put("preview", true)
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

    /** Sends an event to every page frame that has talked to the app. */
    fun broadcast(msg: JSONObject) {
        val text = msg.toString()
        proxies.toList().forEach { p -> runCatching { p.postMessage(text) }.onFailure { proxies -= p } }
    }

    /**
     * Single place for WebView downloads (used by the dashboard screen and by tests):
     * data: decoded here, blob: fetched by the page frame that owns it, http(s) fetched with cookies.
     * Every file is recorded in this project's Download History.
     */
    fun onDownloadStart(url: String, userAgent: String?, contentDisposition: String?, mimeType: String?) {
        when {
            url.startsWith("data:") -> scope.launch {
                runCatching {
                    val (m, bytes) = Downloads.decodeDataUrl(url)
                    val d = app.graph.downloads.record(projectId, null, m, bytes)
                    android.widget.Toast.makeText(app, "Downloaded: ${d.fileName}", android.widget.Toast.LENGTH_SHORT).show()
                    openDownload(app, d)
                }
            }
            url.startsWith("blob:") -> {
                val name = android.webkit.URLUtil.guessFileName(url, contentDisposition, mimeType)
                    .takeIf { !contentDisposition.isNullOrBlank() }
                broadcast(JSONObject().put("event", "grabBlob").put("url", url).put("name", name ?: "").put("mime", mimeType ?: ""))
            }
            url.startsWith("http") -> scope.launch { downloadToHistory(app, projectId, url, userAgent, contentDisposition, mimeType) }
        }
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
