package com.sila.universal.sync

import android.util.Base64
import androidx.room.withTransaction
import com.sila.universal.data.AppDatabase
import com.sila.universal.data.OfflineRepository
import com.sila.universal.data.OpStatus
import com.sila.universal.data.OpType
import com.sila.universal.data.PHOTO_TOKEN_PREFIX
import com.sila.universal.data.PendingOpEntity
import com.sila.universal.data.PhotoStatus
import com.sila.universal.data.TokenStore
import com.sila.universal.data.SyncLogEntity
import com.sila.universal.data.SyncState
import com.sila.universal.net.ApiException
import com.sila.universal.net.SilaApi
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

enum class SyncOutcome { SUCCESS, RETRY, FAILURE, NOTHING }

/**
 * Push-then-pull synchronisation for one project.
 *  - Ops are sent one at a time in queue order, each with its unique txnId (server dedupes).
 *  - Photos for a record are uploaded to Drive before the record op that references them.
 *  - Version conflicts are parked as CONFLICT for the user; later ops on that record wait.
 *  - Retryable errors (network, 5xx, lock busy) stop the run and let WorkManager back off.
 */
class SyncEngine(
    private val db: AppDatabase,
    private val repo: OfflineRepository,
    private val api: SilaApi,
    private val secure: TokenStore,
) {
    private val locks = ConcurrentHashMap<String, Mutex>()

    suspend fun syncAll(): SyncOutcome {
        val results = db.projects().all().map { syncProject(it.id) }
        return when {
            SyncOutcome.RETRY in results -> SyncOutcome.RETRY
            SyncOutcome.FAILURE in results -> SyncOutcome.FAILURE
            SyncOutcome.SUCCESS in results -> SyncOutcome.SUCCESS
            else -> SyncOutcome.NOTHING
        }
    }

    suspend fun syncProject(projectId: String): SyncOutcome =
        locks.getOrPut(projectId) { Mutex() }.withLock { runSync(projectId) }

    private suspend fun runSync(projectId: String): SyncOutcome {
        val project = db.projects().get(projectId) ?: return SyncOutcome.NOTHING
        val token = secure.token(projectId)
        val device = secure.deviceId

        if (!project.offlineCapable) {
            // Online-only projects: re-check for the sync API at most every 6 hours (keeps 100+ projects cheap).
            val open0 = db.ops().openCount(projectId)
            if (open0 == 0 && System.currentTimeMillis() - project.lastSyncAt < 6 * 3600_000L) return SyncOutcome.NOTHING
            val ping = api.ping(project.execUrl)
            db.projects().setSyncCursor(projectId, System.currentTimeMillis(), project.changesCursor)
            if (!ping.offlineCapable) {
                val open = db.ops().openCount(projectId)
                if (open > 0) {
                    db.projects().setSyncStatus(projectId, SyncState.FAILED, ping.message)
                    log(projectId, "WARN", "Cannot sync: ${ping.message}")
                    return if (ping.reachable) SyncOutcome.FAILURE else SyncOutcome.RETRY
                }
                return SyncOutcome.NOTHING
            }
            db.projects().get(projectId)?.let { db.projects().upsert(it.copy(offlineCapable = true)) }
        }

        db.projects().setSyncStatus(projectId, SyncState.SYNCING, null)
        try {
            // 1. Schema + initial data (first time, or once a day)
            val schemaAge = System.currentTimeMillis() - (db.schemas().oldestFetch(projectId) ?: 0L)
            var cursor = project.changesCursor
            if (cursor == 0L || schemaAge > 24 * 3600_000L) {
                val init = api.call(project.execUrl, "getInitialData", JSONObject(), token, device)
                repo.cacheSchemas(projectId, init.optJSONArray("entities") ?: JSONArray())
                applyRecordMap(projectId, init.optJSONObject("records"))
                if (cursor == 0L) cursor = init.optLong("serverTime")
            }

            // 2. Push queue
            val pushed = pushQueue(projectId, project.execUrl, token, device)

            // 3. Pull changes made by other users / the web app
            val changes = api.call(project.execUrl, "getChanges", JSONObject().put("since", cursor), token, device)
            applyRecordMap(projectId, changes.optJSONObject("records"))
            val newCursor = changes.optLong("serverTime", cursor)
            db.projects().setSyncCursor(projectId, System.currentTimeMillis(), newCursor)

            db.ops().purgeDone(System.currentTimeMillis() - 7 * 24 * 3600_000L)
            db.logs().purge(System.currentTimeMillis() - 30 * 24 * 3600_000L)

            val conflicts = db.ops().open(projectId).count { it.status == OpStatus.CONFLICT || it.status == OpStatus.FAILED }
            return if (conflicts > 0) {
                val msg = "$conflicts item(s) need attention"
                db.projects().setSyncStatus(projectId, SyncState.FAILED, msg)
                log(projectId, "WARN", "Sync finished: $pushed sent, $msg")
                SyncOutcome.FAILURE
            } else {
                db.projects().setSyncStatus(projectId, SyncState.SYNCED, "Synced")
                log(projectId, "INFO", "Sync finished: $pushed sent")
                SyncOutcome.SUCCESS
            }
        } catch (e: ApiException) {
            db.projects().setSyncStatus(projectId, SyncState.FAILED, e.message)
            log(projectId, "ERROR", "Sync stopped: ${e.message}")
            return if (e.retryable) SyncOutcome.RETRY else SyncOutcome.FAILURE
        }
    }

    private suspend fun applyRecordMap(projectId: String, map: JSONObject?) {
        map ?: return
        map.keys().forEach { entity -> repo.applyServerRecords(projectId, entity, map.optJSONArray(entity) ?: JSONArray()) }
    }

    /** @return number of ops acknowledged. Throws ApiException on retryable failures. */
    private suspend fun pushQueue(projectId: String, url: String, token: String?, device: String): Int {
        var sent = 0
        val blocked = mutableSetOf<String>()
        for (snapshot in db.ops().open(projectId)) {
            val key = snapshot.entity + "/" + snapshot.recordId
            if (snapshot.status == OpStatus.CONFLICT || (snapshot.status == OpStatus.FAILED && snapshot.attempts >= MAX_ATTEMPTS)) {
                blocked += key; continue
            }
            if (key in blocked) continue
            val op = db.ops().get(snapshot.seq) ?: continue

            uploadPhotos(projectId, op, url, token, device)
            val data = replacePhotoTokens(JSONObject(op.dataJson))
            val base = if (op.baseVersion == -1L)
                db.records().get(projectId, op.entity, op.recordId)?.version ?: 0L
            else op.baseVersion

            db.ops().update(op.copy(status = OpStatus.IN_FLIGHT, attempts = op.attempts + 1))
            val req = JSONObject()
                .put("txnId", op.txnId).put("op", op.op).put("entity", op.entity)
                .put("recordId", op.recordId).put("baseVersion", base).put("force", op.force)
                .put("data", data).put("clientTime", op.createdAt)
            val res = try {
                api.call(url, "syncPendingRecords", JSONObject().put("ops", JSONArray().put(req)), token, device)
                    .getJSONArray("results").getJSONObject(0)
            } catch (e: ApiException) {
                db.ops().update(op.copy(status = if (e.retryable) OpStatus.PENDING else OpStatus.FAILED,
                    attempts = op.attempts + 1, lastError = e.message))
                if (e.retryable) throw e
                blocked += key; continue
            }
            handleResult(projectId, op.copy(attempts = op.attempts + 1), res, blocked, key)
            if (res.optString("status") in setOf("applied", "duplicate")) sent++
        }
        return sent
    }

    private suspend fun handleResult(projectId: String, op: PendingOpEntity, res: JSONObject, blocked: MutableSet<String>, key: String) {
        when (res.optString("status")) {
            "applied", "duplicate" -> db.withTransaction {
                db.ops().update(op.copy(status = OpStatus.DONE, lastError = null))
                val stillOpen = db.ops().openForRecord(projectId, op.entity, op.recordId).isNotEmpty()
                if (op.op == OpType.DELETE) {
                    db.records().delete(projectId, op.entity, op.recordId)
                } else {
                    val local = db.records().get(projectId, op.entity, op.recordId)
                    val server = res.optJSONObject("record")
                    if (local != null) db.records().upsert(
                        local.copy(
                            version = res.optLong("version", local.version),
                            dataJson = if (!stillOpen && server != null) (server.optJSONObject("data") ?: JSONObject()).toString() else local.dataJson,
                            hasPendingChanges = stillOpen,
                        )
                    )
                }
                db.logs().insert(SyncLogEntity(projectId = projectId, at = System.currentTimeMillis(), level = "INFO",
                    message = "${op.op} ${op.entity}/${op.recordId} → ${res.optString("status")} (${op.txnId})"))
            }
            "conflict" -> {
                db.ops().update(op.copy(status = OpStatus.CONFLICT, conflictServerJson = res.optJSONObject("record")?.toString(),
                    lastError = res.optString("message", "Record was changed on the server")))
                blocked += key
                log(projectId, "WARN", "Conflict on ${op.entity}/${op.recordId}; waiting for user decision")
            }
            else -> {
                db.ops().update(op.copy(status = OpStatus.FAILED, lastError = res.optString("message", "Rejected by server")))
                blocked += key
                log(projectId, "ERROR", "${op.op} ${op.entity}/${op.recordId} failed: ${res.optString("message")}")
            }
        }
    }

    private suspend fun uploadPhotos(projectId: String, op: PendingOpEntity, url: String, token: String?, device: String) {
        for (photo in db.photos().pendingForRecord(projectId, op.recordId)) {
            val file = File(photo.localPath)
            if (!file.exists()) {
                db.photos().upsert(photo.copy(status = PhotoStatus.FAILED, lastError = "File missing")); continue
            }
            val payload = JSONObject()
                .put("txnId", photo.photoId).put("entity", photo.entity).put("recordId", photo.recordId)
                .put("field", photo.field).put("mimeType", photo.mimeType)
                .put("fileName", "${photo.recordId}_${photo.field}_${photo.photoId.takeLast(8)}.jpg")
                .put("base64", Base64.encodeToString(file.readBytes(), Base64.NO_WRAP))
            try {
                val res = api.call(url, "uploadPhoto", payload, token, device)
                db.photos().upsert(photo.copy(status = PhotoStatus.UPLOADED, remoteUrl = res.optString("url"),
                    remoteFileId = res.optString("fileId"), attempts = photo.attempts + 1, lastError = null))
                file.delete() // Drive now holds the photo
                log(projectId, "INFO", "Photo uploaded for ${photo.entity}/${photo.recordId}")
            } catch (e: ApiException) {
                db.photos().upsert(photo.copy(status = if (e.retryable) PhotoStatus.PENDING else PhotoStatus.FAILED,
                    attempts = photo.attempts + 1, lastError = e.message))
                throw e // the record must not be sent without its photos
            }
        }
    }

    /** Replaces "sila-photo:<id>" tokens (comma separated allowed) with Drive URLs. */
    private suspend fun replacePhotoTokens(data: JSONObject): JSONObject {
        val keys = data.keys().asSequence().toList()
        for (k in keys) {
            val v = data.opt(k) as? String ?: continue
            if (!v.contains(PHOTO_TOKEN_PREFIX)) continue
            val parts = v.split(",").map { part ->
                val t = part.trim()
                if (t.startsWith(PHOTO_TOKEN_PREFIX)) {
                    db.photos().get(t.removePrefix(PHOTO_TOKEN_PREFIX))?.remoteUrl ?: t
                } else t
            }
            data.put(k, parts.joinToString(","))
        }
        return data
    }

    private suspend fun log(projectId: String, level: String, msg: String) =
        db.logs().insert(SyncLogEntity(projectId = projectId, at = System.currentTimeMillis(), level = level, message = msg))

    companion object { const val MAX_ATTEMPTS = 8 }
}
