package com.mrboomdev.scrollix

import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions
import kotlin.concurrent.thread

/**
 * Keeps one owner of the TDLib databases per graphical session. The first
 * process binds a Unix socket in XDG_RUNTIME_DIR; a later launch forwards
 * `show` (or `quit`) and exits before it can open a second session.
 */
object SingleInstance {
    private var server: ServerSocketChannel? = null
    private var listener: Thread? = null
    private var lockChannel: FileChannel? = null
    private var lock: FileLock? = null

    /** Sends [command] to a running process. False means nobody is listening. */
    fun send(command: String): Boolean {
        if (!isSupportedPlatform()) return false

        val path = socketPath()
        if (!Files.exists(path)) return false

        return runCatching {
            SocketChannel.open(StandardProtocolFamily.UNIX).use { channel ->
                channel.connect(UnixDomainSocketAddress.of(path))
                channel.write(ByteBuffer.wrap("$command\n".toByteArray()))

                val response = ByteBuffer.allocate(16)
                channel.read(response)
                true
            }
        }.getOrDefault(false)
    }

    /** Binds the socket and starts listening. False means another owner exists. */
    fun start(onShow: () -> Unit, onQuit: () -> Unit): Boolean {
        // Windows and other JVMs without Unix domain sockets keep the old
        // one-process-per-launch behavior instead of failing to start.
        if (!isSupportedPlatform()) return true

        val path = socketPath()

        Files.createDirectories(path.parent)
        runCatching {
            Files.setPosixFilePermissions(
                path.parent,
                PosixFilePermissions.fromString("rwx------")
            )
        }

        // The lock closes the race between two launches whose socket probe
        // happened before either process bound the socket. The OS releases it
        // automatically when the owner dies, so a crashed process never
        // blocks the next launch.
        val acquired = runCatching {
            val channel = FileChannel.open(
                lockPath(),
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE
            )
            val fileLock = channel.tryLock()

            if (fileLock == null) {
                channel.close()
                false
            } else {
                lockChannel = channel
                lock = fileLock
                true
            }
        }.getOrDefault(false)

        if (!acquired) {
            // The owner may still be starting. Give its socket a moment to
            // appear, then ask it to show the window instead of opening a
            // second TDLib session.
            for (attempt in 0 until 50) {
                if (send("show")) break
                Thread.sleep(100)
            }

            return false
        }

        // A previous process may have crashed without deleting its socket.
        // We own the lock now, so the file is stale.
        runCatching { Files.deleteIfExists(path) }

        val bound = runCatching {
            ServerSocketChannel.open(StandardProtocolFamily.UNIX).apply {
                bind(UnixDomainSocketAddress.of(path))
            }
        }.onFailure { exception ->
            println("Scrollix single instance: could not bind $path: ${exception.message}")
        }.getOrNull() ?: return false

        runCatching {
            Files.setPosixFilePermissions(
                path,
                PosixFilePermissions.fromString("rw-------")
            )
        }

        server = bound
        listener = thread(name = "scrollix-single-instance", isDaemon = true) {
            while (bound.isOpen) {
                val client = runCatching { bound.accept() }.getOrNull() ?: break

                client.use { channel ->
                    val input = ByteBuffer.allocate(64)
                    val read = runCatching { channel.read(input) }.getOrDefault(-1)
                    val command = if (read > 0) {
                        input.flip()
                        Charsets.UTF_8.decode(input).toString().trim()
                    } else {
                        ""
                    }

                    runCatching {
                        channel.write(ByteBuffer.wrap("ok\n".toByteArray()))
                    }

                    when (command) {
                        "show" -> onShow()
                        "quit" -> onQuit()
                    }
                }
            }
        }

        return true
    }

    fun close() {
        if (!isSupportedPlatform()) return

        runCatching { server?.close() }
        server = null
        listener = null

        // Remove the socket while the lock still protects it. Releasing the
        // lock first would let a new process bind the same path and then have
        // this process delete the fresh socket underneath it.
        runCatching { Files.deleteIfExists(socketPath()) }
        runCatching { lock?.release() }
        lock = null
        runCatching { lockChannel?.close() }
        lockChannel = null
    }

    private fun lockPath(): Path = socketPath().resolveSibling("scrollix.lock")

    private fun isSupportedPlatform(): Boolean =
        System.getProperty("os.name").orEmpty().startsWith("Linux", ignoreCase = true)

    private fun socketPath(): Path {
        val runtime = System.getenv("XDG_RUNTIME_DIR")
            ?.takeIf { value -> value.isNotBlank() }
            ?: System.getProperty("java.io.tmpdir")

        val user = System.getProperty("user.name")
            .orEmpty()
            .replace(Regex("[^A-Za-z0-9_.-]"), "_")

        return Paths.get(runtime, "scrollix-$user", "scrollix.sock")
    }
}
