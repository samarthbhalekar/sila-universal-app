package com.sila.universal.web

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import com.sila.universal.SilaApp
import com.sila.universal.data.DownloadEntity
import java.io.File

/** A report the page asked to print (window.print / Print View). Held in memory for the preview screen. */
data class PrintRequest(val projectId: String, val html: String, val title: String, val baseUrl: String?)

object PrintJobs {
    @Volatile var pending: PrintRequest? = null
}

/** Content Uri for a managed download (app-private file shared read-only through FileProvider). */
fun managedUri(ctx: Context, d: DownloadEntity): Uri =
    FileProvider.getUriForFile(ctx, ctx.packageName + ".files", File(d.localPath))

fun openDownload(ctx: Context, d: DownloadEntity) {
    if (!File(d.localPath).exists()) {
        Toast.makeText(ctx, "File missing on this phone", Toast.LENGTH_SHORT).show(); return
    }
    runCatching { Downloads.open(ctx, managedUri(ctx, d), d.mimeType) }
}

fun shareDownload(ctx: Context, d: DownloadEntity) {
    runCatching {
        val i = Intent(Intent.ACTION_SEND).setType(d.mimeType)
            .putExtra(Intent.EXTRA_STREAM, managedUri(ctx, d))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(i, "Share ${d.fileName}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/**
 * http(s) download from a dashboard: fetched with the WebView's cookies and recorded in the
 * project's Download History. Falls back to the system downloader / browser when the server
 * returns a sign-in page instead of a file.
 */
suspend fun downloadToHistory(app: SilaApp, projectId: String, url: String, ua: String?, disposition: String?, mime: String?) {
    try {
        val f = Downloads.fetch(Downloads.directDownloadUrl(url), ua, disposition, mime)
        val d = app.graph.downloads.record(projectId, f.name, f.mime, f.bytes, sourceUrl = url)
        Toast.makeText(app, "Downloaded: ${d.fileName}", Toast.LENGTH_SHORT).show()
        openDownload(app, d)
    } catch (e: Exception) {
        if (url.contains("docs.google.com") || url.contains("drive.google.com")) {
            runCatching { app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        } else {
            Downloads.http(app, url, ua, disposition, mime)
        }
    }
}
