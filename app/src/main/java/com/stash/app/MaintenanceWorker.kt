package com.stash.app

import android.content.Context
import androidx.work.*
import java.util.concurrent.TimeUnit

object MaintenanceScheduler {
    const val WORK_NAME = "stash-trash-maintenance"
    fun schedule(context: Context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<MaintenanceWorker>(24, TimeUnit.HOURS).build())
    }
}

class MaintenanceWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        (applicationContext as StashApplication).repository.autoCleanTrash()
        Result.success()
    } catch(_: Exception) { Result.retry() }
}
