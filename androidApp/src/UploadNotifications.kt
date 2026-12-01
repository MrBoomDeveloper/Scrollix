package com.mrboomdev.scrollix

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import com.mrboomdev.scrollix.data.outbox.OutboxManager

internal const val UploadChannelId = "uploads"
private const val UploadChannelName = "Uploads"
internal const val UploadNotificationId = 0x5C002

/** Broadcast action of the notification's "Pause all" button. */
internal const val ActionPauseAllUploads = "com.mrboomdev.scrollix.uploads.PAUSE_ALL"

/** Shows the aggregate progress of the outgoing file queue. */
internal fun uploadProgressNotification(
    context: Context,
    files: Int,
    fraction: Float?
): Notification {
    val title = when {
        files <= 0 -> "Uploading"
        files == 1 -> "Uploading 1 file"
        else -> "Uploading $files files"
    }

    val builder = Notification.Builder(context, UploadChannelId)
        .setSmallIcon(android.R.drawable.stat_sys_upload)
        .setContentTitle(title)
        .setContentIntent(uploadLaunchIntent(context))
        .setCategory(Notification.CATEGORY_PROGRESS)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setShowWhen(false)

    if (fraction != null) {
        val percent = (fraction * 100).toInt().coerceIn(0, 100)
        builder.setContentText("$percent%")
        builder.setProgress(100, percent, false)
    } else {
        builder.setProgress(0, 0, true)
    }

    builder.addAction(
        Notification.Action.Builder(
            Icon.createWithResource(context, android.R.drawable.ic_media_pause),
            "Pause all",
            uploadPauseIntent(context)
        ).build()
    )

    return builder.build()
}

internal fun createUploadChannel(context: Context) {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    if (manager.getNotificationChannel(UploadChannelId) != null) return

    manager.createNotificationChannel(
        NotificationChannel(
            UploadChannelId,
            UploadChannelName,
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Progress of files that are being sent"
            setShowBadge(false)
        }
    )
}

private fun uploadPauseIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
    context,
    0,
    Intent(context, UploadActionReceiver::class.java).setAction(ActionPauseAllUploads),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
)

private fun uploadLaunchIntent(context: Context): PendingIntent? {
    val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP) }
        ?: return null

    return PendingIntent.getActivity(
        context,
        0,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}

/**
 * Notification action: pauses every queued file send without discarding it.
 * Cancelling a message is destructive and stays in the app, where it is
 * confirmed.
 */
class UploadActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == ActionPauseAllUploads) {
            OutboxManager.pauseAllUploads()
        }
    }
}
