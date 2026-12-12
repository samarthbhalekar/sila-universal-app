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
import java.net.URLDecoder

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

    /**
     * Injected at document start into Apps Script frames only. Catches downloads that pages create
     * with blob:/data: links (typical for PDF/Excel export) and hands the bytes to the app.
     */
    val PAGE_HOOK = """
        (function () {
          if (window.__silaDl) return; window.__silaDl = true;
          function send(name, mime, dataUrl) {
            if (!window.SilaNativeBridge) return;
            SilaNativeBridge.postMessage(JSON.stringify({ id: 'dl' + Date.now(), method: 'saveFile',
              args: { name: name || '', mime: mime || '', dataUrl: dataUrl } }));
          }
          function grab(href, name) {
            if (!href) return false;
            if (href.indexOf('data:') === 0) { send(name, href.substring(5, href.indexOf(';')), href); return true; }
            if (href.indexOf('blob:') === 0) {
              fetch(href).then(function (r) { return r.blob(); }).then(function (b) {
                var fr = new FileReader(); fr.onload = function () { send(name, b.type, fr.result); }; fr.readAsDataURL(b);
              });
              return true;
            }
            return false;
          }
          document.addEventListener('click', function (e) {
            var a = e.target && e.target.closest ? e.target.closest('a') : null;
            if (a && a.href && (a.href.indexOf('blob:') === 0 || a.href.indexOf('data:') === 0)) {
              if (grab(a.href, a.getAttribute('download'))) { e.preventDefault(); e.stopPropagation(); }
            }
          }, true);
          var oc = HTMLAnchorElement.prototype.click;
          HTMLAnchorElement.prototype.click = function () {
            if (this.href && (this.href.indexOf('blob:') === 0 || this.href.indexOf('data:') === 0)) { grab(this.href, this.getAttribute('download')); return; }
            return oc.apply(this, arguments);
          };
          var ow = window.open;
          window.open = function (u) {
            if (typeof u === 'string' && (u.indexOf('blob:') === 0 || u.indexOf('data:') === 0)) { grab(u, ''); return null; }
            return ow.apply(window, arguments);
          };
        })();
    """.trimIndent()
}
