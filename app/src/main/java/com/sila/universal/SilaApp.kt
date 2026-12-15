package com.sila.universal

import android.app.Application
import android.content.Context
import com.sila.universal.data.AppDatabase
import com.sila.universal.data.DownloadRepository
import com.sila.universal.data.OfflineRepository
import com.sila.universal.data.ProjectRepository
import com.sila.universal.data.SecureStore
import com.sila.universal.data.TokenStore
import com.sila.universal.net.ConnectivityMonitor
import com.sila.universal.net.SilaApi
import com.sila.universal.net.SilaApiClient
import com.sila.universal.sync.SyncEngine
import com.sila.universal.sync.SyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Simple manual dependency container. Tests can pass their own store / API / database. */
class Graph(
    private val ctx: Context,
    val secure: TokenStore,
    val api: SilaApi,
    val db: AppDatabase,
    exportDownloadsToPublic: Boolean = true,
) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val projects = ProjectRepository(db, secure, ctx)
    val offline = OfflineRepository(db, ctx)
    val downloads = DownloadRepository(db, ctx, exportDownloadsToPublic)
    val syncEngine = SyncEngine(db, offline, api, secure)
    val connectivity = ConnectivityMonitor(ctx) { syncNow() }

    private val _syncing = MutableStateFlow(false)
    /** true while an in-app sync pass is running (drives the live sync indicator). */
    val syncing: StateFlow<Boolean> = _syncing

    /**
     * Real-time sync: runs immediately inside the app when online, and also queues a
     * WorkManager job so the sync still happens if the app is closed or the phone restarts.
     */
    fun syncNow(projectId: String? = null) {
        SyncWorker.enqueue(ctx, projectId)
        if (!connectivity.currentlyOnline()) return
        appScope.launch {
            _syncing.value = true
            try {
                if (projectId != null) syncEngine.syncProject(projectId) else syncEngine.syncAll()
            } catch (_: Exception) {
                // errors are recorded per project in the sync log; WorkManager retries
            } finally {
                _syncing.value = false
            }
        }
    }
}

open class SilaApp : Application() {
    lateinit var graph: Graph
        private set

    protected open fun createGraph(): Graph =
        Graph(this, SecureStore(this), SilaApiClient(), AppDatabase.build(this))

    override fun onCreate() {
        super.onCreate()
        graph = createGraph()
        graph.connectivity.start()
        SyncWorker.schedulePeriodic(this)
        graph.syncNow() // resume anything left from a previous run
    }
}
