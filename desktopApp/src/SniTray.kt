package com.mrboomdev.scrollix

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A StatusNotifierItem tray for Wayland desktops.
 *
 * AWT's SystemTray speaks the old X11 XEmbed protocol, which Hyprland, sway and
 * GNOME do not expose even when waybar shows a tray. The helper script registers
 * a standard org.kde.StatusNotifierItem on the session bus and talks to this
 * process over stdin/stdout. It is only used when AWT reports no tray, so X11
 * desktops keep the native menu unchanged.
 */
internal class SniTray private constructor(
    private val process: Process,
    private val writer: BufferedWriter
) {
    private val closed = AtomicBoolean(false)

    fun setUnread(count: Int) {
        if (closed.get()) return
        runCatching {
            writer.write("unread ${count.coerceAtLeast(0)}")
            writer.newLine()
            writer.flush()
        }
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return

        runCatching {
            writer.write("quit")
            writer.newLine()
            writer.flush()
        }

        runCatching {
            if (!process.waitFor(500, TimeUnit.MILLISECONDS)) {
                process.destroy()
            }
        }
    }

    companion object {
        /**
         * Starts the helper and waits until it has registered itself. Returns
         * null when python3-gi or a StatusNotifierWatcher is missing, which
         * means the desktop really has no tray to attach to.
         */
        fun start(unread: Int, onOpen: () -> Unit, onQuit: () -> Unit): SniTray? {
            val script = extractHelper() ?: return null
            val process = runCatching {
                ProcessBuilder("python3", "-u", script.absolutePath, unread.toString())
                    .redirectErrorStream(false)
                    .start()
            }.getOrNull() ?: return null

            val ready = CountDownLatch(1)
            val lines = LinkedBlockingQueue<String>()

            Thread({
                runCatching {
                    BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line == "ready") ready.countDown()
                            lines.offer(line)
                        }
                    }
                }
            }, "scrollix-sni-tray").apply {
                isDaemon = true
                start()
            }

            if (!ready.await(3, TimeUnit.SECONDS)) {
                runCatching { process.destroy() }
                return null
            }

            val tray = SniTray(
                process = process,
                writer = BufferedWriter(OutputStreamWriter(process.outputStream))
            )

            Thread({
                while (true) {
                    val line = lines.poll(1, TimeUnit.SECONDS) ?: continue
                    when (line) {
                        "activate" -> onOpen()
                        "quit" -> {
                            onQuit()
                            return@Thread
                        }
                    }
                }
            }, "scrollix-sni-actions").apply {
                isDaemon = true
                start()
            }

            return tray
        }

        private fun extractHelper(): File? {
            val bytes = runCatching {
                DesktopTray::class.java.getResourceAsStream("/tray_helper.py")
                    ?.use { stream -> stream.readBytes() }
            }.getOrNull() ?: return null

            return runCatching {
                val file = File.createTempFile("scrollix-tray-", ".py")
                file.deleteOnExit()
                file.writeBytes(bytes)
                file
            }.getOrNull()
        }
    }
}
