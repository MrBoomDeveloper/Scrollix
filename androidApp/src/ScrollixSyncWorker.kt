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

            // One more start trigger outside the user's control. Android 12+
            // rejects it until the app is exempt from battery optimization, and
            // the worker itself runs again in 15 minutes, so a rejection gets a
            // notification instead of a retry that cannot change the answer.
            val started = ScrollixNotificationService.start(
                context = applicationContext,
                scheduleFallback = false
            )

            if (!started && !ScrollixNotificationService.isRunning) {
                ScrollixNotificationService.showRestartHelp(applicationContext)
            }

            Result.success()
        } catch (exception: Exception) {
            Log.w("ScrollixSyncWorker", "Failed to sync: ${exception.message}")
            Result.retry()
        }
    }
}
