package com.mrboomdev.scrollix

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.Paths
import com.mrboomdev.scrollix.data.diagnostics.AppLog
import com.mrboomdev.scrollix.data.notifications.VisibleChatTracker

class JVMPlatform : Platform {
    override val name: String = "Java ${System.getProperty("java.version")}"
}

actual fun getPlatform(): Platform = JVMPlatform()

// Desktop toolkits expose no portable "reduce motion" preference, so the
// desktop build keeps the full animation set.
actual fun systemReduceMotion(): Boolean = false

actual fun isDesktopPlatform(): Boolean = true

// The desktop build reports the same TDLib parameters an Android 16 (API 36)
// phone sends, so the session shows up as a regular mobile device instead of
// a JVM desktop entry.
actual fun tdlibDeviceModel(): String = "Desktop"

actual fun tdlibSystemVersion(): String = "1.0.0"

actual fun openDialer(phoneNumber: String) = Unit

/** Set by the desktop entry point once the Compose window exists. */
private var showDesktopWindowHandler: (() -> Unit)? = null

/** Set by the desktop entry point to write or remove the autostart entry. */
private var startAtLoginHandler: ((Boolean) -> Unit)? = null

@Volatile
private var desktopWindowVisible = false

@Volatile
private var desktopTrayAvailable = false

@Volatile
private var notifySendAvailable: Boolean? = null

@Volatile
private var notifySendWarningLogged = false

fun setDesktopShowWindowHandler(handler: (() -> Unit)?) {
    showDesktopWindowHandler = handler
}

fun setDesktopStartAtLoginHandler(handler: ((Boolean) -> Unit)?) {
    startAtLoginHandler = handler
}

fun setDesktopTrayAvailable(available: Boolean) {
    desktopTrayAvailable = available
}

fun setDesktopWindowVisible(visible: Boolean) {
    desktopWindowVisible = visible
    VisibleChatTracker.setWindowVisible(visible)
}

actual fun showAppWindow() {
    showDesktopWindowHandler?.invoke()
}

actual fun setStartAtLoginEnabled(enabled: Boolean) {
    startAtLoginHandler?.invoke(enabled)
}

actual fun openNotificationSettings() = Unit

actual fun supportsAppLinkHandlerSettings(): Boolean = false

actual fun openAppLinkHandlerSettings(): Boolean = false

actual fun backgroundStatus(): BackgroundStatus {
    return BackgroundStatus(
        serviceRunning = true,
        notificationsAllowed = isNotifySendAvailable(),
        batteryOptimizationIgnored = true,
        startAtLoginSupported = true,
        traySupported = desktopTrayAvailable
    )
}

// Desktops have no vendor autostart list; the login entry above is the only
// place a background process is allowed to start itself.
actual fun openAutostartSettings(): Boolean = false

actual fun showDesktopNotification(
    title: String,
    body: String,
    accountId: String?,
    providerDialogId: String?,
    kind: com.mrboomdev.scrollix.data.model.DialogKind?,
    senderName: String?,
    avatar: com.mrboomdev.scrollix.data.model.Avatar?,
    mediaImage: ByteArray?,
    unreadCount: Int,
    canReply: Boolean,
    canMarkRead: Boolean,
    onOpen: (() -> Unit)?
) {
    // Linux desktops implement the freedesktop notification spec through
    // notify-send. Other systems have no implementation here yet.
    if (!System.getProperty("os.name").orEmpty().startsWith("Linux", ignoreCase = true)) {
        return
    }

    if (!isNotifySendAvailable()) {
        if (!notifySendWarningLogged) {
            notifySendWarningLogged = true
            AppLog.warning(
                "notifications",
                "notify-send is not installed; desktop notifications stay off"
            )
        }

        return
    }

    // --action implies --wait: the child lives until the notification is
    // closed or its action is chosen, then prints the action name to stdout.
    val command = buildList {
        add("notify-send")
        add("--app-name=Scrollix")
        add("--expire-time=8000")

        if (onOpen != null) {
            add("--action=open=Open")
        }

        add("--")
        add(title)
        add(body)
    }

    val process = runCatching { notificationProcess(command).start() }
        .onFailure { exception ->
            if (!notifySendWarningLogged) {
                notifySendWarningLogged = true
                AppLog.warning(
                    "notifications",
                    "Could not start notify-send: ${exception.message}"
                )
            }
        }
        .getOrNull() ?: return

    if (onOpen == null) {
        // No action means no reason to keep a thread waiting for the close.
        process.inputStream.close()
        process.errorStream.close()
        return
    }

    Thread({
        val action = runCatching {
            process.inputStream.bufferedReader().use { reader -> reader.readText() }
        }.getOrDefault("")

        process.errorStream.close()

        if (action.trim() == "open") {
            onOpen()
        }
    }, "scrollix-notification-action").apply {
        isDaemon = true
        start()
    }
}

private fun isNotifySendAvailable(): Boolean {
    notifySendAvailable?.let { available -> return available }

    val path = System.getenv("PATH").orEmpty()
        .split(File.pathSeparator)
        .filter { directory -> directory.isNotBlank() }
        .any { directory ->
            runCatching { Files.isExecutable(Paths.get(directory, "notify-send")) }
                .getOrDefault(false)
        }

    notifySendAvailable = path
    return path
}

private fun notificationProcess(command: List<String>): ProcessBuilder {
    val builder = ProcessBuilder(command)

    // A process started outside a graphical session may miss the session bus.
    // The conventional per-user socket is enough for notify-send.
    if (System.getenv("DBUS_SESSION_BUS_ADDRESS").isNullOrBlank()) {
        val runtime = System.getenv("XDG_RUNTIME_DIR")
            ?.takeIf { value -> value.isNotBlank() }
        val bus = runtime?.let { value -> Paths.get(value, "bus") }

        if (bus != null && Files.exists(bus)) {
            builder.environment()["DBUS_SESSION_BUS_ADDRESS"] = "unix:path=$bus"
        }
    }

    return builder
}

actual fun isAppInForeground(): Boolean = desktopWindowVisible

actual fun isIgnoringBatteryOptimizations(): Boolean = true

actual fun requestIgnoreBatteryOptimizations() {}

// A desktop has no system location switch, so nothing can be "off" there.
// Desktop has no location hardware, but the network lookup below works
// wherever the machine has internet access.
actual fun isLocationSupported(): Boolean = true

actual fun isLocationEnabled(): Boolean = true

// Nothing to open: geolocation on Linux comes from the network lookup below.
actual fun openLocationSettings() = Unit

// There is no `geo:` handler on the JVM, so the card always falls back to the
// browser map.
actual fun openMapApplication(
    latitude: Double,
    longitude: Double,
    label: String
): Boolean = false

actual suspend fun currentLocation(): LocationFix {
    // Linux has no desktop geolocation service. The public IP gives a city
    // level approximation, which is enough for a location picker and does not
    // require any permissions.
    val text = fetchUrlBytes("https://ipapi.co/json/")?.decodeToString()
        ?: return LocationFix.Unavailable

    val latitude = Regex("\"latitude\"\\s*:\\s*(-?[0-9.]+)")
        .find(text)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
    val longitude = Regex("\"longitude\"\\s*:\\s*(-?[0-9.]+)")
        .find(text)?.groupValues?.getOrNull(1)?.toDoubleOrNull()

    if (latitude == null || longitude == null) return LocationFix.Unavailable
    return LocationFix.Position(latitude, longitude)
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
