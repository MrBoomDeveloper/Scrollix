package com.mrboomdev.scrollix

import androidx.compose.foundation.LocalContextMenuRepresentation
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.launch
import java.awt.AWTEvent
import java.awt.EventQueue
import java.awt.Toolkit
import java.awt.event.InputEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import com.mrboomdev.scrollix.ui.components.ScrollixContextMenuRepresentation
import com.mrboomdev.scrollix.features.login.shutdownCaptchaBrowser
import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.diagnostics.CrashReports
import com.mrboomdev.scrollix.data.max.MaxIntegration
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.data.telegram.TelegramIntegration
import com.mrboomdev.scrollix.data.vk.VkIntegration

private var quitHandler: (() -> Unit)? = null
private var quitRequested = false

fun main(args: Array<String>) {
    val startHidden = args.any { argument ->
        argument == "--background" || argument == "--hidden"
    }

    if (args.any { argument -> argument == "--quit" }) {
        SingleInstance.send("quit")
        return
    }

    // A second launch is just a request to show the window of the process
    // that already owns the TDLib databases.
    if (SingleInstance.send("show")) return

    // Own the instance before providers open TDLib. If another process won
    // the race, this waits for its socket and asks it to show the window.
    val primary = SingleInstance.start(
        onShow = {
            EventQueue.invokeLater { DesktopWindowController.show() }
        },
        onQuit = {
            EventQueue.invokeLater {
                quitHandler?.invoke() ?: run { quitRequested = true }
            }
        }
    )

    if (!primary) {
        return
    }

    TelegramIntegration.init()
    MaxIntegration.init()
    VkIntegration.init()
    CrashReports.install()

    setDesktopShowWindowHandler { DesktopWindowController.show() }
    setDesktopStartAtLoginHandler { enabled -> LinuxAutostart.sync(enabled) }

    ApiManager.init()
    LinuxAutostart.sync(AppSettingsStore.state.value.startAtLogin)
    setDesktopWindowVisible(!startHidden)

    installHorizontalScrollSupport()

    application {
        val scope = rememberCoroutineScope()
        val windowState = rememberWindowState()

        val quit: () -> Unit = {
            DesktopWindowController.hide()
            DesktopTray.remove()
            setDesktopTrayAvailable(false)
            SingleInstance.close()
            quitHandler = null

            scope.launch {
                ApiManager.shutdown()
                shutdownCaptchaBrowser()
                exitApplication()
            }
        }

        quitHandler = quit

        LaunchedEffect(Unit) {
            if (quitRequested) {
                quitRequested = false
                quit()
            }
        }

        Window(
            // Escape is the desktop equivalent of a back press: App closes the
            // open overlay or pops the current route.
            onPreviewKeyEvent = { event ->
                when {
                    event.type != KeyEventType.KeyDown -> false

                    event.key == Key.Escape -> {
                        BackNavigation.requestBack()
                        true
                    }

                    KeyboardShortcuts.handle(
                        key = event.key,
                        ctrlOrMeta = event.isCtrlPressed || event.isMetaPressed,
                        shift = event.isShiftPressed,
                        alt = event.isAltPressed
                    ) -> true

                    else -> false
                }
            },

            // Closing the window must not stop the session: the tray process
            // is the notification listener. Quit in the tray menu is the real
            // shutdown.
            onCloseRequest = { DesktopWindowController.hide() },

            state = windowState,
            visible = !startHidden,
            title = "Scrollix"
        ) {
            LaunchedEffect(Unit) {
                DesktopWindowController.attach(window)
                setDesktopWindowVisible(!startHidden)

                // The tray mirrors the unread total and can reopen the window
                // or quit the process when the window is hidden behind apps.
                val trayAvailable = DesktopTray.install(
                    onOpen = { DesktopWindowController.show() },
                    onQuit = quit
                )

                if (!trayAvailable) {
                    println(
                        "Scrollix tray is unavailable; the process keeps running " +
                            "hidden. Launch Scrollix again to open the window, or " +
                            "run it with --quit to stop the background process."
                    )
                }

                setDesktopTrayAvailable(trayAvailable)
            }

            DisposableEffect(window) {
                val listener = object : WindowAdapter() {
                    override fun windowOpened(event: WindowEvent?) {
                        setDesktopWindowVisible(true)
                    }

                    override fun windowClosed(event: WindowEvent?) {
                        setDesktopWindowVisible(false)
                    }
                }

                window.addWindowListener(listener)

                onDispose {
                    window.removeWindowListener(listener)
                    DesktopWindowController.detach(window)
                    DesktopTray.remove()
                    setDesktopTrayAvailable(false)
                }
            }

            LaunchedEffect(windowState.isMinimized) {
                setDesktopWindowVisible(!windowState.isMinimized && window.isVisible)
            }

            LaunchedEffect(Unit) {
                ApiManager.unreadCount.collect { count ->
                    DesktopTray.setUnread(count)
                }
            }

            CompositionLocalProvider(
                LocalContextMenuRepresentation provides ScrollixContextMenuRepresentation
            ) {
                App()
            }
        }
    }
}

private fun installHorizontalScrollSupport() {
    val toolkit = Toolkit.getDefaultToolkit()
    if (toolkit.javaClass.name != "sun.awt.X11.XToolkit") return
    toolkit.systemEventQueue.push(HorizontalScrollEventQueue())
}

private class HorizontalScrollEventQueue : EventQueue() {
    override fun dispatchEvent(event: AWTEvent) {
        super.dispatchEvent(mapHorizontalScroll(event))
    }

    private fun mapHorizontalScroll(event: AWTEvent): AWTEvent {
        if (event !is MouseEvent || event.button < 4) {
            return event
        }

        return if (event.button < 6) {
            @Suppress("DEPRECATION")
            val modifiers = event.modifiers or InputEvent.SHIFT_DOWN_MASK

            MouseWheelEvent(
                event.component,
                MouseEvent.MOUSE_WHEEL,
                event.`when`,
                modifiers,
                event.x,
                event.y,
                0,
                false,
                MouseWheelEvent.WHEEL_UNIT_SCROLL,
                event.clickCount,
                if (event.button == 4) -1 else 1
            )
        } else {
            @Suppress("DEPRECATION")
            val modifiers = event.modifiers or (1 shl (8 + event.button))

            MouseEvent(
                event.component,
                event.id,
                event.`when`,
                modifiers,
                event.x,
                event.y,
                1,
                event.isPopupTrigger,
                event.button - 2
            )
        }
    }
}
