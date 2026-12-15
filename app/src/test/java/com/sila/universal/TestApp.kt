package com.sila.universal

import android.util.Log
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.sila.universal.data.AppDatabase
import com.sila.universal.data.InMemoryTokenStore
import com.sila.universal.ui.UiFlags

/** Robolectric application: in-memory database, fake sync server, test WorkManager. */
class TestApp : SilaApp() {
    val server = FakeServer()

    override fun createGraph(): Graph {
        UiFlags.animations = false
        runCatching {
            WorkManagerTestInitHelper.initializeTestWorkManager(
                this, Configuration.Builder().setMinimumLoggingLevel(Log.DEBUG).setExecutor(SynchronousExecutor()).build()
            )
        }
        return Graph(this, InMemoryTokenStore(), server, AppDatabase.build(this, null), exportDownloadsToPublic = false)
    }
}
