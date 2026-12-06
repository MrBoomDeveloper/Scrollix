package com.mrboomdev.scrollix

import com.mrboomdev.scrollix.data.notifications.VisibleChatTracker
import com.mrboomdev.scrollix.data.storage.AndroidAppContext

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import android.net.Uri
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class AndroidPlatform : Platform {
    override val name: String = "Android ${Build.VERSION.SDK_INT}"
}

actual fun getPlatform(): Platform = AndroidPlatform()

actual fun systemReduceMotion(): Boolean {
    return runCatching {
        val resolver = AndroidAppContext.context.contentResolver
        val animator = Settings.Global.getFloat(
            resolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
        val transition = Settings.Global.getFloat(
            resolver,
            Settings.Global.TRANSITION_ANIMATION_SCALE,
            1f
        )

        animator == 0f || transition == 0f
    }.getOrDefault(false)
}

actual fun isDesktopPlatform(): Boolean = false

actual fun tdlibDeviceModel(): String = Build.MODEL ?: "Android"

actual fun tdlibSystemVersion(): String = "SDK ${Build.VERSION.SDK_INT}"

/**
 * Set by the Android activity so the picker can raise the system permission
 * prompt. Null while no activity is attached.
 */
var requestLocationPermission: (suspend () -> Boolean)? = null

/** Tracks whether the persistent notification service is alive right now. */
@Volatile
private var backgroundServiceRunning = false

fun setBackgroundServiceRunning(running: Boolean) {
    backgroundServiceRunning = running
}

actual fun backgroundStatus(): BackgroundStatus {
    val context = AndroidAppContext.context

    val notificationsAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

    return BackgroundStatus(
        serviceRunning = backgroundServiceRunning,
        notificationsAllowed = notificationsAllowed,
        batteryOptimizationIgnored = isIgnoringBatteryOptimizations(),
        startAtLoginSupported = false,
        traySupported = false
    )
}

actual fun showAppWindow() = Unit

actual fun setStartAtLoginEnabled(enabled: Boolean) = Unit

actual fun openNotificationSettings() {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, AndroidAppContext.context.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    runCatching { AndroidAppContext.context.startActivity(intent) }
}

actual fun supportsAppLinkHandlerSettings(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O

actual fun openAppLinkHandlerSettings(): Boolean {
    val context = AndroidAppContext.context
    val packageUri = Uri.parse("package:${context.packageName}")

    // "Open by default" is where App Links are enabled per app; older
    // releases only have the application details screen.
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, packageUri)
    } else {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
    }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    return runCatching {
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}

private fun hasLocationPermission(): Boolean {
    val context = AndroidAppContext.context

    return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED ||
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED
}

actual fun isLocationSupported(): Boolean {
    val context = AndroidAppContext.context

    if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_LOCATION)) {
        return false
    }

    // A device without any provider (rare, but possible on stripped builds)
    // cannot be asked to turn location on, so the entry point is hidden.
    val manager = context.getSystemService(LocationManager::class.java) ?: return false
    return manager.allProviders.isNotEmpty()
}

actual fun isLocationEnabled(): Boolean {
    val manager = AndroidAppContext.context
        .getSystemService(LocationManager::class.java)
        ?: return false

    return manager.isLocationEnabled
}

actual fun openMapApplication(
    latitude: Double,
    longitude: Double,
    label: String
): Boolean {
    val point = "$latitude,$longitude"
    val uri = Uri.parse("geo:$point?q=$point(${Uri.encode(label)})")

    val intent = Intent(Intent.ACTION_VIEW, uri)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    // No map application is a normal case (a bare emulator), not an error:
    // the caller opens Google Maps in the browser instead.
    return runCatching { AndroidAppContext.context.startActivity(intent) }.isSuccess
}

actual fun openLocationSettings() {
    val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    runCatching { AndroidAppContext.context.startActivity(intent) }
}

/**
 * Reads the last known fix, then waits briefly for a fresh one. The picker
 * calls this once when it opens, so no location updates stay registered.
 */
actual suspend fun currentLocation(): LocationFix {
    if (!hasLocationPermission()) {
        val granted = withContext(Dispatchers.Main) {
            requestLocationPermission?.invoke() ?: false
        }

        if (!granted) return LocationFix.PermissionDenied
    }

    if (!isLocationEnabled()) return LocationFix.Disabled

    val context = AndroidAppContext.context

    // Play services' fused provider decides which radio to use and gives a
    // fix faster. It is absent on some devices, so a null answer falls through
    // to the platform provider below instead of failing the lookup.
    fusedLocationFix(context)?.let { fix -> return fix }

    val manager = context.getSystemService(LocationManager::class.java)
        ?: return LocationFix.Unavailable

    // GPS needs the fine permission; with only the approximate grant the
    // network provider is the one that may be read.
    val fineGranted = context.checkSelfPermission(
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

    val providers = if (fineGranted) {
        listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
    } else {
        listOf(LocationManager.NETWORK_PROVIDER)
    }

    val provider = providers.firstOrNull { candidate ->
        manager.isProviderEnabled(candidate)
    } ?: return LocationFix.Disabled

    val cached = runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
    if (cached != null) return LocationFix.Position(cached.latitude, cached.longitude)

    // A provider can still refuse the read (a revoked grant, a disabled
    // radio), so the picker gets "no position" instead of a crash.
    val fresh = runCatching {
        withTimeoutOrNull(8_000L) {
            awaitSingleLocation(manager, provider)
        }
    }.getOrNull()

    return fresh?.let { location ->
        LocationFix.Position(location.latitude, location.longitude)
    } ?: LocationFix.Unavailable
}

/**
 * One fused lookup (last known fix, then a short fresh one). Returns null when
 * Play services is unavailable or produced nothing, so the caller can use the
 * platform provider.
 */
private suspend fun fusedLocationFix(context: Context): LocationFix? {
    return try {
        withTimeoutOrNull(8_000L) {
            val client = LocationServices.getFusedLocationProviderClient(context)

            val last = suspendCancellableCoroutine { continuation: CancellableContinuation<Location?> ->
                client.lastLocation
                    .addOnSuccessListener { location ->
                        if (continuation.isActive) continuation.resume(location)
                    }
                    .addOnFailureListener {
                        if (continuation.isActive) continuation.resume(null)
                    }
            }

            val fresh = if (last != null) {
                last
            } else {
                suspendCancellableCoroutine { continuation: CancellableContinuation<Location?> ->
                    val request = CurrentLocationRequest.Builder()
                        .setPriority(Priority.PRIORITY_BALANCED_POWER_ACCURACY)
                        .setDurationMillis(6_000L)
                        .build()

                    client.getCurrentLocation(request, null)
                        .addOnSuccessListener { location ->
                            if (continuation.isActive) continuation.resume(location)
                        }
                        .addOnFailureListener {
                            if (continuation.isActive) continuation.resume(null)
                        }
                }
            }

            fresh?.let { location ->
                LocationFix.Position(location.latitude, location.longitude)
            }
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (_: Throwable) {
        // Missing Play services, a revoked grant or a dead provider: the
        // platform lookup below still has a chance.
        null
    }
}

private suspend fun awaitSingleLocation(
    manager: LocationManager,
    provider: String
): Location = suspendCancellableCoroutine { continuation ->
    val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            runCatching { manager.removeUpdates(this) }

            if (continuation.isActive) {
                continuation.resume(location)
            }
        }

        override fun onProviderDisabled(provider: String) = Unit
    }

    continuation.invokeOnCancellation {
        runCatching { manager.removeUpdates(listener) }
    }

    runCatching {
        manager.requestLocationUpdates(
            provider,
            0L,
            0f,
            AndroidAppContext.context.mainExecutor,
            listener
        )
    }.onFailure { failure ->
        if (continuation.isActive) {
            continuation.resumeWithException(failure)
        }
    }
}

actual fun openDialer(phoneNumber: String) {
    val intent = Intent(
        Intent.ACTION_DIAL,
        Uri.parse("tel:${Uri.encode(phoneNumber)}")
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    runCatching { AndroidAppContext.context.startActivity(intent) }
}

private const val MessagesChannelId = "messages"
private const val MessagesChannelName = "Messages"
private const val NotificationGroupPrefix = "scrollix.account."

/** Tracks whether a visible activity is in front, so background messages only notify. */
@Volatile
private var appInForeground = false

fun setAppNotificationsForeground(foreground: Boolean) {
    appInForeground = foreground
    VisibleChatTracker.setWindowVisible(foreground)

    // Tapping a chat dismisses its own notification, which can leave a
    // summary describing a stack that is no longer there.
    if (foreground) {
        runCatching { cancelStaleNotificationSummaries() }
    }
}

private fun isGroupSummary(notification: Notification): Boolean {
    return notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
}

/**
 * Posts the silent summary that collapses the unread chats of one account into
 * a single stack entry. One chat needs no summary, so an existing one is
 * removed instead of duplicating its only child.
 */
private fun updateAccountSummary(
    context: Context,
    manager: NotificationManager,
    groupKey: String
) {
    val summaryId = groupKey.hashCode()
    val children = manager.activeNotifications.count { status ->
        status.notification.group == groupKey && !isGroupSummary(status.notification)
    }

    if (children < 2) {
        manager.cancel(summaryId)
        return
    }

    val contentIntent = context.packageManager
        .getLaunchIntentForPackage(context.packageName)
        ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        ?.let { intent ->
            PendingIntent.getActivity(
                context,
                summaryId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

    val summary = Notification.Builder(context, MessagesChannelId)
        .setSmallIcon(android.R.drawable.sym_action_chat)
        .setContentTitle("New messages")
        .setContentText("$children new messages")
        .setGroup(groupKey)
        .setGroupSummary(true)
        // The children alert; the summary only holds them together.
        .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN)
        .setAutoCancel(true)
        .apply { contentIntent?.let(::setContentIntent) }
        .build()

    manager.notify(summaryId, summary)
}

private fun cancelStaleNotificationSummaries() {
    val manager = AndroidAppContext.context
        .getSystemService(NotificationManager::class.java) ?: return
    val active = manager.activeNotifications

    for (status in active) {
        val group = status.notification.group ?: continue
        if (!isGroupSummary(status.notification)) continue

        val children = active.count { child ->
            child.notification.group == group && !isGroupSummary(child.notification)
        }

        if (children < 2) {
            manager.cancel(status.id)
        }
    }
}

/** Creates the notification channel. Safe to call on every application start. */
fun createNotificationChannels() {
    val context = AndroidAppContext.context
    val manager = context.getSystemService(NotificationManager::class.java) ?: return

    if (manager.getNotificationChannel(MessagesChannelId) != null) return

    val channel = NotificationChannel(
        MessagesChannelId,
        MessagesChannelName,
        NotificationManager.IMPORTANCE_HIGH
    ).apply {
        description = "New messages from your chats"
    }

    manager.createNotificationChannel(channel)
}

actual fun showDesktopNotification(
    title: String,
    body: String,
    accountId: String?,
    providerDialogId: String?,
    onOpen: (() -> Unit)?
) {
    // The shared coordinator already suppresses the chat that is actually
    // visible. Do not drop every notification just because the app is open:
    // another chat still deserves an alert.
    val context = AndroidAppContext.context

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED
    ) {
        return
    }

    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    createNotificationChannels()

    val notificationId = if (accountId != null && providerDialogId != null) {
        // One notification per chat: a new message replaces the previous one
        // instead of stacking duplicates.
        "$accountId:$providerDialogId".hashCode()
    } else {
        title.hashCode()
    }

    val contentIntent = context.packageManager
        .getLaunchIntentForPackage(context.packageName)
        ?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

            if (accountId != null && providerDialogId != null) {
                putExtra(NotificationExtras.AccountId, accountId)
                putExtra(NotificationExtras.ProviderDialogId, providerDialogId)
            }
        }
        ?.let { intent ->
            PendingIntent.getActivity(
                context,
                notificationId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

    val groupKey = accountId?.let { id -> NotificationGroupPrefix + id }

    val builder = Notification.Builder(context, MessagesChannelId)
        .setSmallIcon(android.R.drawable.sym_action_chat)
        .setContentTitle(title)
        .setContentText(body)
        .setStyle(Notification.BigTextStyle().bigText(body))
        .setCategory(Notification.CATEGORY_MESSAGE)
        .setAutoCancel(true)
        .setWhen(System.currentTimeMillis())
        .setShowWhen(true)

    if (groupKey != null) {
        // One group per account, so chats of different accounts never stack
        // into a single undifferentiated pile.
        builder
            .setGroup(groupKey)
            .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN)
    }

    contentIntent?.let(builder::setContentIntent)

    runCatching {
        manager.notify(notificationId, builder.build())

        if (groupKey != null) {
            updateAccountSummary(context, manager, groupKey)
        }
    }
}

actual fun isAppInForeground(): Boolean = appInForeground

actual fun isIgnoringBatteryOptimizations(): Boolean {
    val context = AndroidAppContext.context
    val pm = context.getSystemService(android.os.PowerManager::class.java) ?: return true
    return pm.isIgnoringBatteryOptimizations(context.packageName)
}

actual fun requestIgnoreBatteryOptimizations() {
    val context = AndroidAppContext.context
    val intent = android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
        data = android.net.Uri.parse("package:${context.packageName}")
        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(intent)
}

actual suspend fun fetchUrlBytes(url: String): ByteArray? = withContext(Dispatchers.IO) {
    runCatching {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Scrollix/1.0 (Telegram client)")
        }

        try {
            if (connection.responseCode !in 200..299) return@runCatching null
            connection.inputStream.use { stream -> stream.readBytes() }
        } finally {
            connection.disconnect()
        }
    }.getOrNull()
}
