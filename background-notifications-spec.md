# Background Notifications — Specification

Status: draft for implementation
Platforms: Android + Linux desktop (JVM)
Related modules: `shared`, `androidApp`, `desktopApp`, `provider`

## 1. Goal

Make Scrollix receive and display message notifications while the UI is not
open, on Android and Linux, and keep that background process alive across:

- closing the window / swiping the app out of recents;
- reboot or user login;
- process death by the OS, where the platform allows recovery;
- screen off / Doze / suspend, as far as the OS permits.

The user explicitly selected **best possible guarantee**, not an absolute
promise: Android and Linux can both kill or defer a process. The app must make
the process as durable as the platform allows, recover automatically, and
explain the remaining OS limitations in the app.

### Non-goals

- No push service (FCM/APNs/WebPush). Notifications are generated from the
  live provider session inside the process.
- No iOS, Windows or macOS work. Shared changes must not alter their behavior.
- No per-message reply action from the notification.
- No systemd user service on Linux. The selected Linux model is a live tray
  process plus an XDG autostart entry.
- No separate headless daemon with full IPC; only a minimal single-instance
  “show window” channel.
- No change to server-side notification settings (those stay in
  Accounts → Manage).

## 2. Current state (what exists today)

### Notification source

`shared/src/App.kt` contains a `LaunchedEffect` that:

1. collects `ApiManager.dialogs`;
2. keeps an in-memory `seenUnread` map keyed by `accountId:dialogId`;
3. notifies only when the unread count grows;
4. skips Saved Messages;
5. checks the account’s server-side notification settings (cached for 60 s);
6. checks `isDialogMuted`;
7. calls `showDesktopNotification(title, body, accountId, providerDialogId)`.

This means notifications only exist while the Compose UI is composed. If the
activity is destroyed but the Android service is alive, or if the Linux window
is closed, no notifications are produced.

### Android

- `ScrollixNotificationService` is a `remoteMessaging` foreground service with
  `START_STICKY`, an ongoing low-importance notification, a boot receiver and
  an `AlarmManager` restart after `onTaskRemoved`.
- `ScrollixApplication.onCreate()` starts that service and schedules a
  15-minute `ScrollixSyncWorker`.
- `ScrollixSyncWorker` is a `CoroutineWorker` that calls `ApiManager.init()`
  and `ScrollixNotificationService.start()`.
- The manifest currently declares `.ScrollixSyncWorker` as a `<service>` with
  `foregroundServiceType="dataSync"`. That is wrong: WorkManager registers its
  own worker; this entry is unused and misleading.
- `UploadService` is a separate `dataSync` foreground service for uploads; it
  is started when the app goes to background and stopped when it returns.
- `MainActivity` uses `ProcessLifecycleOwner` to call
  `setAppNotificationsForeground(...)`.
- `shared/src@android/Platform.android.kt` suppresses every notification while
  `appInForeground` is true, checks `POST_NOTIFICATIONS`, groups by account and
  posts one notification per chat.

### Linux

- `desktopApp/src/main.kt` exits the process from `Window.onCloseRequest`:
  `ApiManager.shutdown()`, `shutdownCaptchaBrowser()`, `DesktopTray.remove()`,
  `exitApplication()`.
- `DesktopTray` uses AWT `SystemTray` with Open and Quit; no close-to-tray.
- `showDesktopNotification` on JVM spawns `notify-send` with a 5-second timeout;
  it has no actions and no click handling.
- `isAppInForeground()` on JVM always returns `true`, so desktop notifications
  are always suppressed while the process is alive.
- There is no autostart entry and no single-instance guard. Starting a second
  process while the first owns the TDLib database would hit the database lock.

### Settings

- `AppSettings` is local, versioned and included in settings backup.
- Settings categories currently are Appearance, Accessibility, Data, Storage,
  Backup, Diagnostics, About. There is no local Notifications category.
- Server-side notification settings live under Accounts → Manage and must not
  be moved.

## 3. Research findings

### Android foreground services

- Android 14+ requires a declared foreground service type and the matching
  permission. `remoteMessaging` uses
  `FOREGROUND_SERVICE_REMOTE_MESSAGING`, has **no runtime prerequisites**, and
  has **no documented timeout**. Source:
  <https://developer.android.com/develop/background-work/services/fgs/service-types>
- Android 15 restricts `BOOT_COMPLETED` receivers from launching `dataSync`,
  `camera`, `mediaPlayback`, `phoneCall`, `mediaProjection` and `microphone`
  services. `remoteMessaging` is **not** in that list. Source:
  <https://developer.android.com/about/versions/15/behavior-changes-15>
- `dataSync` is limited to 6 hours per rolling 24-hour period on Android 15+ and
  cannot be launched from `BOOT_COMPLETED`. It is unsuitable for an always-on
  connection. Source:
  <https://developer.android.com/develop/background-work/services/fgs/timeout>
- `BOOT_COMPLETED` / `ACTION_MY_PACKAGE_REPLACED` are allowed exemptions from
  the Android 12+ restriction on starting a foreground service from the
  background. Source:
  <https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start>
- `START_STICKY` asks the system to recreate the service after process death
  but does not make it immortal; the restart is not blocked by the background
  start restriction. Source:
  <https://developer.android.com/reference/android/app/Service#START_STICKY>
- `remoteMessaging` is documented as “messaging use cases which host local
  server to relay messages across devices”. Using it for a Telegram client that
  receives messages from a server is a semantic stretch. The user distributes
  through F-Droid/another store, not Google Play, so the Play policy is not a
  blocker. If Play distribution is added later, revisit `specialUse` or Play’s
  FGS declaration requirements. Source:
  <https://support.google.com/googleplay/android-developer/answer/18265346>
- On Android 13+ the user can dismiss even an ongoing foreground-service
  notification. The service keeps running, but “notification always visible”
  cannot be guaranteed by the app.
- Force-stop disables manifest receivers until the user opens the app again.
  OEM battery managers (Xiaomi/Huawei/Samsung) may kill the service despite
  every standard API. These are documented limitations, not bugs.

### Linux desktop notifications

- `notify-send --action=NAME=Text` implies `--wait`; when the user activates the
  action, its NAME is written to stdout. This is enough to open a chat without
  adding a Java D-Bus dependency. Source:
  <https://man.archlinux.org/man/notify-send.1.en>
- Notifications travel over the session D-Bus. A process started inside the
  graphical user session inherits `DBUS_SESSION_BUS_ADDRESS` and
  `XDG_RUNTIME_DIR`; a system service would not. The chosen tray model avoids
  that problem.
- XDG autostart entries live in `$XDG_CONFIG_HOME/autostart` (usually
  `~/.config/autostart`) and are `.desktop` files. A `--background` flag
  starts the app hidden.
- GNOME does not ship a tray host by default; AppIndicator support requires an
  extension. `SystemTray.isSupported()` can be false or the icon can silently
  not render. The fallback is therefore not “exit”: the process keeps running
  hidden, and a second launch opens the window through the single-instance
  socket.
- A Unix socket in `$XDG_RUNTIME_DIR` is per-user, permission-protected and
  cleaned up at logout. It is the simplest way to open the existing window and
  prevent a second TDLib database owner.

## 4. Product decisions from the interview

| Topic | Decision |
|---|---|
| Durability | Must survive swipe/close, reboot/login, OS kill, screen off/Doze |
| Android FGS | Always on, visible ongoing notification |
| Linux model | Live process in tray + XDG autostart |
| Linux autostart default | Enabled by default; toggle in Settings |
| Linux start | Hidden in tray at login |
| Second Linux launch | Connects to the running process and opens its window |
| Linux notification display | Always, except the currently open chat when the window is visible |
| Hidden window + previously open chat | Not “open”; notify for it |
| Android with no accounts | Keep the service running |
| Notification logic location | Shared layer next to `ApiManager`, not in `App.kt` |
| No tray on Linux | Keep running hidden; second launch opens the window |
| Battery optimization | One prompt during onboarding, as today |
| Android FGS type | Keep `remoteMessaging` |
| Background scope | Sessions + notifications + outbox + file uploads/downloads |
| Lock-screen content | Show title and message body |
| Linux autostart setting | Stored in `AppSettings`, included in backup |
| Linux IPC | Unix socket in `XDG_RUNTIME_DIR` |
| Linux notification click | Opens the specific chat |
| Seen-unread persistence | No; start from the current state after restart |
| Uploads | Merge into the one persistent foreground service; separate upload progress notification |
| WorkManager | Keep as a recovery watchdog |
| Settings location | App Settings → Notifications |
| Linux click implementation | `notify-send --wait --action` |
| Delivery latency | Up to 5 seconds while the process is alive |
| OS limitations | Document and show in-app hints |
| Linux grouping | One notification per message, no replace |
| Test environment | Android emulator only; Linux manual verification unavailable locally |

## 5. Architecture

### 5.1 Shared notification coordinator

Create a headless coordinator in `shared` (suggested:
`shared/src/data/notifications/NotificationCoordinator.kt`). It owns the logic
currently embedded in `App.kt`:

- starts/stops with `ApiManager` (idempotent; safe across re-init);
- collects `ApiManager.dialogs` on the app scope;
- keeps an in-memory `seenUnread: Map<String, Int>`; first observation of a
  chat never notifies;
- notifies only on an unread increase;
- skips Saved Messages;
- checks server-side notification settings per account with a 60-second cache,
  exactly like today;
- checks `session.isDialogMuted`;
- skips the chat that is currently visible (see 5.2);
- calls the platform `showDesktopNotification(...)` with title, body,
  `accountId` and `providerDialogId`.

`App.kt` must stop collecting dialogs for notifications. It may keep the
in-app notice/banner behavior, but there must be exactly one OS-notification
producer.

`ApiManager.init()` should start the coordinator after accounts/sessions are
available; `ApiManager.shutdown()` stops it. Android’s service and the desktop
main therefore get notifications without Compose being mounted.

Suggested API:

```kotlin
object NotificationCoordinator {
    fun start()
    fun stop()
}
```

It must be safe to call `start()` twice and `stop()` before `start()`.

### 5.2 Visible chat and foreground state

Add a shared tracker (suggested:
`shared/src/data/notifications/VisibleChatTracker.kt`) with:
`accountId`, `providerDialogId`, `windowVisible`.

- `App.kt` updates the currently selected/open chat from `selectedDialog` and
  the `Route.Dialog` back stack.
- Android updates `windowVisible` from `ProcessLifecycleOwner`:
  foreground = true only between `onStart` and `onStop`.
- Linux updates `windowVisible` when the window is shown, hidden, minimized or
  closed to tray. A hidden window means no chat is considered open, so the
  previously selected chat still notifies.
- The coordinator suppresses a notification only when
  `windowVisible && openChat == thisChat`.
- On Android, keep the existing rule: if the app is visible and this chat is
  open, do not notify. If the app is backgrounded, notify even for the last
  open chat.

### 5.3 Platform notification contract

Extend the JVM/Android `showDesktopNotification` implementation so a click can
open a chat:

```kotlin
expect fun showDesktopNotification(
    title: String,
    body: String,
    accountId: String?,
    providerDialogId: String?,
    onOpen: (() -> Unit)? = null
)
```

- Android keeps using a `PendingIntent` that launches `MainActivity` with
  `NotificationExtras.AccountId` / `ProviderDialogId`; the callback is ignored.
- Linux passes an action to `notify-send`, reads the chosen action, shows the
  window, and publishes `ChatOpenHandler` with the account/dialog.
- If `providerDialogId` is null, the callback only shows the window.

A platform hook must allow the Linux notifier to show the window from a
background thread. Suggested actual:
`desktopApp` registers `DesktopWindowController.show()` at startup; the shared
code calls an expect `showAppWindow()` or the callback directly.

### 5.4 Android service

One persistent service, one process:

- Keep `ScrollixNotificationService` (rename only if it improves clarity; avoid
  a broad rename). It stays `remoteMessaging`, `START_STICKY`,
  `stopWithTask="false"`.
- `onCreate`/`onStartCommand` call `ApiManager.init()`; that starts sessions,
  outbox, connection retry and the shared coordinator.
- Merge `UploadService` into this service:
  - remove the separate `<service>` declaration and its start/stop calls;
  - move upload notification/progress and cancel handling into the main service;
  - `UploadActionReceiver` continues to target the main service;
  - user chose a **separate upload progress notification** while a transfer is
    active, in addition to the persistent connection notification.
- Keep the boot receiver for `BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`,
  `QUICKBOOT_POWERON` and the internal `RESTART_SERVICE` action.
- Keep the `AlarmManager` restart in `onTaskRemoved`.
- Keep `ScrollixSyncWorker` as a 15-minute watchdog, but:
  - remove the bogus `<service android:name=".ScrollixSyncWorker">` manifest
    entry;
  - keep `ExistingPeriodicWorkPolicy.KEEP` and the network constraint;
  - the worker calls `ApiManager.init()` and the service `start`.
- Do not stop the service when there are no accounts. The user chose “keep it
  always”.
- If `POST_NOTIFICATIONS` is denied, keep running but show the in-app hint.
- The service notification stays low-importance and ongoing. It is not
  cancellable by the app, but Android 13+ users may dismiss it; this is a
  documented limitation.

### 5.5 Linux process and tray

`desktopApp/src/main.kt` becomes a lifecycle-aware background app:

1. Parse `--background` / `--hidden`.
2. Acquire single-instance socket.
   - Path: `$XDG_RUNTIME_DIR/scrollix/scrollix.sock`, fallback
     `/tmp/scrollix-$UID.sock`.
   - Directory permissions `0700`, socket owned by the user.
   - If binding fails because the file exists: try connecting; an alive server
     receives `show`; a stale socket is unlinked and rebound.
   - A second instance sends `show\n`, waits briefly for `ok`, then exits 0.
3. Start providers and `ApiManager.init()` before creating the window so the
   coordinator runs even with `--background`.
4. Create the window hidden when `--background` is set; visible otherwise.
5. `onCloseRequest` hides the window (`isVisible = false`) instead of shutting
   down. It must not call `ApiManager.shutdown()`.
6. Tray Quit performs the real shutdown (`ApiManager.shutdown()`, cancel
   session scope, remove tray, exit).
7. If the tray is unavailable, keep the process running hidden. A second
   launch opens the window. Log a one-time warning; do not exit.
8. Add an explicit quit path when no tray is available, for example
   `scrollix --quit` sending `quit` over the socket, or a Quit item in the
   app’s overflow menu. The implementation must leave the user a way to stop
   the process.
9. Tray Open / notification action shows the window and brings it to front.
10. The tray unread badge continues to use `ApiManager.unreadCount`.

### 5.6 Linux autostart

Create `desktopApp/src/LinuxAutostart.kt`:

- Effective path:
  `$XDG_CONFIG_HOME/autostart/scrollix.desktop` (fallback
  `~/.config/autostart/scrollix.desktop`).
- Content:

```ini
[Desktop Entry]
Type=Application
Name=Scrollix
Comment=Keep Scrollix connected in the background
Exec=<launcher> --background
Terminal=false
X-GNOME-Autostart-enabled=true
StartupWMClass=com.mrboomdev.scrollix.MainKt
```

- The release launcher (`scrollix.sh`) should export its own absolute path, for
  example `SCROLLIX_LAUNCHER="$dir/scrollix.sh"`, so the autostart entry is
  stable. Fallbacks: `ProcessHandle.current().info().command()` and the Java
  command line.
- Quote `Exec` per Desktop Entry rules; never write a path with unescaped
  spaces or quotes.
- Re-write the entry when the executable path changes.
- Removing the toggle deletes the file.
- Default `startAtLogin = true`; the setting lives in `AppSettings` and is
  included in backup automatically.

### 5.7 Linux notifications

Update the JVM `showDesktopNotification` actual:

- Only on Linux; other OSes keep the no-op.
- Spawn:

```text
notify-send --app-name=Scrollix --action=open=Open --wait \
  --expire-time=<ms> <title> <body>
```

- `--action` implies `--wait`; read stdout on a background thread/coroutine.
  If the selected action is `open`, show the window and open the chat.
- Each message gets its own notification; do not use `replace-id` (user
  choice).
- Preserve the message text on the lock screen; no redaction.
- If `notify-send` is missing or exits with an error, log a warning once. Do
  not add a D-Bus library.
- Inherit the session environment; if `DBUS_SESSION_BUS_ADDRESS` is absent,
  try the conventional `unix:path=/run/user/<uid>/bus` once. Do this in the
  desktop process only, never from a system service.
- Keep the notification action limit small: one action (`Open`).

## 6. Settings

### 6.1 New fields

Add to `AppSettings`:

```kotlin
val startAtLogin: Boolean = true
```

- Included in `settings.json` and settings backup automatically.
- Old files decode with the default `true`.
- No `settingsVersion` bump is required because this is an additive field with
  a default. Add a decode test for a legacy file.

If Android needs a read-only background status, do not store it in
`AppSettings`; query it from the platform.

### 6.2 New Settings category

Add `SettingsCategory.Notifications` in
`shared/src/features/settings/SettingsScreen.kt`:

- title: “Notifications”
- description: “Background alerts and startup”
- keywords: `background`, `notifications`, `autostart`, `battery`, `service`
- icon: existing `notifications_icon`

Add `SettingsEntry` rows and matching `settingsAnchor(...)` calls, per the
repo invariant. Suggested rows:

| Row | Android | Linux |
|---|---|---|
| Background notifications | status only | status only |
| Background service | running/stopped, hint | running/stopped |
| Notification permission | open system settings | n/a |
| Battery optimization | open system settings | n/a |
| Start at login | n/a | switch |
| Notification tool | n/a | available/missing |
| Troubleshooting | force-stop/OEM text | tray/no-tray text |

Place the content in a new file, for example
`shared/src/features/settings/SettingsBackgroundContent.kt`. Do not reuse the
existing `SettingsNotificationsContent.kt`, which edits server-side account
settings under Accounts → Manage.

### 6.3 In-app hints

The user chose to document OS limitations and show hints:

- Android: after force-stop the app cannot restart itself; show that in
  Notifications settings and in Diagnostics.
- Android: OEM autostart/battery guidance for Xiaomi/Huawei/Samsung, plus the
  existing one-time battery-optimization prompt.
- Android: Android 13+ lets the user dismiss the ongoing service notification;
  explain that the service may still run.
- Linux: GNOME without AppIndicator has no tray; explain that a second launch
  reopens the window.
- Linux: notifications require a running notification daemon and `notify-send`.

## 7. Edge cases and invariants

- Exactly one notification producer. Remove the `App.kt` collector; otherwise
  users get duplicates.
- Initial sync after boot/restart must not notify for pre-existing unread
  messages. `seenUnread` starts empty and only a later increase notifies.
- Muted scopes and muted chats stay silent, as today.
- Saved Messages never notifies.
- A chat’s unread count dropping or staying equal never notifies.
- A deleted/removed account must not leave its unread entry forever; prune
  keys for accounts no longer in `ApiManager.accountState`.
- Notification settings lookups must not block the dialog collector. Keep the
  60-second per-account cache and tolerate failures.
- A hidden Linux window must not suppress notifications for the last open chat.
- A visible Android app with the same chat open must suppress its notification.
- The Android service must not start a second TDLib database. Linux must not
  launch a second process without the socket handshake.
- The Linux Unix socket must be user-private (`0700` directory, `0600` socket
  or equivalent).
- `notify-send` child processes must not leak when notifications are closed or
  expire.
- Upload progress notifications are separate from the persistent connection
  notification and must disappear when the upload finishes.
- Settings rows must be searchable through the existing `SettingsEntry` +
  `settingsAnchor` mechanism.
- Keep files under the 2000-line limit; new helpers go into new files.

## 8. File-level implementation plan

### Phase 1 — shared notification core

- `shared/src/data/notifications/NotificationCoordinator.kt` (new)
- `shared/src/data/notifications/VisibleChatTracker.kt` (new)
- `shared/src/App.kt`: remove the OS-notification collector; publish visible
  chat changes to the tracker.
- `shared/src/data/api/ApiManager.kt`: start/stop the coordinator and prune its
  seen map when accounts disappear.
- `shared/src/Platform.kt`: extend `showDesktopNotification` with `onOpen` if
  the platform contract needs it; add a show-window hook if necessary.
- `shared/test/NotificationCoordinatorTest.kt` (new): pure decision logic.

### Phase 2 — settings

- `shared/src/data/storage/AppSettings.kt`: add `startAtLogin`.
- `shared/src/features/settings/SettingsScreen.kt`: add category, entries,
  anchors, icon.
- `shared/src/features/settings/SettingsBackgroundContent.kt` (new).
- `shared/test/SettingsMigrationTest.kt` or a new decode test: legacy file gets
  `startAtLogin = true`.

### Phase 3 — Android

- `androidApp/src/ScrollixNotificationService.kt`: merge uploads; ensure
  `ApiManager.init()` and coordinator start.
- `androidApp/src/UploadService.kt`: remove or reduce to the upload state
  helper; move its notification to the main service.
- `androidApp/src/UploadActionReceiver.kt` (or current receiver): target the
  main service.
- `androidApp/src/ScrollixApplication.kt`: start the service, keep WorkManager
  watchdog.
- `androidApp/src/ScrollixSyncWorker.kt`: keep as watchdog; remove the
  incorrect manifest service entry.
- `androidApp/src/AndroidManifest.xml`: remove the `ScrollixSyncWorker`
  service entry and the `UploadService` entry; keep the notification service,
  boot receiver and permissions.
- `androidApp/src/MainActivity.kt`: update foreground/visible-chat tracking;
  keep the notification permission request.
- `shared/src@android/Platform.android.kt`: use the shared visible-chat
  tracker instead of the global “foreground” suppression; keep grouping and
  PendingIntent behavior.

### Phase 4 — Linux

- `desktopApp/src/main.kt`: `--background`, single-instance socket, start
  `ApiManager` before UI, close-to-tray, show/quit wiring.
- `desktopApp/src/SingleInstance.kt` (new): Unix socket server/client.
- `desktopApp/src/LinuxAutostart.kt` (new): write/remove the `.desktop` file.
- `desktopApp/src/DesktopTray.kt`: expose `show()`, keep unread badge, handle
  missing tray.
- `shared/src@jvm/Platform.jvm.kt`: implement action-based `notify-send`,
  window visibility tracking, and `isAppInForeground` based on actual window
  state.
- `scripts/release-linux.sh`: export `SCROLLIX_LAUNCHER` in the launcher script
  so autostart points at a stable executable.

## 9. Verification plan

### Automated

- Pure decision logic: first observation, increase, same, decrease, Saved
  Messages, muted scope, muted chat, visible chat, hidden window.
- Settings decode: old JSON without `startAtLogin` gets `true`.
- Autostart file generation: quoting, path replacement, removal.
- Socket path fallback and stale-socket handling (unit-level where possible).
- Existing `./kotlin test -m shared` and `./kotlin build -m desktopApp` remain
  green.

### Android emulator (available)

1. Install the debug APK and grant `POST_NOTIFICATIONS`.
2. Open the app; verify the ongoing “background connection” notification.
3. Send a message from another account/chat; verify a message notification
   appears, with the correct chat and text.
4. Open that chat; send another message; verify it is suppressed while the app
   is visible.
5. Swipe the app from recents; send a message; verify the notification still
   arrives within 5 seconds.
6. Reboot the emulator; verify the service starts and a message still arrives.
7. `adb shell dumpsys activity services` confirms the foreground service and
   `remoteMessaging` type.
8. Doze check: `adb shell dumpsys deviceidle force-idle`, send a message, allow
   the battery-optimization exemption, verify delivery is not lost (may be
   delayed).
9. Upload a file in the background; verify a separate progress notification and
   cancellation action.
10. Force-stop the app; verify it cannot auto-restart until manually opened,
    and that the in-app hint explains this.
11. Verify no duplicate notifications (one producer).

### Linux (manual; no desktop environment available locally)

- Close the window; process remains; tray icon remains.
- Send a message while hidden; notification appears.
- Click the notification action; window opens on the correct chat.
- Second launch while hidden: window opens, no second process, no TDLib lock.
- Log out and back in: hidden process starts automatically (autostart entry).
- Disable “Start at login”; entry is removed; re-enable; entry returns.
- GNOME without AppIndicator: process stays alive; second launch reopens the
  window.
- No `notify-send`: warning logged; no crash.
- Tray Quit exits; next login starts again if autostart is enabled.

### Acceptance criteria

- While the process is alive, delivery is normally under 5 seconds.
- Survives swipe/close and reboot/login on both platforms where the OS allows.
- No duplicate or stale notifications.
- Muted chats and the visible open chat stay silent.
- Linux notification click opens the exact chat.
- The user can always stop the Linux process (tray Quit, or the explicit
  no-tray quit path).
- The app explains force-stop, OEM, Android 13 notification dismissal and
  GNOME tray limitations instead of pretending they do not exist.

## 10. Risks and open implementation details

- **FGS semantics:** `remoteMessaging` is the chosen type, but its documented
  meaning is relaying messages between devices. F-Droid distribution avoids
  Play review; revisit if Play is added.
- **Android 13+ dismissal:** the ongoing notification can be hidden by the
  user; the service still runs. Do not claim guaranteed visibility.
- **OEM killers:** no standard API guarantees survival. Use the battery prompt,
  WorkManager watchdog and documentation.
- **GNOME tray:** AWT `SystemTray` may silently fail. The fallback is a hidden
  process reopened by a second launch; test on real GNOME.
- **`notify-send` action support:** not every notification daemon implements
  actions. On failure, log and keep the notification without a click.
- **Autostart executable path:** the release launcher must export its path. If
  the user moves the install directory, rewrite the entry on next launch.
- **Battery:** an always-on TDLib connection and file transfers cost battery.
  The user explicitly accepted the trade-off; no further toggle is planned.
- **Test account:** the Telegram test DC account is not currently available
  (test numbers are disabled). Android notification testing needs a working
  account/chat; this is an environment prerequisite, not a code dependency.
