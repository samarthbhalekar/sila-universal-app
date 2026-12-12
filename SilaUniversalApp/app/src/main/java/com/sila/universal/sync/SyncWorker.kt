package com.sila.universal.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.sila.universal.SilaApp
import java.util.concurrent.TimeUnit

/** Background sync. WorkManager persists it across app restarts and reboots and only runs it with network. */
class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val graph = (applicationContext as SilaApp).graph
        val projectId = inputData.getString(KEY_PROJECT)
        val outcome = if (projectId != null) graph.syncEngine.syncProject(projectId) else graph.syncEngine.syncAll()
        return when (outcome) {
            SyncOutcome.RETRY -> if (runAttemptCount < 20) Result.retry() else Result.failure()
            else -> Result.success() // conflicts/failures are kept in the queue and shown in the UI
        }
    }

    companion object {
        const val KEY_PROJECT = "projectId"
        private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /** Queue a sync for one project (or all). Runs as soon as the network is available. */
        fun enqueue(context: Context, projectId: String? = null) {
            val req = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .apply { if (projectId != null) setInputData(workDataOf(KEY_PROJECT to projectId)) }
                .addTag("sila-sync")
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork("sila-sync-${projectId ?: "all"}", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
        }

        /** Safety net: periodic sync every 15 minutes (Android minimum). */
        fun schedulePeriodic(context: Context) {
            val req = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 60, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork("sila-sync-periodic", ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
