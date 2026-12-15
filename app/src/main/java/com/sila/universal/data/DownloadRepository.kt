package com.sila.universal.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.sila.universal.web.Downloads
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Project-wise Download Management.
 *
 * Every file downloaded from a project's dashboard is stored in app-managed storage under
 * files/downloads/<projectId>/ (so projects never mix) and listed in the `downloads` table.
 * A copy is also placed in the phone's public Downloads folder so it can be opened by other apps.
 */
class DownloadRepository(
    private val db: AppDatabase,
    private val ctx: Context,
    /** Tests switch this off (no MediaStore in the JVM). */
    private val exportToPublic: Boolean = true,
) {
    fun observe(projectId: String) = db.downloads().observe(projectId)
    fun count(projectId: String) = db.downloads().observeCount(projectId)
    suspend fun get(id: String) = db.downloads().get(id)
    suspend fun list(projectId: String) = db.downloads().list(projectId)

    fun dir(projectId: String): File = File(ctx.filesDir, "downloads/$projectId").apply { mkdirs() }

    /** Records a new download for a project and returns the history entry. */
    suspend fun record(projectId: String, requestedName: String?, mime: String, bytes: ByteArray, sourceUrl: String? = null): DownloadEntity =
        withContext(Dispatchers.IO) {
            val wanted = requestedName?.takeIf { it.isNotBlank() && !looksGenerated(it) } ?: defaultName(projectId)
            val name = uniqueName(projectId, Downloads.fileName(wanted, mime), null)
            val file = File(dir(projectId), name)
            file.writeBytes(bytes)
            val publicUri = if (exportToPublic) runCatching { Downloads.save(ctx, name, mime, bytes).toString() }.getOrNull() else null
            val d = DownloadEntity(
                id = "D-" + UUID.randomUUID().toString(),
                projectId = projectId, fileName = name, mimeType = mime, sizeBytes = bytes.size.toLong(),
                localPath = file.absolutePath, createdAt = System.currentTimeMillis(),
                sourceUrl = sourceUrl, publicUri = publicUri,
            )
            db.downloads().upsert(d)
            d
        }

    /**
     * Renames the actual stored file (and the public copy when the app owns it).
     * The extension is kept when the user leaves it out.
     */
    suspend fun rename(id: String, newName: String): DownloadEntity = withContext(Dispatchers.IO) {
        val d = db.downloads().get(id) ?: throw IllegalArgumentException("Download not found")
        val ext = d.fileName.substringAfterLast('.', "")
        var clean = newName.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
        require(clean.isNotBlank()) { "Name cannot be empty" }
        if (ext.isNotEmpty() && !clean.lowercase().endsWith(".${ext.lowercase()}")) clean = "$clean.$ext"
        if (clean == d.fileName) return@withContext d
        val target = uniqueName(d.projectId, clean, d.fileName)
        val src = File(d.localPath)
        val dst = File(src.parentFile, target)
        if (src.exists() && !src.renameTo(dst)) throw IllegalStateException("Could not rename file")
        d.publicUri?.let { u ->
            runCatching {
                val v = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, target) }
                ctx.contentResolver.update(Uri.parse(u), v, null, null)
            }
        }
        val updated = d.copy(fileName = target, localPath = dst.absolutePath)
        db.downloads().upsert(updated)
        updated
    }

    /** "Download again": puts a fresh copy into the public Downloads folder and returns its Uri. */
    suspend fun exportAgain(id: String): Uri = withContext(Dispatchers.IO) {
        val d = db.downloads().get(id) ?: throw IllegalArgumentException("Download not found")
        val f = File(d.localPath)
        if (!f.exists()) throw IllegalStateException("The stored file is missing")
        val uri = Downloads.save(ctx, d.fileName, d.mimeType, f.readBytes())
        db.downloads().upsert(d.copy(publicUri = uri.toString()))
        uri
    }

    /** Deletes the managed file, the app-owned public copy and the history entry. */
    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        val d = db.downloads().get(id) ?: return@withContext
        File(d.localPath).delete()
        d.publicUri?.let { u -> runCatching { ctx.contentResolver.delete(Uri.parse(u), null, null) } }
        db.downloads().delete(id)
    }

    /** Used when a project is removed from the app. */
    suspend fun clearProject(projectId: String) = withContext(Dispatchers.IO) {
        db.downloads().clearProject(projectId)
        File(ctx.filesDir, "downloads/$projectId").deleteRecursively()
    }

    fun fileFor(d: DownloadEntity) = File(d.localPath)

    /** "<Project name> 2026-12-15 14-30-05" when the dashboard gives no file name. */
    private suspend fun defaultName(projectId: String): String {
        val project = db.projects().get(projectId)?.name?.trim().orEmpty().ifEmpty { "Download" }
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH-mm-ss", java.util.Locale.US).format(java.util.Date())
        return "$project $stamp"
    }

    /** Names made from blob URLs (UUIDs) or the system's "downloadfile" are not useful to a person. */
    private fun looksGenerated(n: String): Boolean {
        val base = n.substringBeforeLast('.')
        return base.matches(Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")) ||
            base.equals("downloadfile", true) || base.equals("download", true)
    }

    private fun uniqueName(projectId: String, wanted: String, current: String?): String {
        val d = dir(projectId)
        if (wanted == current || !File(d, wanted).exists()) return wanted
        val base = wanted.substringBeforeLast('.', wanted)
        val ext = wanted.substringAfterLast('.', "").let { if (it.isEmpty() || it == wanted) "" else ".$it" }
        var i = 1
        while (true) {
            val n = "$base ($i)$ext"
            if (n == current || !File(d, n).exists()) return n
            i++
        }
    }
}
