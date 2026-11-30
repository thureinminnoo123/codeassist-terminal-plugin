package com.terminal.plugin.engine

import android.net.LocalSocket
import android.net.LocalSocketAddress
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Runs the adb server in the background and connects it to this device. The bundled adb can't start its own
 * daemon here, so the server is run as `adb nodaemon server`. Work runs one job at a time off the main
 * thread, and [report][Report] is called from that thread.
 */
object AdbConnector {
    fun interface Report {
        fun send(message: String, failed: Boolean)
    }

    enum class Result {
        CONNECTED,

        /** The server runs, but the phone accepted none of the ports; usually it isn't paired. */
        REFUSED,
        FAILED,
    }

    private val jobs = Executors.newSingleThreadExecutor { task ->
        Thread(task, "cat-adb").apply { isDaemon = true }
    }

    // Only touched on the jobs thread.
    private var server: Process? = null
    private val serverLog = ArrayDeque<String>()

    /** What stops adb from being used at all, or null when it can be. */
    fun problem(runtime: ShellRuntime?): String? {
        val prefix = runtime?.environment?.get("PREFIX") ?: return "Install the Linux tools first."
        return if (File(prefix, "bin/adb").isFile) null else "adb is not installed. Run: pkg install android-tools"
    }

    /** Tries each of [ports] until one gives a usable device. */
    fun connect(runtime: ShellRuntime, ports: List<Int>, report: Report, done: (Result) -> Unit) =
        job(report, { done(Result.FAILED) }) {
            done(tryConnect(runtime, ports, report))
        }

    private fun tryConnect(runtime: ShellRuntime, ports: List<Int>, report: Report): Result {
        if (!ensureServer(runtime, report)) return Result.FAILED
        var lastAnswer = ""
        for (port in ports) {
            val serial = "127.0.0.1:$port"
            lastAnswer = adb(runtime, "connect $serial")
            if (adb(runtime, "-s $serial get-state") == "device") {
                report.send("ADB connected to $serial.", false)
                report.send(
                    "When you finish, tap the red ADB button and turn Wireless debugging off.",
                    false,
                )
                return Result.CONNECTED
            }
            // Don't leave a half-made (offline or unauthorized) entry behind.
            adb(runtime, "disconnect $serial")
        }
        report.send("Could not connect. $lastAnswer", true)
        return Result.REFUSED
    }

    /** Pairs with the open "Pair device with pairing code" box. The code is never reported or kept. */
    fun pair(runtime: ShellRuntime, port: Int, code: String, report: Report, done: (paired: Boolean) -> Unit) {
        require(code.length == 6 && code.all { it in '0'..'9' }) // It becomes part of a shell command.
        job(report, { done(false) }) {
            var paired = false
            if (ensureServer(runtime, report)) {
                val answer = adb(runtime, "pair 127.0.0.1:$port $code")
                paired = answer.contains("Successfully paired")
                if (paired) {
                    report.send("Paired with this phone.", false)
                } else {
                    report.send("Pairing failed. ${answer.replace(code, "******")}", true)
                }
            }
            done(paired)
        }
    }

    /** Disconnects every device and stops the server, including one started by hand in a tab. */
    fun stop(runtime: ShellRuntime, report: Report, done: (stopped: Boolean) -> Unit) = job(report, { done(false) }) {
        if (listening()) {
            adb(runtime, "disconnect")
            adb(runtime, "kill-server")
        }
        server?.destroy()
        server = null
        val stopped = waitUntil(5_000) { !listening() }
        if (stopped) {
            report.send("ADB is disconnected and its server is stopped.", false)
        } else {
            report.send("The adb server is still running.", true)
        }
        done(stopped)
    }

    /**
     * Whether the running server has a usable device. Asks the server directly, so it starts no process.
     * Blocks briefly; call off the main thread.
     */
    fun hasDevice(): Boolean = try {
        openServer().use { socket ->
            socket.soTimeout = 1_000
            socket.getOutputStream().write("000chost:devices".toByteArray())
            val input = DataInputStream(socket.getInputStream())
            fun text(size: Int) = String(ByteArray(size).also { input.readFully(it) })
            if (text(4) != "OKAY") {
                false
            } else {
                val length = text(4).toIntOrNull(16) ?: 0
                text(length).lineSequence().any { it.substringAfter('\t', "") == "device" }
            }
        }
    } catch (_: IOException) {
        false
    }

    internal fun job(report: Report, failed: () -> Unit, work: () -> Unit) {
        jobs.execute {
            try {
                work()
            } catch (e: Exception) {
                report.send("ADB failed: ${e.message}", true)
                failed()
            }
        }
    }

    private fun ensureServer(runtime: ShellRuntime, report: Report): Boolean {
        if (listening()) return true
        report.send("Starting the adb server…", false)
        server?.destroy()
        synchronized(serverLog) { serverLog.clear() }
        val process = start(runtime, "nodaemon server")
        server = process
        // The server keeps writing; an unread pipe would eventually block it.
        thread(name = "cat-adb-server-log", isDaemon = true) {
            try {
                process.inputStream.bufferedReader().forEachLine { line ->
                    synchronized(serverLog) {
                        serverLog.addLast(line)
                        while (serverLog.size > 5) serverLog.removeFirst()
                    }
                }
            } catch (_: IOException) {
                // The server was stopped.
            }
        }
        if (waitUntil(15_000) { listening() }) return true
        val tail = synchronized(serverLog) { serverLog.joinToString("\n") }
        report.send("The adb server did not start.\n$tail", true)
        process.destroy()
        server = null
        return false
    }

    /** Runs the bootstrap's adb. [arguments] come only from this file and port numbers. */
    private fun start(runtime: ShellRuntime, arguments: String): Process {
        val builder = ProcessBuilder(runtime.command + listOf("-c", "exec adb $arguments"))
            .redirectErrorStream(true)
        builder.environment().putAll(runtime.environment)
        runtime.environment["HOME"]?.let { builder.directory(File(it)) }
        return builder.start()
    }

    /** One adb command's output, or an explanation when it doesn't finish. */
    internal fun adb(runtime: ShellRuntime, arguments: String, timeoutSeconds: Long = 20): String {
        val process = start(runtime, arguments)
        val output = StringBuffer()
        val reader = thread(isDaemon = true) {
            try {
                output.append(process.inputStream.bufferedReader().readText())
            } catch (_: IOException) {
                // Destroyed after a timeout.
            }
        }
        if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            process.destroy()
            return "adb did not answer in time."
        }
        reader.join(2_000)
        return output.toString().trim()
    }

    private fun listening(): Boolean = try {
        openServer().close()
        true
    } catch (_: IOException) {
        false
    }

    private fun openServer(): LocalSocket {
        val socket = LocalSocket()
        try {
            socket.connect(LocalSocketAddress(ShellRuntime.adbSocketPath, LocalSocketAddress.Namespace.FILESYSTEM))
        } catch (e: IOException) {
            socket.close()
            throw e
        }
        return socket
    }

    private fun waitUntil(timeoutMs: Long, condition: () -> Boolean): Boolean {
        val end = System.nanoTime() + timeoutMs * 1_000_000
        while (System.nanoTime() < end) {
            if (condition()) return true
            Thread.sleep(300)
        }
        return condition()
    }
}
