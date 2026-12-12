package com.sila.universal

import android.app.Application
import android.content.Context
import com.sila.universal.data.AppDatabase
import com.sila.universal.data.OfflineRepository
import com.sila.universal.data.ProjectRepository
import com.sila.universal.data.SecureStore
import com.sila.universal.net.ConnectivityMonitor
import com.sila.universal.net.SilaApiClient
import com.sila.universal.sync.SyncEngine
import com.sila.universal.sync.SyncWorker

/** Simple manual dependency container. */
class Graph(ctx: Context) {
    val db = AppDatabase.build(ctx)
    val secure = SecureStore(ctx)
    val api = SilaApiClient()
    val projects = ProjectRepository(db, secure, ctx)
    val offline = OfflineRepository(db, ctx)
    val syncEngine = SyncEngine(db, offline, api, secure)
    val connectivity = ConnectivityMonitor(ctx) { SyncWorker.enqueue(ctx) }
}

class SilaApp : Application() {
    lateinit var graph: Graph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = Graph(this)
        graph.connectivity.start()
        SyncWorker.schedulePeriodic(this)
        SyncWorker.enqueue(this) // resume anything left from a previous run
    }
}
