package com.mrboomdev.scrollix.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mrboomdev.scrollix.backgroundStatus
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.isDesktopPlatform
import com.mrboomdev.scrollix.openAutostartSettings
import com.mrboomdev.scrollix.openNotificationSettings
import com.mrboomdev.scrollix.requestIgnoreBatteryOptimizations
import com.mrboomdev.scrollix.setStartAtLoginEnabled
import com.mrboomdev.scrollix.ui.icons.notifications_icon

/**
 * Local background behavior. Server-side per-account notification settings
 * stay under Accounts → Manage; this section only describes this install.
 */
@Composable
fun SettingsBackgroundContent() {
    val settings by AppSettingsStore.state.collectAsState()
    val status = backgroundStatus()
    val desktop = isDesktopPlatform()

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsSectionTitle(
            icon = notifications_icon,
            title = "Background notifications"
        )

        Text(
            text = "Scrollix keeps the signed-in sessions alive while the window " +
                "is gone, so new messages can still reach the system notification " +
                "center. The provider session is the delivery channel; there is no " +
                "push service once the process is gone.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )

        SettingsRowGroup(title = "Background service") {
            BackgroundValueRow(
                title = "Background service",
                value = if (status.serviceRunning) "Running" else "Not running",
                description = if (status.serviceRunning) {
                    "The process is holding provider sessions for notifications."
                } else {
                    "Start Scrollix once; the background service starts with it."
                }
            )
        }

        if (!desktop) {
            SettingsRowGroup(title = "Restart watchdog") {
                BackgroundValueRow(
                    title = "Restart watchdog",
                    value = if (status.restartWatchdogScheduled) "Armed" else "Not armed",
                    description = if (status.restartWatchdogScheduled) {
                        "If Android stops the service while the app is away, an " +
                            "alarm asks for it again. Android only accepts that " +
                            "request while battery optimization is off."
                    } else {
                        "The restart alarm is set while the background service " +
                            "runs; it is not armed right now."
                    }
                )
            }
        }

        if (desktop) {
            SettingsRowGroup(title = "Notification permission") {
                BackgroundValueRow(
                    title = "Notification permission",
                    value = if (status.notificationsAllowed) {
                        "Available"
                    } else {
                        "notify-send missing"
                    },
                    description = if (status.notificationsAllowed) {
                        "Scrollix posts alerts through notify-send and the " +
                            "desktop notification daemon."
                    } else {
                        "Install notify-send (usually in libnotify) and make " +
                            "sure a notification daemon is running."
                    }
                )
            }

            SettingsRowGroup(title = "Battery optimization") {
                BackgroundValueRow(
                    title = "Battery optimization",
                    value = "Not applicable",
                    description = "Desktop systems do not use Android's battery " +
                        "optimization rules."
                )
            }
        } else {
            SettingsRowGroup(title = "Notification permission") {
                BackgroundValueRow(
                    title = "Notification permission",
                    value = if (status.notificationsAllowed) "Allowed" else "Not allowed",
                    description = if (status.notificationsAllowed) {
                        "Android will show message notifications."
                    } else {
                        "Allow notifications for Scrollix in the system settings."
                    }
                )

                if (!status.notificationsAllowed) {
                    TextButton(onClick = { openNotificationSettings() }) {
                        Text("Open notification settings")
                    }
                }
            }

            SettingsRowGroup(title = "Battery optimization") {
                BackgroundValueRow(
                    title = "Battery optimization",
                    value = if (status.batteryOptimizationIgnored) "Exempt" else "Optimized",
                    description = if (status.batteryOptimizationIgnored) {
                        "Android is less likely to stop the connection in Doze."
                    } else {
                        "Allow Scrollix to ignore battery optimization for timely " +
                            "notifications."
                    }
                )

                if (!status.batteryOptimizationIgnored) {
                    TextButton(onClick = { requestIgnoreBatteryOptimizations() }) {
                        Text("Allow battery optimization exemption")
                    }
                }
            }

            if (status.oemAutostartSupported) {
                SettingsRowGroup(title = "Autostart") {
                    BackgroundValueRow(
                        title = "Autostart",
                        value = "Vendor settings",
                        description = "MIUI, MagicOS, ColorOS and One UI keep their " +
                            "own list of apps allowed to run in the background. " +
                            "Allow Scrollix there as well, or the system will " +
                            "kill it even with battery optimization off."
                    )

                    TextButton(onClick = { openAutostartSettings() }) {
                        Text("Open autostart settings")
                    }
                }
            }

            SettingsRowGroup(title = "Start at login") {
                BackgroundValueRow(
                    title = "Start at login",
                    value = "Desktop only",
                    description = "Android starts the background service with the app " +
                        "and after a reboot; there is no login entry to manage."
                )
            }

            SettingsRowGroup(title = "Tray icon") {
                BackgroundValueRow(
                    title = "Tray icon",
                    value = "Not applicable",
                    description = "Android shows message notifications in the system " +
                        "notification shade instead of a tray."
                )
            }
        }

        if (desktop) {
            SettingsSwitch(
                icon = notifications_icon,
                title = "Start at login",
                description = "Start Scrollix hidden in the tray when you sign in. " +
                    "Turn this off to start it manually.",
                checked = settings.startAtLogin,
                onCheckedChange = { enabled ->
                    AppSettingsStore.update { current ->
                        current.copy(startAtLogin = enabled)
                    }

                    setStartAtLoginEnabled(enabled)
                }
            )

            SettingsRowGroup(title = "Tray icon") {
                BackgroundValueRow(
                    title = "Tray icon",
                    value = if (status.traySupported) "Available" else "Not available",
                    description = if (status.traySupported) {
                        "Closing the window hides it; the tray opens it again."
                    } else {
                        "This desktop has no tray host. Scrollix keeps running " +
                            "hidden; launch it again to open the window."
                    }
                )
            }
        }

        SettingsRowGroup(title = "Background troubleshooting") {
            Text(
                text = if (desktop) {
                    "Closing the window does not stop Scrollix. Use Quit in the " +
                        "tray menu (or the quit command when no tray is available) " +
                        "to stop the background process. Notifications need a " +
                        "notification daemon and notify-send. GNOME usually needs " +
                        "the AppIndicator extension to show the tray icon."
                } else {
                    "Android rejects a background service restart until battery " +
                        "optimization is off for Scrollix; with the exemption, a " +
                        "restart alarm brings the service back after the app is " +
                        "swiped away. If you force-stop Scrollix, Android cancels " +
                        "that alarm and nothing restarts until you open the app " +
                        "again. Xiaomi (HyperOS), Huawei (EMUI) and Samsung " +
                        "(One UI) also need autostart and unrestricted battery " +
                        "use. Android 13+ lets you dismiss the ongoing service " +
                        "notification; the service may still be running."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary
            )
        }
    }
}

@Composable
private fun BackgroundValueRow(
    title: String,
    value: String,
    description: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                modifier = Modifier.weight(1f),
                text = title,
                style = MaterialTheme.typography.bodyLarge
            )

            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )
    }
}
