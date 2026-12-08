package com.mrboomdev.scrollix

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.outbox.OutboxManager
import com.mrboomdev.scrollix.setBackgroundServiceRunning
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

private const val ServiceChannelId = "background_connection"
private const val ServiceChannelName = "Background connection"
internal const val ServiceNotificationId = 0x5C001
private const val RestartWorkName = "scrollix_notification_service_restart"
private const val ServiceLogTag = "ScrollixService"

/**
 * Keeps the signed-in sessions, their notification listeners and the outgoing
 * file queue alive while the UI is not on screen. Android may still stop the
 * process under memory pressure, so the service is sticky and boot/reboot
 * receivers start it again.
 *
 * The upload progress is a second, short-lived notification on the uploads
 * channel. The service itself never stops when the queue drains: it is the
 * persistent connection notification, not an upload anchor.
 */
class ScrollixNotificationService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var uploadNotificationVisible = false

    override fun onCreate() {
        super.onCreate()
        promoteToForeground()
        isRunning = true
        setBackgroundServiceRunning(true)

        // Whatever woke this process (the app, a boot receiver, the restart
        // alarm or the periodic worker), keep the next restart armed.
        NotificationServiceWatchdog.schedule(this)
        ApiManager.init()
        createUploadChannel(this)

        // Diagnostics used to say nothing about the background process, so a
        // service running without a live session looked exactly like a healthy
        // one. These two lines make a restart visible in the log.
        Log.i(ServiceLogTag, "Background connection service started")

        scope.launch {
            OutboxManager.uploadSummary.collect { summary ->
                updateUploadNotification(
                    files = summary.files,
                    fraction = summary.progress,
                    active = summary.active
                )
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        promoteToForeground()
        isRunning = true
        ApiManager.init()
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // The swipe is the last moment the app may still start its own
        // foreground service. Ask for it again right away; the alarm below is
        // the fallback for when that allowance is already gone or an OEM kills
        // the process a few seconds later.
        start(this, scheduleFallback = false)
        NotificationServiceWatchdog.scheduleAfterTaskRemoved(this)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        isRunning = false
        setBackgroundServiceRunning(false)
        cancelUploadNotification()
        Log.i(ServiceLogTag, "Background connection service stopped")

        // A graceful stop still needs a way back. A force-stop skips onDestroy
        // and cancels the alarm, which no app can work around.
        NotificationServiceWatchdog.schedule(this)
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun promoteToForeground() {
        createServiceChannel(this)

        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                ServiceNotificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING
            )
        } else {
            startForeground(ServiceNotificationId, notification)
        }
    }

    private fun updateUploadNotification(files: Int, fraction: Float?, active: Boolean) {
        val manager = getSystemService(NotificationManager::class.java) ?: return

        if (!active) {
            cancelUploadNotification()
            return
        }

        uploadNotificationVisible = true
        manager.notify(
            UploadNotificationId,
            uploadProgressNotification(
                context = this,
                files = files,
                fraction = fraction
            )
        )
    }

    private fun cancelUploadNotification() {
        if (!uploadNotificationVisible) return
        uploadNotificationVisible = false
        getSystemService(NotificationManager::class.java)
            ?.cancel(UploadNotificationId)
    }

    private fun buildNotification(): Notification {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
            ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP) }

        val contentIntent = launchIntent?.let { intent ->
            PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        return Notification.Builder(this, ServiceChannelId)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle("Scrollix")
            .setContentText("Keeping chats connected for notifications")
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .apply { contentIntent?.let(::setContentIntent) }
            .build()
    }

    companion object {
        /** Whether the service is alive in this process right now. */
        @Volatile
        var isRunning = false
            private set

        /**
         * Starts the connection service. A rejected start (Android 12+ throws
         * ForegroundServiceStartNotAllowedException, which is an
         * IllegalStateException, or a SecurityException for a missing
         * permission) falls back to an expedited worker, so the service is not
         * simply lost with the task.
         *
         * @return whether the foreground service accepted the request.
         */
        fun start(context: Context, scheduleFallback: Boolean = true): Boolean {
            return runCatching {
                context.startForegroundService(
                    Intent(context, ScrollixNotificationService::class.java)
                )

                true
            }.getOrElse { error ->
                Log.w(ServiceLogTag, "Could not start the notification service", error)

                if (scheduleFallback) {
                    scheduleExpeditedRestart(context)
                }

                false
            }
        }

        /**
         * Shows the same notification slot the service would own, telling the
         * user the connection is down. Tapping it opens the app, where a start
         * is allowed again; a start of the service replaces this notification
         * because both use [ServiceNotificationId].
         */
        fun showRestartHelp(context: Context) {
            createServiceChannel(context)

            val launchIntent = context.packageManager
                .getLaunchIntentForPackage(context.packageName)
                ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP) }

            val contentIntent = launchIntent?.let { intent ->
                PendingIntent.getActivity(
                    context,
                    0,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }

            val text = "Tap to reconnect. Allow unrestricted battery use so " +
                "Android lets Scrollix restart on its own."

            val notification = Notification.Builder(context, ServiceChannelId)
                .setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle("Scrollix is not connected")
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_ERROR)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .apply { contentIntent?.let(::setContentIntent) }
                .build()

            runCatching {
                context.getSystemService(NotificationManager::class.java)
                    ?.notify(ServiceNotificationId, notification)
            }.onFailure { error ->
                Log.w(ServiceLogTag, "Could not post the restart notification", error)
            }
        }

        private fun scheduleExpeditedRestart(context: Context) {
            runCatching {
                val request = OneTimeWorkRequestBuilder<ScrollixSyncWorker>()
                    // WorkManager may downgrade an expedited request when the
                    // device quota is exhausted; it must still run eventually.
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .build()

                WorkManager.getInstance(context).enqueueUniqueWork(
                    RestartWorkName,
                    ExistingWorkPolicy.REPLACE,
                    request
                )
            }.onFailure { error ->
                Log.w(ServiceLogTag, "Could not enqueue the service restart worker", error)
            }
        }
    }
}

/**
 * Restarts the service on the broadcasts that Android still allows to launch a
 * foreground service from the background, and re-arms the restart alarm.
 */
class NotificationServiceBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_LOCALE_CHANGED,
            "android.intent.action.QUICKBOOT_POWERON" -> {
                ScrollixNotificationService.start(context)
                NotificationServiceWatchdog.schedule(context)
            }
        }
    }
}

/** Creates the channel of the ongoing connection notification. */
internal fun createServiceChannel(context: Context) {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    if (manager.getNotificationChannel(ServiceChannelId) != null) return

    val channel = NotificationChannel(
        ServiceChannelId,
        ServiceChannelName,
        NotificationManager.IMPORTANCE_LOW
    ).apply {
        description = "Keeps Scrollix connected for message notifications"
        setShowBadge(false)
    }

    manager.createNotificationChannel(channel)
}
