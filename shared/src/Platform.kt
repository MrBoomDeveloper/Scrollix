package com.mrboomdev.scrollix

import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.DialogKind

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform

/**
 * Whether the OS asks apps to reduce motion (Android's animator duration
 * scale, or the equivalent system preference). The app has no switch of its
 * own: motion follows the device settings.
 */
expect fun systemReduceMotion(): Boolean

/**
 * Whether the app runs as a desktop window. Desktop chats autofocus the
 * composer so typing starts immediately; mobile keeps the keyboard hidden
 * until the field is tapped.
 */
expect fun isDesktopPlatform(): Boolean

/**
 * TDLib `device_model`: the hardware model on Android (`Build.MODEL`) and
 * `Desktop` elsewhere, matching what the official Telegram clients report.
 */
expect fun tdlibDeviceModel(): String

/**
 * TDLib `system_version`: `SDK <api level>` on Android and the OS name/version
 * on the desktop, the same shape the official Telegram clients send.
 */
expect fun tdlibSystemVersion(): String

/** Opens the system dialer with [phoneNumber]; it never starts a call directly. */
expect fun openDialer(phoneNumber: String)

/**
 * Shows an OS-level notification for a new message. It is a no-op on
 * platforms without a notification service.
 *
 * [accountId] and [providerDialogId] identify the chat so a tap on the
 * notification can open it again. [kind] picks the notification channel and
 * whether the chat is a group conversation, [senderName] and [avatar] label
 * the message inside it, and [unreadCount] is the chat's badge.
 * [mediaImage] is a thumbnail of the last message's picture, already omitted
 * for a spoiler: a notification must never reveal what the sender hid.
 * [canReply] hides the reply action in a chat this account cannot write to.
 * [canMarkRead] hides the read action when the provider cannot clear a chat
 * without an open dialog.
 */
expect fun showDesktopNotification(
    title: String,
    body: String,
    accountId: String? = null,
    providerDialogId: String? = null,
    kind: DialogKind? = null,
    senderName: String? = null,
    avatar: Avatar? = null,
    mediaImage: ByteArray? = null,
    unreadCount: Int = 0,
    canReply: Boolean = true,
    canMarkRead: Boolean = false,
    onOpen: (() -> Unit)? = null
)

/**
 * Brings the application window to the front. Android notifications use a
 * `PendingIntent` instead, so the Android implementation is a no-op.
 */
expect fun showAppWindow()

/**
 * Writes or removes the desktop login autostart entry. Android has no such
 * entry, so the Android implementation is a no-op.
 */
expect fun setStartAtLoginEnabled(enabled: Boolean)

/** Opens the system screen where this app's notification settings live. */
expect fun openNotificationSettings()

/**
 * Whether this platform lets the user make Scrollix the default handler for
 * Telegram links. Android has the "Open by default" screen; desktop and other
 * platforms hand links to their own handler, so there is nothing to offer.
 */
expect fun supportsAppLinkHandlerSettings(): Boolean

/**
 * Opens the system screen where this app can be chosen for Telegram links.
 * Returns false when the screen could not be opened.
 */
expect fun openAppLinkHandlerSettings(): Boolean

/** What the settings screen can say about the background process. */
data class BackgroundStatus(
    /** The provider sessions are being kept alive by a background process. */
    val serviceRunning: Boolean,
    /** The OS will actually display posted notifications. */
    val notificationsAllowed: Boolean,
    /** The app is exempt from battery optimization, where that applies. */
    val batteryOptimizationIgnored: Boolean,
    /** This platform supports starting the app at login. */
    val startAtLoginSupported: Boolean,
    /** A tray icon is available to reopen a hidden desktop window. */
    val traySupported: Boolean,
    /**
     * A restart alarm is armed, so the service comes back on its own after the
     * system stops it while the app is not on screen (Android only).
     */
    val restartWatchdogScheduled: Boolean = false,
    /**
     * The device has a vendor autostart screen (MIUI, EMUI, ColorOS, One UI)
     * that also has to allow Scrollix, in addition to the AOSP battery list.
     */
    val oemAutostartSupported: Boolean = false
)

expect fun backgroundStatus(): BackgroundStatus

/**
 * Opens the vendor's autostart screen on Android, where MIUI/MagicOS/ColorOS
 * keep their own list of apps allowed to restart. Returns false when this
 * device has no such screen and nothing was opened.
 */
expect fun openAutostartSettings(): Boolean

/** Whether a visible application surface is in front of the user. */
expect fun isAppInForeground(): Boolean

/**
 * Checks if battery optimization exemption is granted (Android only, true elsewhere).
 */
expect fun isIgnoringBatteryOptimizations(): Boolean

/**
 * Prompts the user to exempt the app from battery optimizations (Android only, no-op elsewhere).
 */
expect fun requestIgnoreBatteryOptimizations()

/** Result of a one-shot location lookup for the location picker. */
sealed interface LocationFix {
    data class Position(val latitude: Double, val longitude: Double) : LocationFix

    /** The user has not granted location access. */
    data object PermissionDenied : LocationFix

    /** Location services are switched off on the device. */
    data object Disabled : LocationFix

    /** No position could be obtained. */
    data object Unavailable : LocationFix
}

/**
 * Whether this device can produce a location at all: it has a location
 * provider, or a network lookup can stand in for one. When false, the location
 * entry point is hidden instead of opening a picker that can never work.
 */
expect fun isLocationSupported(): Boolean

/** Whether system location services are switched on right now. */
expect fun isLocationEnabled(): Boolean

/** Opens the system screen where location services can be turned on. */
expect fun openLocationSettings()

/**
 * Best-effort current position for the location picker. Android asks for the
 * runtime permission on first use and reads the GPS/network provider. Desktop
 * Linux has no cross-desktop geolocation service, so it derives an approximate
 * point from the public IP address.
 */
expect suspend fun currentLocation(): LocationFix

/**
 * Hands a point to the device's map application (a `geo:` intent on Android).
 * Returns false when nothing accepts it, so the caller can fall back to a
 * browser map instead.
 */
expect fun openMapApplication(latitude: Double, longitude: Double, label: String): Boolean

/**
 * Fetches [url] into memory, with a client User-Agent and a timeout.
 * Returns null on any failure. Used for the single map tile of the location
 * picker, so this is deliberately not a general purpose HTTP client.
 */
expect suspend fun fetchUrlBytes(url: String): ByteArray?
