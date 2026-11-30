package com.terminal.plugin.engine

import java.io.File
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlin.concurrent.thread

/**
 * One long-lived shell process: `cd`, exports and shell variables persist between commands.
 *
 * Every [Listener] call arrives on a background thread. Output and command completion are delivered in
 * stream order by a single thread. Nothing is delivered after [close].
 */
class ShellSession(
    val runtime: ShellRuntime,
    private val directory: File,
    private val environment: Map<String, String>,
    private val listener: Listener,
) {
    interface Listener {
        fun onOutput(text: CharSequence)
        fun onCommandFinished(exitCode: Int, directory: String)

        /** The shell is gone: it exited, was killed, or never started ([error] explains why). */
        fun onExit(exitCode: Int?, error: String?)
    }

    private val nonce = UUID.randomUUID().toString().take(8)
    private val writer = Executors.newSingleThreadExecutor { task ->
        Thread(task, "cat-shell-writer").apply { isDaemon = true }
    }

    @Volatile private var process: Process? = null
    @Volatile private var input: OutputStream? = null
    @Volatile private var closed = false

    /** The shell's process id, or 0 until it has reported it. */
    @Volatile var pid: Int = 0
        private set

    fun start() {
        submit {
            val started = try {
                val builder = ProcessBuilder(runtime.command)
                    .directory(directory)
                    .redirectErrorStream(true)
                builder.environment().putAll(environment)
                builder.environment().putAll(runtime.environment)
                builder.start()
            } catch (e: Exception) {
                abort(e.message ?: "Could not start ${runtime.command.last()}")
                return@submit
            }
            process = started
            input = started.outputStream
            if (closed) {
                started.destroy()
                return@submit
            }
            read(started)
            // A trapped (not ignored) INT keeps the shell alive when a child is interrupted, while
            // children still start with the default disposition.
            write("${runtime.startup}\ntrap ':' INT\necho \"\u001ECAT$nonce:pid:\$\$\"\n")
        }
    }

    /** Run [command]. Its end is reported through [Listener.onCommandFinished]. */
    fun execute(command: String) {
        // One logical line: the shell has parsed the report before the command runs, so a command that reads
        // stdin cannot swallow it. Android's mksh exits on a syntax error even under `command eval`, so the
        // command is first parsed (never run) by a throwaway copy of the shell with `-n`.
        val word = shellQuote(command)
        val checker = runtime.command.joinToString(" ") { shellQuote(it) }
        // `(exit n) && :` hands the previous command's status back to `$?` without tripping `set -e`.
        val script = "$checker -n -c $word && { (exit \${__cat_status:-0}) && :; command eval $word; }; " +
            "__cat_status=\$?; echo \"\u001ECAT$nonce:done:\$__cat_status:\$PWD\"\n"
        submit { write(script) }
    }

    /** Send a line to whatever the running command is reading from stdin. */
    fun sendInput(line: String) {
        submit { write("$line\n") }
    }

    fun close() {
        if (closed) return
        closed = true
        process?.destroy() // also unblocks a writer stuck on a full pipe
        writer.shutdown()
    }

    private fun submit(task: () -> Unit) {
        try {
            writer.execute(task)
        } catch (_: RejectedExecutionException) {
            // Closed while the caller was submitting.
        }
    }

    private fun write(text: String) {
        val stream = input ?: return
        try {
            stream.write(text.toByteArray(Charsets.UTF_8))
            stream.flush()
        } catch (e: Exception) {
            abort(e.message ?: "Could not write to the shell")
        }
    }

    private fun abort(message: String) {
        if (closed) return
        close()
        listener.onExit(null, message)
    }

    private fun read(started: Process) {
        val scanner = MarkerScanner(
            nonce,
            onText = { if (!closed) listener.onOutput(it) },
            onMarker = { if (!closed) marker(it) },
        )
        val reader = thread(name = "cat-shell-reader", isDaemon = true) {
            try {
                InputStreamReader(started.inputStream, Charsets.UTF_8).use { stream ->
                    val buffer = CharArray(8_192)
                    while (!closed) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        scanner.feed(buffer, count)
                    }
                }
                scanner.flush()
            } catch (_: Exception) {
                // The stream is torn down when the process is destroyed.
            }
        }
        thread(name = "cat-shell-waiter", isDaemon = true) {
            val code = try {
                started.waitFor()
            } catch (_: InterruptedException) {
                return@thread
            }
            // A background job may hold the pipe open forever, so don't wait for end-of-stream.
            reader.join(300)
            if (!closed) {
                close()
                listener.onExit(code, null)
            }
        }
    }

    private fun marker(payload: String) {
        when {
            payload.startsWith("pid:") -> pid = payload.substring(4).trim().toIntOrNull() ?: 0
            payload.startsWith("done:") -> {
                val rest = payload.substring(5)
                listener.onCommandFinished(
                    rest.substringBefore(':').toIntOrNull() ?: -1,
                    rest.substringAfter(':', ""),
                )
            }
        }
    }
}

/** [text] as a single shell word. */
fun shellQuote(text: String): String {
    val escaped = text.replace("'", """'\''""")
    return "'$escaped'"
}
