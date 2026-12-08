package com.mrboomdev.scrollix

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.mrboomdev.scrollix.setBackgroundWatchdogScheduled

/** Broadcast that asks the watchdog to check the service again. */
internal const val WatchdogAction = "com.mrboomdev.scrollix.notifications.WATCHDOG"

/** How long one watchdog round waits before checking the service again. */
private const val WatchdogIntervalMillis = 15 * 60_000L

/**
 * The swipe must not wait for the next round: an OEM can kill the process a
 * few seconds after the task leaves recents.
 */
private const val WatchdogAfterTaskRemovedMillis = 20_000L

private const val WatchdogRequestCode = 0x5C0F1
private const val WatchdogLogTag = "ScrollixWatchdog"

/**
 * Restart alarm that outlives the process. The service is sticky, but a swipe
 * on an aggressive OEM build kills the whole process, so nothing is left to
 * answer `START_STICKY`; an alarm wakes the app again and asks for the service
 * a second time.
 *
 * Android 12+ rejects a foreground service started from the background unless
 * the app is exempt from battery optimization, which is exactly what the
 * Notifications settings ask for. Without the exemption every round would be
 * rejected, so the chain stops and leaves one notification that reopens the
 * app instead of draining the battery with alarms that cannot work.
 */
internal object NotificationServiceWatchdog {
    fun schedule(context: Context, delayMillis: Long = WatchdogIntervalMillis) {
        val alarmManager = context.getSystemService(AlarmManager::class.java)

        if (alarmManager == null) {
            setBackgroundWatchdogScheduled(false)
            return
        }

        runCatching {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + delayMillis,
                pendingIntent(context)
            )

            setBackgroundWatchdogScheduled(true)
        }.onFailure { error ->
            Log.w(WatchdogLogTag, "Could not schedule the restart alarm", error)
            setBackgroundWatchdogScheduled(false)
        }
    }

    /** Arms the first check a few seconds after the task left recents. */
    fun scheduleAfterTaskRemoved(context: Context) {
        schedule(context, WatchdogAfterTaskRemovedMillis)
    }

    fun cancel(context: Context) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        alarmManager.cancel(pendingIntent(context))
        setBackgroundWatchdogScheduled(false)
    }

    fun check(context: Context) {
        if (ScrollixNotificationService.isRunning) {
            schedule(context)
            return
        }

        if (ScrollixNotificationService.start(context, scheduleFallback = false)) {
            schedule(context)
            return
        }

        // The start was rejected. Keep the chain only while the exemption that
        // would make it succeed is in place; otherwise total silence is better
        // than an alarm every 15 minutes that can never do anything.
        ScrollixNotificationService.showRestartHelp(context)

        if (batteryOptimizationIgnored(context)) {
            schedule(context)
        } else {
            cancel(context)
        }
    }

    private fun pendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, NotificationServiceWatchdogReceiver::class.java)
            .setAction(WatchdogAction)

        return PendingIntent.getBroadcast(
            context,
            WatchdogRequestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun batteryOptimizationIgnored(context: Context): Boolean {
        val powerManager = context.getSystemService(PowerManager::class.java) ?: return true
        return powerManager.isIgnoringBatteryOptimizations(context.packageName)
    }
}

/** Runs on the alarm; the process may have just been created for it. */
class NotificationServiceWatchdogReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == WatchdogAction) {
            NotificationServiceWatchdog.check(context)
        }
    }
}
