package com.sila.universal.web

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * PDF / Excel / any file downloads coming from a dashboard.
 *  - http(s) links  → Android DownloadManager (with the WebView's cookies, so signed-in Drive links work)
 *  - data: / blob: → bytes handed over by the page script, saved into Downloads
 */
object Downloads {

    fun http(ctx: Context, url: String, userAgent: String?, contentDisposition: String?, mimeType: String?) {
        try {
            val name = URLUtil.guessFileName(url, contentDisposition, mimeType)
            val req = DownloadManager.Request(Uri.parse(url))
                .setTitle(name)
                .setMimeType(mimeType)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            CookieManager.getInstance().getCookie(url)?.let { req.addRequestHeader("Cookie", it) }
            userAgent?.let { req.addRequestHeader("User-Agent", it) }
            ctx.getSystemService(DownloadManager::class.java).enqueue(req)
            Toast.makeText(ctx, "Downloading $name…", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            // Fall back to the browser rather than failing silently.
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    /** Decodes a data: URL into (mime, bytes). */
    fun decodeDataUrl(dataUrl: String): Pair<String, ByteArray> {
        val comma = dataUrl.indexOf(',')
        require(dataUrl.startsWith("data:") && comma > 0) { "Not a data URL" }
        val meta = dataUrl.substring(5, comma)
        val mime = meta.substringBefore(';').ifBlank { "application/octet-stream" }
        val payload = dataUrl.substring(comma + 1)
        val bytes = if (meta.contains(";base64")) Base64.decode(payload, Base64.DEFAULT)
        else URLDecoder.decode(payload, "UTF-8").toByteArray()
        return mime to bytes
    }

    fun fileName(requested: String?, mime: String): String {
        val clean = requested?.trim()?.replace(Regex("[\\\\/:*?\"<>|]"), "_").orEmpty()
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
            ?: when (mime) {
                "application/pdf" -> "pdf"
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "xlsx"
                "text/csv" -> "csv"
                else -> "bin"
            }
        return when {
            clean.isEmpty() -> "download_${System.currentTimeMillis()}.$ext"
            clean.contains('.') -> clean
            else -> "$clean.$ext"
        }
    }

    /** Saves bytes into the public Downloads folder and returns a content Uri that can be opened. */
    suspend fun save(ctx: Context, name: String, mime: String, bytes: ByteArray): Uri = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = ctx.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Cannot create download")
            resolver.openOutputStream(uri)?.use { it.write(bytes) }
            values.clear(); values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } else {
            val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "").apply { mkdirs() }
            val f = File(dir, name)
            f.writeBytes(bytes)
            FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        }
    }

    fun open(ctx: Context, uri: Uri, mime: String) {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(Intent.createChooser(i, "Open with").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    data class Fetched(val name: String, val mime: String, val bytes: ByteArray)

    /** OkHttp cookie jar that reads the WebView's cookies, so signed-in downloads work after redirects. */
    private val webViewCookies = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val cm = CookieManager.getInstance()
            cookies.forEach { cm.setCookie(url.toString(), it.toString()) }
        }
        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val raw = CookieManager.getInstance().getCookie(url.toString()) ?: return emptyList()
            return raw.split(";").mapNotNull { Cookie.parse(url, it.trim()) }
        }
    }
    private val http by lazy { OkHttpClient.Builder().cookieJar(webViewCookies).followRedirects(true).build() }

    /** Downloads an http(s) file into memory with the dashboard's cookies. Throws when the result is a web page. */
    suspend fun fetch(url: String, userAgent: String?, contentDisposition: String?, mimeType: String?): Fetched =
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url(url).apply { userAgent?.let { header("User-Agent", it) } }.build()
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                val headerMime = r.header("Content-Type")?.substringBefore(';')?.trim()
                val mime = mimeType?.takeIf { it.isNotBlank() && it != "application/octet-stream" } ?: headerMime ?: "application/octet-stream"
                if (mime == "text/html") throw IOException("Got a web page instead of a file (sign-in needed?)")
                val name = URLUtil.guessFileName(url, contentDisposition ?: r.header("Content-Disposition"), mime)
                Fetched(name, mime, r.body?.bytes() ?: ByteArray(0))
            }
        }

    private val DRIVE_FILE = Regex("^/file/d/([A-Za-z0-9_-]+)")

    /** Links that are file downloads even though they look like navigation (Drive file / Docs export). */
    fun looksLikeDownload(u: Uri): Boolean {
        val host = u.host ?: return false
        val path = u.path.orEmpty().lowercase()
        if (host == "drive.google.com" && path.startsWith("/uc") && u.getQueryParameter("export") == "download") return true
        if (host == "drive.google.com" && DRIVE_FILE.containsMatchIn(u.path.orEmpty())) return true
        if (host == "docs.google.com" && path.contains("/export")) return true
        if (host.endsWith("googleusercontent.com") && path.contains("/download")) return true
        return Regex("\\.(pdf|xlsx|xls|csv|docx|doc|pptx|zip)$").containsMatchIn(path)
    }

    /** Drive "view" links (drive.google.com/file/d/ID/view) → direct download link; others unchanged. */
    fun directDownloadUrl(url: String): String {
        val u = Uri.parse(url)
        if (u.host != "drive.google.com") return url
        val id = DRIVE_FILE.find(u.path.orEmpty())?.groupValues?.get(1) ?: return url
        return "https://drive.google.com/uc?export=download&id=$id"
    }

    /**
     * Injected at document start into Apps Script frames only.
     *  - Downloads made with blob:/data: links (typical PDF/Excel export) are handed to the app.
     *  - window.print() and "Print View" popups (window.open('') + document.write) are sent to the
     *    app's print preview, because Android WebView has no print dialog of its own.
     */
    val PAGE_HOOK = """
        (function () {
          if (window.__silaHook) return; window.__silaHook = true;
          function post(method, args) {
            if (!window.SilaNativeBridge) return false;
            SilaNativeBridge.postMessage(JSON.stringify({ id: 'h' + Date.now() + Math.random(), method: method, args: args }));
            return true;
          }
          function send(name, mime, dataUrl) { post('saveFile', { name: name || '', mime: mime || '', dataUrl: dataUrl }); }
          // Remember blobs this frame creates, so a download still works after the page revokes the URL.
          var blobs = {}, order = [];
          var oCreate = URL.createObjectURL;
          URL.createObjectURL = function (o) {
            var u = oCreate.apply(URL, arguments);
            try { if (o instanceof Blob) { blobs[u] = o; order.push(u); if (order.length > 25) delete blobs[order.shift()]; } } catch (e) {}
            return u;
          };
          function readBlob(b, name, mime) {
            var fr = new FileReader(); fr.onload = function () { send(name, mime || b.type, fr.result); }; fr.readAsDataURL(b);
          }
          function grab(href, name, mime) {
            if (!href) return false;
            if (href.indexOf('data:') === 0) { send(name, href.substring(5, href.indexOf(';')), href); return true; }
            if (href.indexOf('blob:') === 0) {
              if (blobs[href]) { readBlob(blobs[href], name, mime); return true; }
              fetch(href).then(function (r) { return r.blob(); }).then(function (b) { readBlob(b, name, mime); }).catch(function () {});
              return true;
            }
            return false;
          }
          function isFileLink(a) { return a && a.href && (a.href.indexOf('blob:') === 0 || a.href.indexOf('data:') === 0); }
          // FileSaver-style downloads: a.dispatchEvent(new MouseEvent('click')) on a link not in the page.
          var oDispatch = EventTarget.prototype.dispatchEvent;
          EventTarget.prototype.dispatchEvent = function (ev) {
            if (ev && ev.type === 'click' && this instanceof HTMLAnchorElement && isFileLink(this) && !this.isConnected) {
              grab(this.href, this.getAttribute('download')); return false;
            }
            return oDispatch.apply(this, arguments);
          };
          // The app asks every frame for a blob it saw as a download; only the frame that owns it answers.
          function listen() {
            if (!window.SilaNativeBridge || window.__silaListen) return; window.__silaListen = true;
            SilaNativeBridge.addEventListener('message', function (e) {
              var m; try { m = JSON.parse(e.data); } catch (x) { return; }
              if (m && m.event === 'grabBlob' && blobs[m.url]) grab(m.url, m.name, m.mime);
            });
            post('hello', {});
          }
          listen(); document.addEventListener('DOMContentLoaded', listen);
          document.addEventListener('click', function (e) {
            var a = e.target && e.target.closest ? e.target.closest('a') : null;
            if (isFileLink(a)) {
              if (grab(a.href, a.getAttribute('download'))) { e.preventDefault(); e.stopPropagation(); }
            }
          }, true);
          var oc = HTMLAnchorElement.prototype.click;
          HTMLAnchorElement.prototype.click = function () {
            if (this.href && (this.href.indexOf('blob:') === 0 || this.href.indexOf('data:') === 0)) { grab(this.href, this.getAttribute('download')); return; }
            return oc.apply(this, arguments);
          };

          function snapshot(doc) {
            var root = doc.documentElement.cloneNode(true);
            var sc = doc.querySelectorAll('canvas'), dc = root.querySelectorAll('canvas');
            for (var i = 0; i < sc.length && i < dc.length; i++) {
              try {
                var img = doc.createElement('img');
                img.src = sc[i].toDataURL('image/png');
                img.style.width = sc[i].style.width || (sc[i].clientWidth || sc[i].width) + 'px';
                img.style.height = sc[i].style.height || (sc[i].clientHeight || sc[i].height) + 'px';
                img.style.maxWidth = '100%';
                dc[i].parentNode.replaceChild(img, dc[i]);
              } catch (e) {}
            }
            var si = doc.querySelectorAll('input,textarea,select'), di = root.querySelectorAll('input,textarea,select');
            for (var j = 0; j < si.length && j < di.length; j++) {
              var a = si[j], b = di[j];
              if (a.tagName === 'TEXTAREA') b.textContent = a.value;
              else if (a.tagName === 'SELECT') {
                for (var k = 0; k < b.options.length; k++) {
                  if (k === a.selectedIndex) b.options[k].setAttribute('selected', 'selected'); else b.options[k].removeAttribute('selected');
                }
              } else if (a.type === 'checkbox' || a.type === 'radio') {
                if (a.checked) b.setAttribute('checked', 'checked'); else b.removeAttribute('checked');
              } else b.setAttribute('value', a.value);
            }
            var scripts = root.querySelectorAll('script');
            for (var s = 0; s < scripts.length; s++) scripts[s].parentNode.removeChild(scripts[s]);
            return '<!DOCTYPE html>' + root.outerHTML;
          }
          function requestPrint(doc, title) {
            var href = doc.location ? String(doc.location.href) : '';
            var base = href && href !== 'about:blank' ? href : String(location.href);
            return post('print', { html: snapshot(doc), title: title || doc.title || document.title || 'Report', baseUrl: base });
          }
          window.__silaRequestPrint = requestPrint;
          var nativePrint = window.print;
          window.print = function () { if (!requestPrint(document)) return nativePrint.apply(window, arguments); };

          var ow = window.open;
          window.open = function (u) {
            if (typeof u === 'string' && (u.indexOf('blob:') === 0 || u.indexOf('data:') === 0)) { grab(u, ''); return null; }
            if (!u || u === 'about:blank') {
              var f = document.createElement('iframe');
              f.style.cssText = 'position:fixed;left:-10000px;top:0;width:900px;height:700px;border:0;visibility:hidden';
              (document.body || document.documentElement).appendChild(f);
              var w = f.contentWindow;
              w.print = function () { requestPrint(f.contentDocument, f.contentDocument.title); };
              w.close = function () { setTimeout(function () { if (f.parentNode) f.parentNode.removeChild(f); }, 1500); };
              w.focus = function () {};
              return w;
            }
            return ow.apply(window, arguments);
          };
        })();
    """.trimIndent()
}
