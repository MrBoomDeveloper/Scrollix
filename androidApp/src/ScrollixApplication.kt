package com.mrboomdev.scrollix

import android.app.Application
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.mrboomdev.scrollix.data.diagnostics.CrashReports
import com.mrboomdev.scrollix.data.diagnostics.installAndroidLogcatLogger
import com.mrboomdev.scrollix.data.max.MaxIntegration
import com.mrboomdev.scrollix.data.reddit.RedditIntegration
import com.mrboomdev.scrollix.data.storage.AndroidAppContext
import com.mrboomdev.scrollix.data.telegram.TelegramIntegration
import com.mrboomdev.scrollix.data.vk.VkIntegration
import java.util.concurrent.TimeUnit

class ScrollixApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AndroidAppContext.context = this

        installAndroidLogcatLogger()
        createNotificationChannels()
        TelegramIntegration.init()
        MaxIntegration.init()
        VkIntegration.init()
        RedditIntegration.init()
        CrashReports.install()
        ScrollixNotificationService.start(this)
        schedulePeriodicSync()
    }

    private fun schedulePeriodicSync() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val syncWork = PeriodicWorkRequestBuilder<ScrollixSyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setInitialDelay(15, TimeUnit.MINUTES)
            .build()

        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
            "scrollix_sync",
            ExistingPeriodicWorkPolicy.KEEP,
            syncWork
        )
    }
}
