package com.terminal.plugin.engine

enum class LineKind { OUTPUT, COMMAND, INFO, ERROR }

/** A run of identically styled characters; [style] is decoded with [TextStyleBits]. */
class StyleSpan(val start: Int, val end: Int, val style: Int)

/** One immutable row of the scrollback. A changed row is a new instance with the same [id]. */
class TerminalLine(
    val id: Long,
    val text: String,
    val kind: LineKind,
    val spans: List<StyleSpan> = emptyList(),
) {
    /** Approximate width in monospace cells (wide scripts counted double). */
    val columns: Int = text.length + text.count { it.code > 0x2E7F || it.code in 0x1000..0x109F }
}

class TerminalSnapshot(val lines: List<TerminalLine>, val version: Long, val columns: Int) {
    companion object { val EMPTY = TerminalSnapshot(emptyList(), 0, 0) }
}

/** Bit layout: foreground (9 bits, 0 = default, else palette index + 1), background (9 bits), flags. */
object TextStyleBits {
    const val BOLD = 1 shl 18
    const val DIM = 1 shl 19
    const val UNDERLINE = 1 shl 20
    const val INVERSE = 1 shl 21
    fun foreground(style: Int): Int = (style and 0x1FF) - 1
    fun background(style: Int): Int = ((style shr 9) and 0x1FF) - 1
}

/**
 * Thread-safe, bounded scrollback that understands the parts of a terminal stream that matter without a PTY:
 * newlines, carriage-return redraws, backspace, tabs, SGR colors and the erase sequences.
 */
class TerminalBuffer(
    private val maxLines: Int = 5_000,
    private val maxChars: Int = 1_000_000,
    private val maxLineLength: Int = 2_000,
) {
    private enum class State { TEXT, ESCAPE, CSI, OSC, OSC_ESCAPE, CHARSET }

    private companion object {
        // Spelled as codes: CodeAssist's preview interpreter can't parse these character literals.
        val ESC = 27.toChar()
        val BELL = 7.toChar()
        val BACKSPACE = 8.toChar()
        val DELETE = 127.toChar()
    }

    /** Called after every change, possibly from a background thread. */
    @Volatile var onChange: (() -> Unit)? = null

    private val lines = ArrayDeque<TerminalLine>()
    private var storedChars = 0
    private var nextId = 0L
    private var version = 0L

    // The line still being written.
    private var chars = CharArray(128)
    private var styles = IntArray(128)
    private var length = 0
    private var cursor = 0
    private var partial: TerminalLine? = null

    private var state = State.TEXT
    private var style = 0
    private val params = StringBuilder()

    // The public writers notify outside the lock. (`@Synchronized` rather than a `synchronized` block,
    // which CodeAssist's preview interpreter does not support.)

    fun append(text: CharSequence) {
        write(text)
        onChange?.invoke()
    }

    /** Add complete lines of the terminal's own (command echo, status), after finishing any partial line. */
    fun appendMessage(message: String, kind: LineKind) {
        writeMessage(message, kind)
        onChange?.invoke()
    }

    /** Ends a command's output: closes an unterminated line and drops colors it left switched on. */
    fun endOutput() {
        reset(discard = false)
        onChange?.invoke()
    }

    fun clear() {
        reset(discard = true)
        onChange?.invoke()
    }

    @Synchronized
    private fun write(text: CharSequence) {
        for (c in text) consume(c)
        version++
    }

    @Synchronized
    private fun writeMessage(message: String, kind: LineKind) {
        finishPartial()
        state = State.TEXT
        style = 0
        message.split('\n').forEach { part ->
            part.chunked(maxLineLength).ifEmpty { listOf("") }
                .forEach { push(TerminalLine(nextId++, it, kind)) }
        }
        version++
    }

    @Synchronized
    private fun reset(discard: Boolean) {
        if (discard) clearLocked() else finishPartial()
        state = State.TEXT
        style = 0
        version++
    }

    @Synchronized
    fun snapshot(): TerminalSnapshot {
        val copy = ArrayList<TerminalLine>(lines.size + 1)
        var columns = 0
        for (line in lines) {
            copy.add(line)
            if (line.columns > columns) columns = line.columns
        }
        if (length > 0) {
            val line = partial ?: buildLine().also { partial = it }
            copy.add(line)
            if (line.columns > columns) columns = line.columns
        }
        return TerminalSnapshot(copy, version, columns)
    }

    /** The newest [limit] characters of the scrollback as plain text. */
    fun plainText(limit: Int = 200_000): String {
        val all = snapshot().lines
        var size = 0
        var first = all.size
        while (first > 0 && size + all[first - 1].text.length + 1 <= limit) {
            first--
            size += all[first].text.length + 1
        }
        return all.subList(first, all.size).joinToString("\n") { it.text }
    }

    private fun consume(c: Char) {
        when (state) {
            State.TEXT -> text(c)
            State.ESCAPE -> state = when (c) {
                '[' -> {
                    params.setLength(0)
                    State.CSI
                }
                ']' -> State.OSC
                '(', ')' -> State.CHARSET
                else -> State.TEXT
            }
            State.CSI -> when {
                c in '@'..'~' -> {
                    csi(c)
                    state = State.TEXT
                }
                c == ESC -> state = State.ESCAPE
                c == '\n' -> {
                    state = State.TEXT
                    text(c)
                }
                params.length < 64 -> params.append(c)
            }
            State.OSC -> when (c) {
                BELL, '\n' -> state = State.TEXT
                ESC -> state = State.OSC_ESCAPE
            }
            State.OSC_ESCAPE -> state = if (c == '\\') State.TEXT else State.OSC
            State.CHARSET -> state = State.TEXT
        }
    }

    private fun text(c: Char) {
        when (c) {
            '\n' -> commit()
            '\r' -> cursor = 0
            BACKSPACE -> if (cursor > 0) cursor--
            '\t' -> repeat(8 - cursor % 8) { put(' ') }
            ESC -> state = State.ESCAPE
            else -> if (c >= ' ' && c != DELETE) put(c)
        }
    }

    private fun put(c: Char) {
        // Wrap very long lines, never between the halves of a surrogate pair.
        if (cursor >= maxLineLength - 1 && (cursor >= maxLineLength || Character.isHighSurrogate(c))) commit()
        if (cursor == chars.size) {
            chars = chars.copyOf(chars.size * 2)
            styles = styles.copyOf(styles.size * 2)
        }
        chars[cursor] = c
        styles[cursor] = style
        cursor++
        if (cursor > length) length = cursor
        partial = null
    }

    private fun csi(final: Char) {
        val values = params.split(';').map { it.toIntOrNull() ?: 0 }
        val first = values.firstOrNull() ?: 0
        when (final) {
            'm' -> sgr(values)
            'J' -> if (first == 2 || first == 3) clearLocked()
            'K' -> {
                when (first) {
                    0 -> length = minOf(length, cursor)
                    1 -> for (i in 0 until minOf(cursor, length)) {
                        chars[i] = ' '
                        styles[i] = 0
                    }
                    2 -> length = 0
                }
                partial = null
            }
            'C' -> repeat(first.coerceIn(1, 200)) { if (cursor < length) cursor++ else put(' ') }
            'D' -> cursor = (cursor - first.coerceAtLeast(1)).coerceAtLeast(0)
            'G' -> cursor = (first - 1).coerceIn(0, length)
        }
    }

    private fun sgr(values: List<Int>) {
        var i = 0
        while (i < values.size) {
            val v = values[i]
            when (v) {
                0 -> style = 0
                1 -> style = style or TextStyleBits.BOLD
                2 -> style = style or TextStyleBits.DIM
                4 -> style = style or TextStyleBits.UNDERLINE
                7 -> style = style or TextStyleBits.INVERSE
                22 -> style = style and (TextStyleBits.BOLD or TextStyleBits.DIM).inv()
                24 -> style = style and TextStyleBits.UNDERLINE.inv()
                27 -> style = style and TextStyleBits.INVERSE.inv()
                in 30..37 -> setForeground(v - 30)
                39 -> setForeground(-1)
                in 40..47 -> setBackground(v - 40)
                49 -> setBackground(-1)
                in 90..97 -> setForeground(v - 90 + 8)
                in 100..107 -> setBackground(v - 100 + 8)
                38, 48 -> {
                    var color = -1
                    when (values.getOrNull(i + 1)) {
                        5 -> {
                            color = values.getOrNull(i + 2)?.coerceIn(0, 255) ?: -1
                            i += 2
                        }
                        2 -> {
                            fun cube(n: Int) = ((values.getOrNull(i + n) ?: 0).coerceIn(0, 255) * 5 + 127) / 255
                            color = 16 + 36 * cube(2) + 6 * cube(3) + cube(4)
                            i += 4
                        }
                    }
                    if (v == 38) setForeground(color) else setBackground(color)
                }
            }
            i++
        }
    }

    private fun setForeground(index: Int) {
        style = (style and 0x1FF.inv()) or (index + 1)
    }

    private fun setBackground(index: Int) {
        style = (style and (0x1FF shl 9).inv()) or ((index + 1) shl 9)
    }

    private fun buildLine(): TerminalLine {
        var spans: MutableList<StyleSpan>? = null
        var start = 0
        for (i in 1..length) {
            if (i == length || styles[i] != styles[start]) {
                if (styles[start] != 0) {
                    (spans ?: mutableListOf<StyleSpan>().also { spans = it }).add(StyleSpan(start, i, styles[start]))
                }
                start = i
            }
        }
        return TerminalLine(nextId, String(chars, 0, length), LineKind.OUTPUT, spans ?: emptyList())
    }

    private fun commit() {
        val line = partial ?: buildLine()
        nextId++
        push(line)
        resetPartial()
    }

    private fun finishPartial() {
        if (length > 0) commit() else resetPartial()
    }

    private fun resetPartial() {
        length = 0
        cursor = 0
        partial = null
    }

    private fun push(line: TerminalLine) {
        lines.addLast(line)
        storedChars += line.text.length
        while (lines.size > maxLines || (storedChars > maxChars && lines.size > 1)) {
            storedChars -= lines.removeFirst().text.length
        }
    }

    private fun clearLocked() {
        lines.clear()
        storedChars = 0
        resetPartial()
        // Ids must never be reused, or a list keyed on them would treat new rows as old ones.
        nextId++
    }
}
