package com.mrboomdev.scrollix

import androidx.compose.ui.awt.ComposeWindow
import java.awt.EventQueue

/**
 * One owner for the Compose window. The tray, the notification action and a
 * second process all ask this object to reveal or hide the window instead of
 * touching AWT from their own threads.
 */
object DesktopWindowController {
    private var window: ComposeWindow? = null
    private var pendingShow = false

    fun attach(composeWindow: ComposeWindow) {
        window = composeWindow

        if (pendingShow) {
            pendingShow = false
            show()
        }
    }

    fun detach(composeWindow: ComposeWindow) {
        if (window === composeWindow) {
            window = null
        }
    }

    fun show() {
        val target = window
        if (target == null) {
            pendingShow = true
            return
        }

        pendingShow = false
        setDesktopWindowVisible(true)

        EventQueue.invokeLater {
            target.isVisible = true
            target.extendedState = target.extendedState and
                java.awt.Frame.ICONIFIED.inv()
            target.toFront()
            target.requestFocus()
        }
    }

    fun hide() {
        pendingShow = false
        window?.isVisible = false
        setDesktopWindowVisible(false)
    }
}
