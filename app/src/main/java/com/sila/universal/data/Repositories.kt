package com.sila.universal.data

import android.content.Context
import androidx.room.withTransaction
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Prefix used inside record data for a photo that is still stored on the device. */
const val PHOTO_TOKEN_PREFIX = "sila-photo:"

class ProjectRepository(private val db: AppDatabase, private val secure: TokenStore, private val ctx: Context) {
    val projects = db.projects().observeAll()
    val recent = db.projects().observeRecent()

    suspend fun markOpened(id: String) = db.projects().markOpened(id, System.currentTimeMillis())

    fun observe(id: String) = db.projects().observe(id)
    suspend fun get(id: String) = db.projects().get(id)

    suspend fun save(
        id: String?, name: String, url: String,
        description: String = "", icon: String = "dashboard", color: Int = 0,
    ): ProjectEntity {
        val now = System.currentTimeMillis()
        val existing = id?.let { db.projects().get(it) }
        val urlChanged = existing != null && existing.execUrl != url.trim()
        val p = existing?.copy(
            name = name.trim(), execUrl = url.trim(), updatedAt = now,
            description = description.trim(), icon = icon, color = color,
            // a different script must be re-checked for the sync API and re-read from scratch
            offlineCapable = if (urlChanged) false else existing.offlineCapable,
            changesCursor = if (urlChanged) 0 else existing.changesCursor,
            lastSyncAt = if (urlChanged) 0 else existing.lastSyncAt,
        ) ?: ProjectEntity(
                id = UUID.randomUUID().toString(),
                name = name.trim(),
                execUrl = url.trim(),
                createdAt = now,
                updatedAt = now,
                description = description.trim(),
                icon = icon,
                color = color,
            )
        db.projects().upsert(p)
        return p
    }

    suspend fun setOfflineCapable(id: String, capable: Boolean) {
        db.projects().get(id)?.let { db.projects().upsert(it.copy(offlineCapable = capable)) }
    }

    /**
     * Removes the project from this launcher only. Google Sheets, Drive folders and the
     * Apps Script project itself are never touched. Callers must warn about pending data first.
     */
    suspend fun remove(id: String) {
        val photos = db.photos().allForProject(id)
        db.withTransaction {
            db.ops().clearProject(id)
            db.records().clearProject(id)
            db.schemas().clear(id)
            db.logs().clearProject(id)
            photos.forEach { db.photos().delete(it.photoId) }
            db.downloads().clearProject(id)
            db.projects().delete(id)
        }
        File(ctx.filesDir, "downloads/$id").deleteRecursively()
        photos.forEach { File(it.localPath).delete() }
        File(ctx.filesDir, "photos/$id").deleteRecursively()
        secure.clearSession(id)
    }

    suspend fun openCount(id: String) = db.ops().openCount(id)
}

/** Offline-first record store. Every call is scoped by projectId so projects never mix. */
class OfflineRepository(private val db: AppDatabase, private val ctx: Context) {

    fun schemas(projectId: String) = db.schemas().observe(projectId)
    suspend fun schema(projectId: String, entity: String) = db.schemas().get(projectId, entity)
    fun records(projectId: String, entity: String) = db.records().observe(projectId, entity)
    suspend fun record(projectId: String, entity: String, id: String) = db.records().get(projectId, entity, id)
    fun openOps(projectId: String) = db.ops().observeOpen(projectId)
    fun recentSynced(projectId: String) = db.ops().observeRecentDone(projectId)
    fun allOpenCount() = db.ops().observeAllOpenCount()
    fun allProblemCount() = db.ops().observeAllProblemCount()
    suspend fun retryAllFailed(projectId: String) = db.ops().retryAllFailed(projectId)
    fun openOpCount(projectId: String) = db.ops().observeOpenCount(projectId)
    fun pendingPhotoCount(projectId: String) = db.photos().observePendingCount(projectId)
    fun logs(projectId: String) = db.logs().observe(projectId)

    fun newTxnId(): String = "T-" + UUID.randomUUID().toString()

    fun photoDir(projectId: String): File = File(ctx.filesDir, "photos/$projectId").apply { mkdirs() }

    /** Registers a photo file (already written under photoDir) against a record field. Returns the token to put in the data. */
    suspend fun attachPhoto(projectId: String, entity: String, recordId: String, field: String, file: File): String {
        val id = "P-" + UUID.randomUUID().toString()
        db.photos().upsert(
            PhotoEntity(
                photoId = id, projectId = projectId, entity = entity, recordId = recordId,
                field = field, localPath = file.absolutePath, mimeType = "image/jpeg",
                createdAt = System.currentTimeMillis(),
            )
        )
        return PHOTO_TOKEN_PREFIX + id
    }

    /**
     * Create (recordId == null) or update a record offline. Returns the record id.
     * Pending ops for the same record are coalesced only when they have never been sent,
     * so an op whose acknowledgement may have been lost is never rewritten.
     */
    suspend fun save(projectId: String, entity: String, recordId: String?, data: JSONObject): String =
        db.withTransaction {
            val now = System.currentTimeMillis()
            val id = recordId ?: ("R-" + UUID.randomUUID().toString())
            val local = db.records().get(projectId, entity, id)
            val open = db.ops().openForRecord(projectId, entity, id)
            val unsent = open.lastOrNull()?.takeIf { it.attempts == 0 && it.op != OpType.DELETE }

            val merged = JSONObject(local?.dataJson ?: "{}").apply {
                data.keys().forEach { k -> put(k, data.get(k)) }
            }

            when {
                unsent != null -> db.ops().update(
                    unsent.copy(dataJson = merged.toString(), status = OpStatus.PENDING, lastError = null)
                )
                local == null -> db.ops().insert(
                    PendingOpEntity(
                        txnId = newTxnId(), projectId = projectId, entity = entity, recordId = id,
                        op = OpType.CREATE, dataJson = merged.toString(), baseVersion = 0, createdAt = now,
                    )
                )
                else -> db.ops().insert(
                    PendingOpEntity(
                        txnId = newTxnId(), projectId = projectId, entity = entity, recordId = id,
                        op = OpType.UPDATE, dataJson = merged.toString(),
                        // -1 = "chained": resolve against the version acknowledged for the previous op.
                        baseVersion = if (open.isNotEmpty() || local.version == 0L) -1 else local.version,
                        createdAt = now,
                    )
                )
            }
            db.records().upsert(
                LocalRecordEntity(
                    projectId = projectId, entity = entity, recordId = id, dataJson = merged.toString(),
                    version = local?.version ?: 0, updatedAt = now, hasPendingChanges = true,
                )
            )
            id
        }

    /** Makes sure an existing server record edited from the web page is queued as an UPDATE, not a CREATE. */
    suspend fun seedIfMissing(projectId: String, entity: String, recordId: String, version: Long) {
        if (db.records().get(projectId, entity, recordId) == null) db.records().upsert(
            LocalRecordEntity(projectId, entity, recordId, "{}", version, System.currentTimeMillis())
        )
    }

    /** Pending (soft) delete. A record that never reached the server is simply discarded. */
    suspend fun delete(projectId: String, entity: String, recordId: String) {
        val discardFiles = mutableListOf<String>()
        db.withTransaction {
            val local = db.records().get(projectId, entity, recordId) ?: return@withTransaction
            val open = db.ops().openForRecord(projectId, entity, recordId)
            val neverSent = local.version == 0L && open.isNotEmpty() &&
                open.all { it.attempts == 0 } && open.first().op == OpType.CREATE
            if (neverSent) {
                open.forEach { db.ops().delete(it.seq) }
                db.photos().forRecord(projectId, recordId).forEach {
                    discardFiles += it.localPath; db.photos().delete(it.photoId)
                }
                db.records().delete(projectId, entity, recordId)
            } else {
                db.ops().insert(
                    PendingOpEntity(
                        txnId = newTxnId(), projectId = projectId, entity = entity, recordId = recordId,
                        op = OpType.DELETE, dataJson = "{}",
                        baseVersion = if (open.isNotEmpty() || local.version == 0L) -1 else local.version,
                        createdAt = System.currentTimeMillis(),
                    )
                )
                db.records().upsert(local.copy(deleted = true, hasPendingChanges = true, updatedAt = System.currentTimeMillis()))
            }
        }
        discardFiles.forEach { File(it).delete() }
    }

    /** Conflict resolution chosen by the user. */
    suspend fun resolveConflict(seq: Long, keepServer: Boolean) = db.withTransaction {
        val op = db.ops().get(seq) ?: return@withTransaction
        if (keepServer) {
            val server = op.conflictServerJson?.let { JSONObject(it) }
            db.ops().update(op.copy(status = OpStatus.DONE, lastError = "Discarded: kept server copy"))
            if (server != null) {
                db.records().upsert(
                    LocalRecordEntity(
                        projectId = op.projectId, entity = op.entity, recordId = op.recordId,
                        dataJson = server.optJSONObject("data")?.toString() ?: "{}",
                        version = server.optLong("version"), updatedAt = server.optLong("updatedAt"),
                        deleted = server.optBoolean("deleted"), hasPendingChanges = false,
                    )
                )
            }
        } else {
            db.ops().update(op.copy(status = OpStatus.PENDING, force = true, lastError = null))
        }
    }

    suspend fun retryFailed(seq: Long) {
        db.ops().get(seq)?.let { db.ops().update(it.copy(status = OpStatus.PENDING, attempts = 0, lastError = null)) }
    }

    suspend fun cacheSchemas(projectId: String, entities: JSONArray) = db.withTransaction {
        val now = System.currentTimeMillis()
        db.schemas().clear(projectId)
        val list = (0 until entities.length()).map { i ->
            val e = entities.getJSONObject(i)
            FormSchemaEntity(
                projectId = projectId,
                entity = e.getString("name"),
                label = e.optString("label", e.getString("name")),
                fieldsJson = (e.optJSONArray("fields") ?: JSONArray()).toString(),
                fetchedAt = now,
            )
        }
        db.schemas().insertAll(list)
    }

    /** Applies server records; local records with unsynced edits are left alone (no silent overwrite either way). */
    suspend fun applyServerRecords(projectId: String, entity: String, rows: JSONArray) = db.withTransaction {
        for (i in 0 until rows.length()) {
            val r = rows.getJSONObject(i)
            val id = r.optString("id")
            if (id.isEmpty()) continue
            val local = db.records().get(projectId, entity, id)
            if (local?.hasPendingChanges == true) continue
            if (r.optBoolean("deleted")) {
                db.records().delete(projectId, entity, id); continue
            }
            db.records().upsert(
                LocalRecordEntity(
                    projectId = projectId, entity = entity, recordId = id,
                    dataJson = (r.optJSONObject("data") ?: JSONObject()).toString(),
                    version = r.optLong("version"), updatedAt = r.optLong("updatedAt"),
                )
            )
        }
    }
}
