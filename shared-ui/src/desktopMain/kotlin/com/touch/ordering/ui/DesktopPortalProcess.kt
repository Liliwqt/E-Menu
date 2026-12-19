package com.touch.ordering.ui

import java.awt.Desktop
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal class DesktopPortalProcess private constructor(private val child: Process) : Closeable {
    private val input: BufferedReader = child.inputStream.bufferedReader()
    private val output: BufferedWriter = child.outputStream.bufferedWriter()
    private val events = Channel<String>(16)
    val isAlive: Boolean get() = child.isAlive

    init {
        // A blocking process pipe must not defeat the startup timeout in the Swing coroutine.
        thread(name = "e-menu-portal-output", isDaemon = true) {
            try {
                input.use { reader ->
                    reader.lineSequence().forEach {
                        if (!events.trySend(it).isSuccess) throw IllegalStateException("Portal output overflow")
                    }
                }
                events.close()
            } catch (e: Exception) {
                events.close(e)
            }
        }
    }

    private fun write(value: String) {
        output.write(value)
        output.newLine()
        output.flush()
    }

    fun tell(action: String, uid: String? = null, requestId: String? = null) {
        runCatching {
            write(buildJsonObject {
                put("action", action)
                if (uid != null) put("uid", uid)
                if (requestId != null) put("requestId", requestId)
            }.toString())
        }
    }

    suspend fun read(): kotlinx.serialization.json.JsonObject? {
        val event = events.receiveCatching()
        event.exceptionOrNull()?.let { throw it }
        val line = event.getOrNull() ?: return null
        return readPortalMessage(line) ?: error("Invalid portal response")
    }

    override fun close() {
        tell("close")
        runCatching { output.close() }
        if (!child.waitFor(2, TimeUnit.SECONDS)) child.destroyForcibly()
        events.close()
        // The reader owns the stdout pipe. Closing it here could wait on its blocking read
        // if a WebKit descendant still held the descriptor after the portal worker stopped.
    }

    companion object {
        fun open(fixturePort: Int?): DesktopPortalProcess {
            val executable = System.getProperty("jpackage.app-path")?.let { Path.of(it) }
                ?: Path.of(ProcessHandle.current().info().command().orElseThrow())
            val base = when (executable.fileName.toString()) {
                "E-Menu" -> listOf(executable.toString())
                "java", "java.exe" -> listOf(
                    executable.toString(), "-cp", System.getProperty("java.class.path"), "com.touch.ordering.ui.DesktopKt"
                )
                else -> error("Unsupported desktop launcher")
            }
            val launcher = ProcessBuilder(base + PORTAL_WORKER_ARG)
                .redirectError(if (fixturePort != null) ProcessBuilder.Redirect.INHERIT else ProcessBuilder.Redirect.DISCARD)
            // This is a new app invocation, not the current jpackage launcher's internal execve.
            // Inheriting its restart marker can make jpackage parse app arguments as JVM options.
            launcher.environment().remove("_JPACKAGE_LAUNCHER")
            val child = launcher.start()
            val connection = DesktopPortalProcess(child)
            try {
                connection.write(buildJsonObject {
                    fixturePort?.let { put("fixturePort", it) }
                }.toString())
                return connection
            } catch (e: Exception) {
                connection.close()
                throw e
            }
        }
    }
}

internal suspend fun openSystemPortal(uri: URI): Boolean = runInterruptible(Dispatchers.IO) {
    runCatching {
        check(Desktop.isDesktopSupported())
        Desktop.getDesktop().apply { check(isSupported(Desktop.Action.BROWSE)) }.browse(uri)
    }.isSuccess
}


/** Use Ubuntu's normal URL association; no shell, no custom protocol, and no second dispatcher. */
internal suspend fun openLinuxFallbackPortal(uri: URI): Boolean = runInterruptible(Dispatchers.IO) {
    runCatching {
        check(uri.scheme == "https" || (uri.scheme == "http" && uri.host == "127.0.0.1"))
        val opener = ProcessBuilder("/usr/bin/xdg-open", uri.toASCIIString())
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        // Some default browsers stay in the foreground. A still-running opener has already
        // accepted the request; do not launch it a second time through another dispatcher.
        !opener.waitFor(8, TimeUnit.SECONDS) || opener.exitValue() == 0
    }.getOrDefault(false)
}
