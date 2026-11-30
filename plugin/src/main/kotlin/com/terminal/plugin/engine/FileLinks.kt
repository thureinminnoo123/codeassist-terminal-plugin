package com.terminal.plugin.engine

/** A `path[:line[:column]]` mention in a line of output; [line] and [column] are 1-based, 0 when absent. */
class FileLink(val start: Int, val end: Int, val path: String, val line: Int, val column: Int)

object FileLinks {
    private val TOKEN = Regex("[^\\s\"'()\\[\\]<>|,;=]+")
    private val PATH = Regex(
        "^(?:file://)?(.+?\\.(?:kt|kts|java|xml|toml|gradle|json|md|txt|pro|properties|c|h|cpp|py|sh|yml|yaml))" +
            "(?::(\\d{1,7}))?(?::(\\d{1,7}))?:?$",
    )

    fun find(text: String): List<FileLink> {
        if ('.' !in text) return emptyList()
        return TOKEN.findAll(text).mapNotNull { token ->
            val match = PATH.find(token.value) ?: return@mapNotNull null
            val path = match.groupValues[1]
            val line = match.groupValues[2].toIntOrNull() ?: 0
            // A bare file name with no line number is more often noise than a destination.
            if (line == 0 && '/' !in path) return@mapNotNull null
            if ("://" in path) return@mapNotNull null
            val end = token.range.first + token.value.removeSuffix(":").length
            FileLink(token.range.first, end, path, line, match.groupValues[3].toIntOrNull() ?: 0)
        }.toList()
    }

    /** The editor offset of a 1-based [line] and [column] in [content], counting CRLF as one character. */
    fun offsetOf(content: String, line: Int, column: Int): Int {
        val text = content.replace("\r\n", "\n")
        var offset = 0
        repeat((line - 1).coerceAtLeast(0)) {
            val next = text.indexOf('\n', offset)
            if (next < 0) return text.length
            offset = next + 1
        }
        val lineEnd = text.indexOf('\n', offset).let { if (it < 0) text.length else it }
        return (offset + (column - 1).coerceAtLeast(0)).coerceAtMost(lineEnd)
    }
}
