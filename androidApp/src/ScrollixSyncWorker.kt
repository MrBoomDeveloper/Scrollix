package com.mrboomdev.scrollix

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.mrboomdev.scrollix.data.api.ApiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Periodic worker that ensures TDLib connection and notification service stay alive.
 * Runs every 15 minutes to reconnect if the foreground service was killed by the system.
 */
class ScrollixSyncWorker(
    context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            ApiManager.init()
            // A worker cannot start a foreground service on every Android
            // version either; asking it to enqueue another fallback here would
            // loop through WorkManager, so the start stays best-effort.
            val started = ScrollixNotificationService.start(
                context = applicationContext,
                scheduleFallback = false
            )

            if (started) Result.success() else Result.retry()
        } catch (exception: Exception) {
            Log.w("ScrollixSyncWorker", "Failed to sync: ${exception.message}")
            Result.retry()
        }
    }
}
