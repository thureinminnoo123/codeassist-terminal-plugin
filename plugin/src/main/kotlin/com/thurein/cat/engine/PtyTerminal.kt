package com.thurein.cat.engine

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.termux.terminal.TerminalBuffer
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.WcWidth
import com.termux.terminal.TerminalOutput
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlin.concurrent.thread

/**
 * A full terminal: bash on a real pseudo-terminal, with its screen kept by Termux's terminal emulator.
 *
 * The pseudo-terminal belongs to the `cat-pty` package, which is talked to through pipes: output arrives as it
 * is, and input goes in frames (see its source). The emulator is used from the main thread only.
 */
class PtyTerminal {
    /** Null until [start], which waits for the screen's size to be known. */
    var emulator: TerminalEmulator? = null
        private set

    /** Bumped when the screen needs to be drawn again. */
    var frame by mutableStateOf(0)
        private set

    var alive by mutableStateOf(false)
        private set

    /** 0 shows the live screen; negative values look back into the scrollback. */
    var topRow = 0
        private set

    /** Told on the main thread when the shell starts or ends. */
    var onAliveChanged: (Boolean) -> Unit = {}
    var onCopy: (String) -> Unit = {}
    var onPasteRequest: () -> Unit = {}

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val writer = Executors.newSingleThreadExecutor { task ->
        Thread(task, "cat-pty-writer").apply { isDaemon = true }
    }
    private var process: Process? = null
    @Volatile private var input: OutputStream? = null
    private var columns = 0
    private var rows = 0
    private var closed = false
    private var generation = 0

    private val output = object : TerminalOutput() {
        override fun write(data: ByteArray, offset: Int, count: Int) = sendBytes(data.copyOfRange(offset, offset + count))
        override fun titleChanged(oldTitle: String?, newTitle: String?) = Unit
        override fun onCopyTextToClipboard(text: String?) {
            if (text != null) onCopy(text)
        }

        override fun onPasteTextFromClipboard() = onPasteRequest()
        override fun onBell() = Unit
        override fun onColorsChanged() = redraw()
    }

    // The emulator only asks this for the cursor style and for logging. Its session is never used.
    private val client = object : TerminalSessionClient {
        override fun onTextChanged(changedSession: TerminalSession?) = Unit
        override fun onTitleChanged(changedSession: TerminalSession?) = Unit
        override fun onSessionFinished(finishedSession: TerminalSession?) = Unit
        override fun onCopyTextToClipboard(session: TerminalSession?, text: String?) = Unit
        override fun onPasteTextFromClipboard(session: TerminalSession?) = Unit
        override fun onBell(session: TerminalSession?) = Unit
        override fun onColorsChanged(session: TerminalSession?) = Unit
        override fun onTerminalCursorStateChange(state: Boolean) = Unit
        override fun getTerminalCursorStyle(): Int = 0
        override fun logError(tag: String?, message: String?) = Unit
        override fun logWarn(tag: String?, message: String?) = Unit
        override fun logInfo(tag: String?, message: String?) = Unit
        override fun logDebug(tag: String?, message: String?) = Unit
        override fun logVerbose(tag: String?, message: String?) = Unit
        override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) = Unit
        override fun logStackTrace(tag: String?, e: Exception?) = Unit
    }

    /** Starts a shell, or does nothing when one is running. [environment] is what the shell inherits. */
    fun start(runtime: ShellRuntime, directory: File, environment: Map<String, String>, columns: Int, rows: Int) {
        if (closed || alive || emulator != null) return
        this.columns = columns
        this.rows = rows
        val screen = TerminalEmulator(output, columns, rows, SCROLLBACK_ROWS, client)
        emulator = screen
        val prefix = runtime.environment["PREFIX"].orEmpty()
        val started = try {
            // runtime.command is the system linker followed by bash.
            val builder = ProcessBuilder(
                runtime.command.first(), "$prefix/bin/cat-pty", "-r", "$rows", "-c", "$columns", "--",
                "$prefix/bin/bash", "-l",
            ).directory(directory).redirectErrorStream(true)
            builder.environment().putAll(environment)
            builder.environment().putAll(runtime.environment)
            builder.environment()["TERM"] = "xterm-256color"
            builder.environment()["COLORTERM"] = "truecolor"
            builder.start()
        } catch (e: IOException) {
            print("Could not start the terminal: ${e.message}\r\n")
            return
        }
        process = started
        input = started.outputStream
        alive = true
        onAliveChanged(true)
        read(started, ++generation)
    }

    private fun read(started: Process, mine: Int) {
        thread(name = "cat-pty-reader", isDaemon = true) {
            val buffer = ByteArray(8_192)
            try {
                val stream = started.inputStream
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    // Waiting for the screen to take it keeps a flood of output from piling up.
                    val taken = CountDownLatch(1)
                    main.post {
                        if (mine == generation && !closed) show(buffer, count)
                        taken.countDown()
                    }
                    taken.await()
                }
            } catch (_: IOException) {
                // The process was destroyed.
            }
            val status = try {
                started.waitFor()
            } catch (_: InterruptedException) {
                -1
            }
            main.post {
                if (mine != generation || closed) return@post
                alive = false
                input = null
                print("\r\n[Shell ended ($status). Use Restart in the menu.]\r\n")
                onAliveChanged(false)
            }
        }
    }

    private fun show(bytes: ByteArray, count: Int) {
        val screen = emulator ?: return
        screen.append(bytes, count)
        // Looking at the scrollback, the same lines stay in view while new ones arrive.
        if (topRow != 0) {
            topRow = (topRow - screen.scrollCounter).coerceAtLeast(-screen.screen.activeTranscriptRows)
        }
        screen.clearScrollCounter()
        redraw()
    }

    private fun print(text: String) {
        val bytes = text.toByteArray()
        show(bytes, bytes.size)
    }

    private fun redraw() {
        frame++
    }

    fun resize(columns: Int, rows: Int) {
        val screen = emulator ?: return
        if (columns == this.columns && rows == this.rows) return
        this.columns = columns
        this.rows = rows
        screen.resize(columns, rows)
        topRow = 0
        send('R', byteArrayOf((rows shr 8).toByte(), rows.toByte(), (columns shr 8).toByte(), columns.toByte()))
        redraw()
    }

    /** Types [text] at the terminal. */
    fun type(text: String) {
        if (text.length == 0) return
        scrollToEnd()
        sendBytes(text.toByteArray(Charsets.UTF_8))
    }

    /** Pastes, telling programs that asked for it that this is a paste rather than typing. */
    fun paste(text: String) {
        scrollToEnd()
        emulator?.paste(text)
    }

    fun scrollToEnd() {
        if (topRow != 0) {
            topRow = 0
            redraw()
        }
    }

    /** Moves by [lines], negative for older ones. Full-screen programs get wheel or arrow keys instead. */
    fun scroll(lines: Int) {
        val screen = emulator ?: return
        if (lines == 0) return
        val older = lines < 0
        when {
            screen.isMouseTrackingActive -> repeat(kotlin.math.abs(lines)) {
                val button = if (older) TerminalEmulator.MOUSE_WHEELUP_BUTTON else TerminalEmulator.MOUSE_WHEELDOWN_BUTTON
                screen.sendMouseEvent(button, 1, 1, true)
            }
            screen.isAlternateBufferActive -> {
                val letter = if (older) 'A' else 'B'
                val arrow = if (screen.isCursorKeysApplicationMode) "\u001bO$letter" else "\u001b[$letter"
                sendBytes(arrow.repeat(kotlin.math.abs(lines)).toByteArray())
            }
            else -> {
                topRow = (topRow + lines).coerceIn(-screen.screen.activeTranscriptRows, 0)
                redraw()
            }
        }
    }

    /** The cells one screen row gives to a link: columns [from] until [to]. */
    class LinkSpan(val link: FileLink, val row: Int, val from: Int, val to: Int)

    private var spans: List<LinkSpan> = emptyList()
    private var spansFrame = -1
    private var spansTop = 0

    /**
     * Where the file links on the screen are. A long path wraps on a narrow screen, so wrapped rows are read as
     * one line, including the few that may be just above or below the screen.
     */
    fun linkSpans(): List<LinkSpan> {
        val screen = emulator ?: return emptyList()
        if (frame == spansFrame && topRow == spansTop) return spans
        val lines = screen.screen
        val oldest = -lines.activeTranscriptRows
        val newest = rows - 1
        var start = topRow.coerceAtLeast(oldest)
        var reach = WRAP_REACH
        while (reach-- > 0 && start > oldest && lines.getLineWrap(start - 1)) start--
        val found = ArrayList<LinkSpan>()
        while (start <= newest && start < topRow + rows) {
            var end = start
            while (end < newest && end - start < WRAP_REACH * 2 && lines.getLineWrap(end)) end++
            findInLine(lines, start, end, found)
            start = end + 1
        }
        spans = found
        spansFrame = frame
        spansTop = topRow
        return found
    }

    private fun findInLine(lines: TerminalBuffer, start: Int, end: Int, into: MutableList<LinkSpan>) {
        val text = StringBuilder()
        // The text position at which each row begins.
        val begins = IntArray(end - start + 1)
        for (line in start..end) {
            begins[line - start] = text.length
            text.append(lines.getSelectedText(0, line, columns, line))
        }
        for (link in FileLinks.find(text.toString())) {
            for (line in start..end) {
                val begin = begins[line - start]
                val next = if (line < end) begins[line - start + 1] else text.length
                val first = maxOf(link.start, begin)
                val last = minOf(link.end, next)
                val row = line - topRow
                if (first >= last || row < 0 || row >= rows) continue
                val from = cellsIn(text, begin, first)
                into.add(LinkSpan(link, row, from, from + cellsIn(text, first, last)))
            }
        }
    }

    /** How many cells the characters from [start] until [end] take; some take two, some none. */
    private fun cellsIn(text: CharSequence, start: Int, end: Int): Int {
        var cells = 0
        var at = start
        while (at < end) {
            val code = Character.codePointAt(text, at)
            cells += WcWidth.width(code).coerceAtLeast(0)
            at += Character.charCount(code)
        }
        return cells
    }

    /** The file link at a screen cell. */
    fun linkAt(column: Int, row: Int): FileLink? =
        linkSpans().firstOrNull { it.row == row && column >= it.from && column < it.to }?.link

    /** Cells of one buffer line, negative lines being scrollback: columns [from] until [to]. */
    class Cells(val line: Int, val from: Int, val to: Int)

    /** One search result; it has more than one part when it wraps. */
    class Match(val parts: List<Cells>)

    /** Every place [query] appears in the scrollback and screen, oldest first, ignoring case. */
    fun find(query: String): List<Match> {
        val screen = emulator ?: return emptyList()
        if (query.length == 0) return emptyList()
        val lines = screen.screen
        val newest = rows - 1
        val found = ArrayList<Match>()
        var start = -lines.activeTranscriptRows
        while (start <= newest) {
            var end = start
            while (end < newest && end - start < SEARCH_WRAP && lines.getLineWrap(end)) end++
            val text = StringBuilder()
            val begins = IntArray(end - start + 1)
            for (line in start..end) {
                begins[line - start] = text.length
                text.append(lines.getSelectedText(0, line, columns, line))
            }
            var at = text.indexOf(query, 0, ignoreCase = true)
            while (at >= 0) {
                val stop = at + query.length
                val parts = ArrayList<Cells>()
                for (line in start..end) {
                    val begin = begins[line - start]
                    val next = if (line < end) begins[line - start + 1] else text.length
                    val first = maxOf(at, begin)
                    val last = minOf(stop, next)
                    if (first >= last) continue
                    val from = cellsIn(text, begin, first)
                    parts.add(Cells(line, from, from + cellsIn(text, first, last)))
                }
                found.add(Match(parts))
                at = text.indexOf(query, stop, ignoreCase = true)
            }
            start = end + 1
        }
        return found
    }

    /** Scrolls so that buffer line [line] is near the middle of the screen. */
    fun reveal(line: Int) {
        val screen = emulator ?: return
        topRow = (line - rows / 2).coerceIn(-screen.screen.activeTranscriptRows, 0)
        redraw()
    }

    /** The scrollback and screen as plain text. */
    fun text(): String = emulator?.screen?.transcriptText.orEmpty()

    /** Ends the shell and what runs on the terminal. */
    private fun hangUp() {
        val old = process ?: return
        process = null
        input = null
        // Ending its input makes cat-pty hang the terminal up; destroying is the fallback.
        thread(isDaemon = true) {
            try {
                old.outputStream.close()
            } catch (_: IOException) {
                // Already gone.
            }
            Thread.sleep(3_000)
            old.destroy()
        }
    }

    /** Forgets the screen; the next [start] opens a new shell. */
    fun reset() {
        generation++
        hangUp()
        emulator = null
        topRow = 0
        alive = false
        onAliveChanged(false)
        redraw()
    }

    fun close() {
        if (closed) return
        closed = true
        hangUp()
        writer.shutdown()
    }

    private fun sendBytes(bytes: ByteArray) {
        var at = 0
        while (at < bytes.size) {
            val end = minOf(bytes.size, at + MAX_FRAME)
            send('D', bytes.copyOfRange(at, end))
            at = end
        }
    }

    private fun send(type: Char, payload: ByteArray) {
        val stream = input ?: return
        try {
            writer.execute {
                try {
                    stream.write(byteArrayOf(type.code.toByte(), (payload.size shr 8).toByte(), payload.size.toByte()))
                    stream.write(payload)
                    stream.flush()
                } catch (_: IOException) {
                    // The shell has ended; the reader reports it.
                }
            }
        } catch (_: RejectedExecutionException) {
            // Closed.
        }
    }

    companion object {
        private const val WRAP_REACH = 4
        private const val SEARCH_WRAP = 40
        private const val SCROLLBACK_ROWS = 2_000
        private const val MAX_FRAME = 32_000

        const val INSTALL_COMMAND = "pkg update && pkg install -y cat-pty"

        /** Whether [INSTALL_COMMAND] is what is missing: the Linux tools are there, the package isn't. */
        fun canInstall(runtime: ShellRuntime?): Boolean {
            val prefix = runtime?.environment?.get("PREFIX") ?: return false
            return !File(prefix, "bin/cat-pty").isFile
        }

        /** What stops a full terminal from starting, or null. */
        fun problem(runtime: ShellRuntime?): String? {
            val prefix = runtime?.environment?.get("PREFIX") ?: return "Install the Linux tools first."
            return if (File(prefix, "bin/cat-pty").isFile) {
                null
            } else {
                "The full terminal needs a small package. Run: pkg update && pkg install -y cat-pty"
            }
        }
    }
}
