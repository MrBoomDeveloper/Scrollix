package com.mrboomdev.scrollix

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Owns `$XDG_CONFIG_HOME/autostart/scrollix.desktop`. The entry starts the
 * process hidden in the tray, so logging in keeps notifications flowing even
 * when the user never opens the window.
 */
object LinuxAutostart {
    fun sync(enabled: Boolean) {
        if (!System.getProperty("os.name").orEmpty().startsWith("Linux", ignoreCase = true)) {
            return
        }

        val target = autostartFile()

        if (!enabled) {
            runCatching { Files.deleteIfExists(target) }
            return
        }

        val command = launchCommand()
        if (command == null) {
            println("Scrollix autostart: launcher path is unknown; no login entry was written")
            return
        }

        runCatching {
            Files.createDirectories(target.parent)
            Files.writeString(target, desktopEntry(command))
        }.onFailure { exception ->
            println("Scrollix autostart: could not write $target: ${exception.message}")
        }
    }

    internal fun desktopEntry(command: List<String>): String = buildString {
        appendLine("[Desktop Entry]")
        appendLine("Type=Application")
        appendLine("Name=Scrollix")
        appendLine("Comment=Keep Scrollix connected in the background")
        appendLine("Exec=${command.joinToString(" ") { argument -> quote(argument) }} --background")
        appendLine("Terminal=false")
        appendLine("X-GNOME-Autostart-enabled=true")
        appendLine("StartupWMClass=com.mrboomdev.scrollix.MainKt")
    }

    private fun autostartFile(): Path {
        val config = System.getenv("XDG_CONFIG_HOME")
            ?.takeIf { value -> value.isNotBlank() }
            ?: Paths.get(System.getProperty("user.home"), ".config").toString()

        return Paths.get(config, "autostart", "scrollix.desktop")
    }

    private fun launchCommand(): List<String>? {
        // The release launcher exports its own absolute path. This is the only
        // stable answer when the app is started through a shell script.
        System.getenv("SCROLLIX_LAUNCHER")
            ?.takeIf { value -> value.isNotBlank() }
            ?.let { launcher -> return listOf(launcher) }

        val appPath = System.getProperty("jpackage.app-path")
            ?.takeIf { value -> value.isNotBlank() }
        if (appPath != null) return listOf(appPath)

        // A release JAR runs with a single classpath entry. A development
        // run has many, and there is no single executable to point at.
        val classPath = System.getProperty("java.class.path").orEmpty()
        if (!classPath.contains(File.pathSeparator) && classPath.endsWith(".jar")) {
            val java = ProcessHandle.current().info().command().orElse("java")
            return listOf(java, "-jar", classPath)
        }

        return null
    }

    /**
     * Desktop Entry Exec quoting: backslash, quote, backtick and dollar are the
     * characters that change meaning inside the quoted argument.
     */
    private fun quote(value: String): String = buildString {
        append('"')

        value.forEach { char ->
            when (char) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '`' -> append("\\`")
                '$' -> append("\\$")
                else -> append(char)
            }
        }

        append('"')
    }
}
