package com.terminal.plugin.engine

/**
 * Splits the shell's output into ordinary text and the in-band control messages the session asks the shell to
 * echo. A message is `RS CAT <nonce> : payload \n`; the random nonce keeps program output from forging one.
 * Text is passed on immediately, including unterminated prompts such as `Name? `.
 */
class MarkerScanner(
    nonce: String,
    private val onText: (CharSequence) -> Unit,
    private val onMarker: (String) -> Unit,
) {
    private val prefix = "\u001ECAT$nonce:"
    private val held = StringBuilder()

    fun feed(buffer: CharArray, count: Int) {
        var plainStart = 0
        var i = 0
        while (i < count) {
            val c = buffer[i]
            // `length` rather than `isEmpty()`: on a StringBuilder that can bind to an API 35 method.
            if (held.length == 0) {
                if (c == prefix[0]) {
                    if (i > plainStart) onText(String(buffer, plainStart, i - plainStart))
                    held.append(c)
                }
                i++
                if (held.length > 0) plainStart = i
            } else if (held.length < prefix.length) {
                if (c == prefix[held.length]) {
                    held.append(c)
                    i++
                    plainStart = i
                } else {
                    flush()
                    plainStart = i // look at this character again as ordinary text
                }
            } else {
                i++
                plainStart = i
                if (c == '\n') {
                    val payload = held.substring(prefix.length)
                    held.setLength(0)
                    onMarker(payload)
                } else {
                    held.append(c)
                    if (held.length > MAX_MARKER) flush()
                }
            }
        }
        if (held.length == 0 && count > plainStart) onText(String(buffer, plainStart, count - plainStart))
    }

    /** Release anything held back as a possible message; call when the stream ends. */
    fun flush() {
        if (held.length > 0) {
            val text = held.toString()
            held.setLength(0)
            onText(text)
        }
    }

    private companion object {
        const val MAX_MARKER = 8_192
    }
}
