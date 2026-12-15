package com.sila.universal.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** One saved Apps Script Web App. Nothing Google-side (Sheet/Folder IDs) is stored here. */
@Entity(tableName = "projects", indices = [Index(value = ["execUrl"])])
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val execUrl: String,
    val createdAt: Long,
    val updatedAt: Long,
    /** true once the script answered the SILA ping (offline adapter installed). */
    val offlineCapable: Boolean = false,
    val lastSyncAt: Long = 0,
    /** Server time cursor used by getChanges(). */
    val changesCursor: Long = 0,
    val lastSyncStatus: String = SyncState.IDLE,
    val lastSyncMessage: String? = null,
    @ColumnInfo(defaultValue = "") val description: String = "",
    @ColumnInfo(defaultValue = "dashboard") val icon: String = "dashboard",
    @ColumnInfo(defaultValue = "0") val color: Int = 0,
    @ColumnInfo(defaultValue = "0") val lastOpenedAt: Long = 0,
    @ColumnInfo(defaultValue = "0") val openCount: Int = 0,
)

object SyncState {
    const val IDLE = "IDLE"
    const val SYNCING = "SYNCING"
    const val SYNCED = "SYNCED"
    const val FAILED = "FAILED"
}

/** Form / entity definition fetched from the project's getInitialData() and cached for offline use. */
@Entity(tableName = "form_schemas", primaryKeys = ["projectId", "entity"])
data class FormSchemaEntity(
    val projectId: String,
    val entity: String,
    val label: String,
    /** JSON array of field definitions: [{name,label,type,required,options}] */
    val fieldsJson: String,
    val fetchedAt: Long,
)

/** Locally cached copy of a server record (or a record created offline). Project-scoped. */
@Entity(
    tableName = "records",
    primaryKeys = ["projectId", "entity", "recordId"],
    indices = [Index(value = ["projectId", "entity"])]
)
data class LocalRecordEntity(
    val projectId: String,
    val entity: String,
    val recordId: String,
    val dataJson: String,
    /** Server version this local copy is based on; 0 = never on server. */
    val version: Long,
    val updatedAt: Long,
    val deleted: Boolean = false,
    val hasPendingChanges: Boolean = false,
)

object OpType {
    const val CREATE = "create"
    const val UPDATE = "update"
    const val DELETE = "delete"
}

object OpStatus {
    const val PENDING = "PENDING"
    const val IN_FLIGHT = "IN_FLIGHT"
    const val DONE = "DONE"
    const val FAILED = "FAILED"
    const val CONFLICT = "CONFLICT"
}

/** Queue of create/update/delete operations waiting for server acknowledgement. */
@Entity(
    tableName = "pending_ops",
    indices = [Index(value = ["projectId", "status"]), Index(value = ["txnId"], unique = true)]
)
data class PendingOpEntity(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    /** Globally unique transaction id; the server uses it for duplicate prevention. */
    val txnId: String,
    val projectId: String,
    val entity: String,
    val recordId: String,
    val op: String,
    val dataJson: String,
    val baseVersion: Long,
    val createdAt: Long,
    val status: String = OpStatus.PENDING,
    val attempts: Int = 0,
    val lastError: String? = null,
    /** Server copy returned on conflict, so the user can compare. */
    val conflictServerJson: String? = null,
    /** When true the user explicitly chose to overwrite the server copy. */
    val force: Boolean = false,
)

object PhotoStatus {
    const val PENDING = "PENDING"
    const val UPLOADED = "UPLOADED"
    const val FAILED = "FAILED"
}

/** Photo captured offline, stored in app-private storage until uploaded to Drive. */
@Entity(tableName = "photos", indices = [Index(value = ["projectId", "status"]), Index(value = ["recordId"])])
data class PhotoEntity(
    @PrimaryKey val photoId: String,
    val projectId: String,
    val entity: String,
    val recordId: String,
    val field: String,
    val localPath: String,
    val mimeType: String,
    val createdAt: Long,
    val status: String = PhotoStatus.PENDING,
    val remoteUrl: String? = null,
    val remoteFileId: String? = null,
    val attempts: Int = 0,
    val lastError: String? = null,
)

@Entity(tableName = "sync_log", indices = [Index(value = ["projectId"])])
data class SyncLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: String,
    val at: Long,
    val level: String,
    val message: String,
)

/** A file downloaded from a project's dashboard, kept in app-managed storage (per project). */
@Entity(tableName = "downloads", indices = [Index(value = ["projectId"])])
data class DownloadEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    /** Current file name (renaming changes the real stored file, not just this label). */
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    /** Absolute path of the managed copy: files/downloads/<projectId>/<fileName> */
    val localPath: String,
    val createdAt: Long,
    val sourceUrl: String? = null,
    /** Copy exported to the phone's public Downloads folder (MediaStore Uri), if any. */
    val publicUri: String? = null,
)
