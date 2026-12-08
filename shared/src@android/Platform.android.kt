package com.mrboomdev.scrollix

import com.mrboomdev.scrollix.data.diagnostics.AppLog
import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.data.notifications.VisibleChatTracker
import com.mrboomdev.scrollix.data.storage.AndroidAppContext

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Icon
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

/** Tracks whether the restart alarm is armed right now. */
@Volatile
private var backgroundWatchdogScheduled = false

fun setBackgroundWatchdogScheduled(scheduled: Boolean) {
    backgroundWatchdogScheduled = scheduled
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
        traySupported = false,
        restartWatchdogScheduled = backgroundWatchdogScheduled,
        oemAutostartSupported = CachedAutostartScreen != null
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
private const val GroupsChannelId = "messages_groups"
private const val GroupsChannelName = "Groups"
private const val ChannelsChannelId = "messages_channels"
private const val ChannelsChannelName = "Channels"
private const val NotificationGroupPrefix = "scrollix.account."

/** How many messages one notification keeps in its conversation history. */
private const val MaxNotificationHistory = 6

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

/** Edge of the fallback avatar drawn from a sender's initials, in pixels. */
private const val AvatarSizePx = 192

/**
 * The sender's face as the notification's large icon. The picture is read
 * from the avatar the dialog list already carries. Until that avatar has been
 * downloaded (a fresh background process starts with an empty avatar cache),
 * the initials are drawn instead, so a notification never shows up without
 * the face it belongs to.
 */
private fun notificationAvatarBitmap(avatar: Avatar?): Bitmap? {
    if (avatar == null) return null

    avatar.image?.let { bytes ->
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
            .getOrNull()
            ?.let { return it }
    }

    val initials = avatar.initials.takeIf { text -> text.isNotBlank() } ?: return null
    val bitmap = Bitmap.createBitmap(AvatarSizePx, AvatarSizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    paint.color = Color.HSVToColor(
        floatArrayOf(
            ((avatar.colorSeed % 360) + 360) % 360f,
            0.45f,
            0.62f
        )
    )
    canvas.drawCircle(AvatarSizePx / 2f, AvatarSizePx / 2f, AvatarSizePx / 2f, paint)

    paint.color = Color.WHITE
    paint.textAlign = Paint.Align.CENTER
    paint.textSize = AvatarSizePx * 0.42f
    paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)

    // Center the glyphs vertically by their own metrics, not by the box: a
    // capital without a descender would otherwise sit too high.
    val baseline = AvatarSizePx / 2f - (paint.descent() + paint.ascent()) / 2f
    canvas.drawText(initials, AvatarSizePx / 2f, baseline, paint)

    return bitmap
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

/** Creates the notification channels. Safe to call on every application start. */
fun createNotificationChannels() {
    val context = AndroidAppContext.context
    val manager = context.getSystemService(NotificationManager::class.java) ?: return

    // Direct chats keep the original channel id, so a user who already tuned
    // it keeps their choice; groups and channels get their own switches.
    createNotificationChannel(
        manager = manager,
        id = MessagesChannelId,
        name = MessagesChannelName,
        description = "New messages from your chats",
        importance = NotificationManager.IMPORTANCE_HIGH
    )

    createNotificationChannel(
        manager = manager,
        id = GroupsChannelId,
        name = GroupsChannelName,
        description = "New messages in groups",
        importance = NotificationManager.IMPORTANCE_HIGH
    )

    createNotificationChannel(
        manager = manager,
        id = ChannelsChannelId,
        name = ChannelsChannelName,
        description = "New channel posts",
        importance = NotificationManager.IMPORTANCE_DEFAULT
    )
}

private fun createNotificationChannel(
    manager: NotificationManager,
    id: String,
    name: String,
    description: String,
    importance: Int
) {
    if (manager.getNotificationChannel(id) != null) return

    manager.createNotificationChannel(
        NotificationChannel(id, name, importance).apply {
            this.description = description
        }
    )
}

private fun notificationChannelId(kind: DialogKind?): String = when (kind) {
    DialogKind.Group -> GroupsChannelId
    DialogKind.Channel -> ChannelsChannelId
    else -> MessagesChannelId
}

actual fun showDesktopNotification(
    title: String,
    body: String,
    accountId: String?,
    providerDialogId: String?,
    kind: DialogKind?,
    senderName: String?,
    avatar: Avatar?,
    mediaImage: ByteArray?,
    unreadCount: Int,
    canReply: Boolean,
    canMarkRead: Boolean,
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

    val avatarBitmap = notificationAvatarBitmap(avatar)
    val mediaBitmap = mediaImage?.let { bytes ->
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
    }

    val senderIcon = avatarBitmap?.let { bitmap -> Icon.createWithBitmap(bitmap) }

    val sender = Person.Builder()
        .setName(senderName?.takeIf { name -> name.isNotBlank() } ?: title)
        .apply { if (senderIcon != null) setIcon(senderIcon) }
        .build()

    val isGroup = kind == DialogKind.Group || kind == DialogKind.Channel

    // The framework does not expose the messages of an active notification,
    // so the last few messages of this chat are kept beside it. The entry is
    // dropped when the notification is answered, marked read or swiped away.
    val history = rememberNotificationMessage(
        notificationId = notificationId,
        entry = NotificationHistoryEntry(
            text = body,
            timestamp = System.currentTimeMillis(),
            person = sender
        )
    )

    // The framework cannot combine the conversation style with a picture, so
    // a picture message switches to the big picture style. The sender's
    // avatar stays the collapsed large icon either way, and the conversation
    // history keeps growing for the next text message of this chat.
    val style: Notification.Style = if (mediaBitmap != null) {
        Notification.BigPictureStyle().bigPicture(mediaBitmap)
    } else {
        Notification.MessagingStyle(
            Person.Builder().setName("You").build()
        ).apply {
            setConversationTitle(if (isGroup) title else null)
            setGroupConversation(isGroup)

            history.forEach { entry ->
                addMessage(entry.text, entry.timestamp, entry.person)
            }
        }
    }

    val builder = Notification.Builder(context, notificationChannelId(kind))
        .setSmallIcon(android.R.drawable.sym_action_chat)
        .setContentTitle(title)
        .setContentText(body)
        .setCategory(Notification.CATEGORY_MESSAGE)
        .setAutoCancel(true)
        .setWhen(System.currentTimeMillis())
        .setShowWhen(true)
        .setNumber(unreadCount)
        .setStyle(style)

    if (avatarBitmap != null) {
        builder.setLargeIcon(avatarBitmap)
    }

    if (accountId != null && providerDialogId != null) {
        if (canReply) {
            builder.addAction(
                replyAction(
                    context = context,
                    notificationId = notificationId,
                    accountId = accountId,
                    providerDialogId = providerDialogId
                )
            )
        }

        if (canMarkRead) {
            builder.addAction(
                markReadAction(
                    context = context,
                    notificationId = notificationId,
                    accountId = accountId,
                    providerDialogId = providerDialogId
                )
            )
        }
    }

    if (groupKey != null) {
        // One group per account, so chats of different accounts never stack
        // into a single undifferentiated pile.
        builder
            .setGroup(groupKey)
            .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN)
    }

    // Swiping a chat notification away also forgets its history, so a later
    // message never brings back an already dismissed conversation.
    builder.setDeleteIntent(
        actionPendingIntent(
            context = context,
            requestCode = notificationId xor 0x44454c,
            intent = Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ActionDismiss
                putExtra(NotificationActionReceiver.ExtraNotificationId, notificationId)
            },
            mutable = false
        )
    )

    contentIntent?.let(builder::setContentIntent)

    try {
        manager.notify(notificationId, builder.build())

        if (groupKey != null) {
            updateAccountSummary(context, manager, groupKey)
        }
    } catch (exception: Exception) {
        // Swallowing this left the background service looking healthy while
        // Android refused every message notification (a disabled channel, a
        // blocked app). Keep the reason on device so Diagnostics shows it.
        AppLog.warning(
            "notifications",
            "Android rejected the notification for $providerDialogId",
            exception
        )
    }
}

/** One message kept in a notification's conversation history. */
private data class NotificationHistoryEntry(
    val text: String,
    val timestamp: Long,
    val person: Person
)

/** Conversation history of the notifications that are currently posted. */
private val notificationHistory = mutableMapOf<Int, MutableList<NotificationHistoryEntry>>()

/**
 * Adds one message to a notification's history and returns a snapshot for the
 * style. Posting and the reply receiver run on different threads, so the map
 * and its lists are guarded together.
 */
private fun rememberNotificationMessage(
    notificationId: Int,
    entry: NotificationHistoryEntry
): List<NotificationHistoryEntry> = synchronized(notificationHistory) {
    val history = notificationHistory.getOrPut(notificationId) { mutableListOf() }

    history += entry

    while (history.size > MaxNotificationHistory) {
        history.removeAt(0)
    }

    history.toList()
}

internal fun forgetNotificationHistory(notificationId: Int) {
    synchronized(notificationHistory) {
        notificationHistory.remove(notificationId)
    }
}

/** Cancels one chat notification and drops a summary left without children. */
internal fun dismissMessageNotification(notificationId: Int) {
    val context = AndroidAppContext.context
    val manager = context.getSystemService(NotificationManager::class.java) ?: return

    manager.cancel(notificationId)
    forgetNotificationHistory(notificationId)
    cancelStaleNotificationSummaries()
}

private fun replyAction(
    context: Context,
    notificationId: Int,
    accountId: String,
    providerDialogId: String
): Notification.Action {
    val remoteInput = RemoteInput.Builder(NotificationReplyKey)
        .setLabel("Reply")
        .build()

    val intent = Intent(context, NotificationActionReceiver::class.java).apply {
        action = NotificationActionReceiver.ActionReply
        putExtra(NotificationExtras.AccountId, accountId)
        putExtra(NotificationExtras.ProviderDialogId, providerDialogId)
        putExtra(NotificationActionReceiver.ExtraNotificationId, notificationId)
    }

    return Notification.Action.Builder(
        Icon.createWithResource(context, android.R.drawable.ic_menu_send),
        "Reply",
        actionPendingIntent(context, notificationId, intent, mutable = true)
    )
        .addRemoteInput(remoteInput)
        .build()
}

private fun markReadAction(
    context: Context,
    notificationId: Int,
    accountId: String,
    providerDialogId: String
): Notification.Action {
    val intent = Intent(context, NotificationActionReceiver::class.java).apply {
        action = NotificationActionReceiver.ActionMarkRead
        putExtra(NotificationExtras.AccountId, accountId)
        putExtra(NotificationExtras.ProviderDialogId, providerDialogId)
        putExtra(NotificationActionReceiver.ExtraNotificationId, notificationId)
    }

    return Notification.Action.Builder(
        Icon.createWithResource(context, android.R.drawable.ic_menu_view),
        "Mark as read",
        actionPendingIntent(
            context = context,
            requestCode = notificationId xor 0x4d41524b,
            intent = intent,
            mutable = false
        )
    ).build()
}

/**
 * A reply action needs a mutable [PendingIntent] since Android 12, because the
 * system fills in the text. Every other action stays immutable.
 */
private fun actionPendingIntent(
    context: Context,
    requestCode: Int,
    intent: Intent,
    mutable: Boolean
): PendingIntent {
    val flags = PendingIntent.FLAG_UPDATE_CURRENT or when {
        mutable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> PendingIntent.FLAG_MUTABLE
        !mutable -> PendingIntent.FLAG_IMMUTABLE
        else -> 0
    }

    return PendingIntent.getBroadcast(context, requestCode, intent, flags)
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

    // A vendor build may ship no direct permission dialog; the allowlist screen
    // still lets the user pick "Unrestricted" by hand.
    if (runCatching { context.startActivity(intent) }.isFailure) {
        runCatching {
            context.startActivity(
                android.content.Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}

/**
 * Autostart screens of the vendors that ignore the AOSP battery allowlist and
 * keep a second list of apps allowed to run in the background. The first
 * component that resolves wins; AOSP devices have none, so the settings row is
 * hidden there.
 */
private val AutostartScreens: List<Pair<String, String>> = listOf(
    // Xiaomi, Redmi, POCO (MIUI and HyperOS)
    "xiaomi" to "com.miui.securitycenter/com.miui.permcenter.autostart.AutoStartManagementActivity",
    "redmi" to "com.miui.securitycenter/com.miui.permcenter.autostart.AutoStartManagementActivity",
    "poco" to "com.miui.securitycenter/com.miui.permcenter.autostart.AutoStartManagementActivity",
    // Huawei (EMUI) and Honor (MagicOS)
    "huawei" to "com.huawei.systemmanager/com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
    "honor" to "com.hihonor.systemmanager/com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
    "honor" to "com.huawei.systemmanager/com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
    // Oppo, Realme, OnePlus (ColorOS and OxygenOS)
    "oppo" to "com.coloros.safecenter/com.coloros.safecenter.permission.startup.StartupAppListActivity",
    "realme" to "com.coloros.safecenter/com.coloros.safecenter.permission.startup.StartupAppListActivity",
    "oneplus" to "com.coloros.safecenter/com.coloros.safecenter.permission.startup.StartupAppListActivity",
    "oneplus" to "com.oneplus.security/com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity",
    // Vivo and iQOO (OriginOS and Funtouch)
    "vivo" to "com.vivo.permissionmanager/com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
    "iqoo" to "com.vivo.permissionmanager/com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
    // Samsung (One UI): the battery usage screen holds "Unrestricted"
    "samsung" to "com.samsung.android.lool/com.samsung.android.sm.ui.battery.BatteryActivity",
    "samsung" to "com.samsung.android.sm/com.samsung.android.sm.ui.battery.BatteryActivity",
    // Meizu (Flyme)
    "meizu" to "com.meizu.safe/com.meizu.safe.permission.SmartBGActivity",
    // Asus (ZenUI)
    "asus" to "com.asus.mobilemanager/com.asus.mobilemanager.MainActivity"
)

private fun autostartScreen(packageManager: PackageManager): Intent? {
    val manufacturer = Build.MANUFACTURER.lowercase()
    val brand = Build.BRAND.lowercase()

    return AutostartScreens.firstNotNullOfOrNull { (vendor, component) ->
        if (vendor != manufacturer && vendor != brand) return@firstNotNullOfOrNull null
        val name = android.content.ComponentName.unflattenFromString(component)
            ?: return@firstNotNullOfOrNull null

        val intent = Intent().setComponent(name)
        intent.takeIf {
            packageManager.queryIntentActivities(it, 0).isNotEmpty()
        }
    }
}

/**
 * The vendor screen never changes on one device, and the settings screen asks
 * for the status on every recomposition, so the lookup runs once.
 */
private val CachedAutostartScreen: Intent? by lazy {
    autostartScreen(AndroidAppContext.context.packageManager)
}

actual fun openAutostartSettings(): Boolean {
    val context = AndroidAppContext.context
    val intent = CachedAutostartScreen?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ?: return false

    return runCatching { context.startActivity(intent) }.isSuccess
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
