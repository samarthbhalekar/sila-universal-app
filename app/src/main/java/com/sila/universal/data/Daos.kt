package com.sila.universal.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects")
    suspend fun all(): List<ProjectEntity>

    @Query("SELECT * FROM projects WHERE lastOpenedAt > 0 ORDER BY lastOpenedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int = 6): Flow<List<ProjectEntity>>

    @Query("UPDATE projects SET lastOpenedAt = :at, openCount = openCount + 1 WHERE id = :id")
    suspend fun markOpened(id: String, at: Long)

    @Query("SELECT * FROM projects WHERE id = :id")
    suspend fun get(id: String): ProjectEntity?

    @Query("SELECT * FROM projects WHERE id = :id")
    fun observe(id: String): Flow<ProjectEntity?>

    @Upsert
    suspend fun upsert(p: ProjectEntity)

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE projects SET lastSyncStatus = :status, lastSyncMessage = :msg WHERE id = :id")
    suspend fun setSyncStatus(id: String, status: String, msg: String?)

    @Query("UPDATE projects SET lastSyncAt = :at, changesCursor = :cursor WHERE id = :id")
    suspend fun setSyncCursor(id: String, at: Long, cursor: Long)
}

@Dao
interface SchemaDao {
    @Query("SELECT * FROM form_schemas WHERE projectId = :projectId ORDER BY label")
    fun observe(projectId: String): Flow<List<FormSchemaEntity>>

    @Query("SELECT * FROM form_schemas WHERE projectId = :projectId AND entity = :entity")
    suspend fun get(projectId: String, entity: String): FormSchemaEntity?

    @Query("SELECT MIN(fetchedAt) FROM form_schemas WHERE projectId = :projectId")
    suspend fun oldestFetch(projectId: String): Long?

    @Query("DELETE FROM form_schemas WHERE projectId = :projectId")
    suspend fun clear(projectId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<FormSchemaEntity>)
}

@Dao
interface RecordDao {
    @Query("SELECT * FROM records WHERE projectId = :projectId AND entity = :entity AND deleted = 0 ORDER BY updatedAt DESC")
    fun observe(projectId: String, entity: String): Flow<List<LocalRecordEntity>>

    @Query("SELECT * FROM records WHERE projectId = :projectId AND entity = :entity AND recordId = :recordId")
    suspend fun get(projectId: String, entity: String, recordId: String): LocalRecordEntity?

    @Upsert
    suspend fun upsert(r: LocalRecordEntity)

    @Query("DELETE FROM records WHERE projectId = :projectId AND entity = :entity AND recordId = :recordId")
    suspend fun delete(projectId: String, entity: String, recordId: String)

    @Query("DELETE FROM records WHERE projectId = :projectId")
    suspend fun clearProject(projectId: String)
}

@Dao
interface PendingOpDao {
    @Query("SELECT * FROM pending_ops WHERE projectId = :projectId AND status IN ('PENDING','FAILED','IN_FLIGHT') ORDER BY seq")
    suspend fun sendable(projectId: String): List<PendingOpEntity>

    @Query("SELECT * FROM pending_ops WHERE projectId = :projectId AND status != 'DONE' ORDER BY seq")
    suspend fun open(projectId: String): List<PendingOpEntity>

    @Query("SELECT * FROM pending_ops WHERE projectId = :projectId AND status != 'DONE' ORDER BY seq")
    fun observeOpen(projectId: String): Flow<List<PendingOpEntity>>

    @Query("SELECT * FROM pending_ops WHERE projectId = :projectId AND status = 'DONE' ORDER BY seq DESC LIMIT 30")
    fun observeRecentDone(projectId: String): Flow<List<PendingOpEntity>>

    @Query("UPDATE pending_ops SET status = 'PENDING', attempts = 0, lastError = NULL WHERE projectId = :projectId AND status = 'FAILED'")
    suspend fun retryAllFailed(projectId: String)

    @Query("SELECT COUNT(*) FROM pending_ops WHERE status != 'DONE'")
    fun observeAllOpenCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM pending_ops WHERE status = 'FAILED' OR status = 'CONFLICT'")
    fun observeAllProblemCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM pending_ops WHERE projectId = :projectId AND status != 'DONE'")
    fun observeOpenCount(projectId: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM pending_ops WHERE projectId = :projectId AND status != 'DONE'")
    suspend fun openCount(projectId: String): Int

    @Query("SELECT * FROM pending_ops WHERE projectId = :projectId AND entity = :entity AND recordId = :recordId AND status IN ('PENDING','FAILED') ORDER BY seq")
    suspend fun openForRecord(projectId: String, entity: String, recordId: String): List<PendingOpEntity>

    @Query("SELECT * FROM pending_ops WHERE seq = :seq")
    suspend fun get(seq: Long): PendingOpEntity?

    @Insert
    suspend fun insert(op: PendingOpEntity): Long

    @Update
    suspend fun update(op: PendingOpEntity)

    @Query("DELETE FROM pending_ops WHERE seq = :seq")
    suspend fun delete(seq: Long)

    @Query("DELETE FROM pending_ops WHERE status = 'DONE' AND createdAt < :before")
    suspend fun purgeDone(before: Long)

    @Query("DELETE FROM pending_ops WHERE projectId = :projectId")
    suspend fun clearProject(projectId: String)
}

@Dao
interface PhotoDao {
    @Query("SELECT * FROM photos WHERE projectId = :projectId AND recordId = :recordId")
    suspend fun forRecord(projectId: String, recordId: String): List<PhotoEntity>

    @Query("SELECT * FROM photos WHERE projectId = :projectId AND status != 'UPLOADED'")
    suspend fun pending(projectId: String): List<PhotoEntity>

    @Query("SELECT COUNT(*) FROM photos WHERE projectId = :projectId AND status != 'UPLOADED'")
    fun observePendingCount(projectId: String): Flow<Int>

    @Query("SELECT * FROM photos WHERE projectId = :projectId AND recordId = :recordId AND status != 'UPLOADED'")
    suspend fun pendingForRecord(projectId: String, recordId: String): List<PhotoEntity>

    @Query("SELECT * FROM photos WHERE photoId = :photoId")
    suspend fun get(photoId: String): PhotoEntity?

    @Query("SELECT * FROM photos WHERE projectId = :projectId")
    suspend fun allForProject(projectId: String): List<PhotoEntity>

    @Upsert
    suspend fun upsert(p: PhotoEntity)

    @Query("DELETE FROM photos WHERE photoId = :photoId")
    suspend fun delete(photoId: String)
}

@Dao
interface SyncLogDao {
    @Insert
    suspend fun insert(l: SyncLogEntity)

    @Query("SELECT * FROM sync_log WHERE projectId = :projectId ORDER BY id DESC LIMIT 200")
    fun observe(projectId: String): Flow<List<SyncLogEntity>>

    @Query("DELETE FROM sync_log WHERE at < :before")
    suspend fun purge(before: Long)

    @Query("DELETE FROM sync_log WHERE projectId = :projectId")
    suspend fun clearProject(projectId: String)
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads WHERE projectId = :projectId ORDER BY createdAt DESC")
    fun observe(projectId: String): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE projectId = :projectId ORDER BY createdAt DESC")
    suspend fun list(projectId: String): List<DownloadEntity>

    @Query("SELECT COUNT(*) FROM downloads WHERE projectId = :projectId")
    fun observeCount(projectId: String): Flow<Int>

    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun get(id: String): DownloadEntity?

    @Upsert
    suspend fun upsert(d: DownloadEntity)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM downloads WHERE projectId = :projectId")
    suspend fun clearProject(projectId: String)
}
