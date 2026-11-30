package com.terminal.plugin.engine

import java.io.File

class Candidate(val name: String, val isDirectory: Boolean)

/** The edited line, plus the choices left when more than one name fits. */
class Completion(val text: String, val cursor: Int, val candidates: List<Candidate>)

/** Tab completion for command names and paths. Touches the file system, so call it off the main thread. */
object Completer {
    private const val SPECIAL = " \t\\'\"`$&;|<>()*?[]#!{}"
    private const val SEPARATORS = " \t;|&<>("
    private const val MAX_CANDIDATES = 60
    private val BUILTINS = listOf("alias", "cd", "echo", "exit", "export", "pwd", "read", "set", "unset")

    fun complete(
        text: String,
        cursor: Int,
        directory: String,
        variables: Map<String, String>,
        searchPath: List<String>,
    ): Completion {
        val end = cursor.coerceIn(0, text.length)
        var start = 0
        var quote: Char? = null
        var i = 0
        while (i < end) {
            val c = text[i]
            when {
                c == '\\' && quote != '\'' -> i++
                quote != null -> if (c == quote) quote = null
                c == '\'' || c == '"' -> quote = c
                c in SEPARATORS -> start = i + 1
            }
            i++
        }
        val raw = text.substring(start, end)
        val word = unescape(raw)
        val before = text.substring(0, start).trimEnd()
        val isCommand = '/' !in word && quote == null && (before.isEmpty() || before.last() in ";|&(")

        val slash = word.lastIndexOf('/')
        val typedDirectory = word.substring(0, slash + 1)
        val prefix = word.substring(slash + 1)

        val matches: List<Candidate> = if (isCommand) {
            if (prefix.isEmpty()) {
                emptyList()
            } else {
                val names = sortedSetOf<String>()
                BUILTINS.filterTo(names) { it.startsWith(prefix) }
                searchPath.forEach { dir -> File(dir).list()?.filterTo(names) { it.startsWith(prefix) } }
                names.map { Candidate(it, false) }
            }
        } else {
            resolve(typedDirectory, directory, variables).listFiles().orEmpty()
                .filter { it.name.startsWith(prefix) && (prefix.startsWith(".") || !it.name.startsWith(".")) }
                .map { Candidate(it.name, it.isDirectory) }
                .sortedWith(compareBy<Candidate> { !it.isDirectory }.thenBy { it.name.lowercase() })
        }
        if (matches.isEmpty()) return Completion(text, end, emptyList())

        val single = matches.singleOrNull()
        val completed = single?.name ?: commonPrefix(matches.map { it.name })
        if (completed.length < prefix.length) return Completion(text, end, matches.take(MAX_CANDIDATES))

        // Keep what was typed up to the last slash (so "$HOME/" stays), and replace only the name.
        val keep = if (slash < 0) {
            if (raw.startsWith("'") || raw.startsWith("\"")) raw.take(1) else ""
        } else {
            raw.substring(0, raw.lastIndexOf('/') + 1)
        }
        var replacement = keep + escape(completed, quote)
        if (single != null) {
            replacement += if (single.isDirectory) "/" else "${quote ?: ""} "
        }
        val result = text.substring(0, start) + replacement + text.substring(end)
        return Completion(
            result,
            start + replacement.length,
            if (single != null) emptyList() else matches.take(MAX_CANDIDATES),
        )
    }

    /** Replace the word under the cursor with [candidate], chosen from the suggestions. */
    fun accept(text: String, cursor: Int, candidate: Candidate): Completion {
        val end = cursor.coerceIn(0, text.length)
        var start = end
        while (start > 0) {
            val c = text[start - 1]
            val escaped = start > 1 && text[start - 2] == '\\'
            if (!escaped && (c == '/' || c == '\'' || c == '"' || c in SEPARATORS)) break
            start--
        }
        val quote = openQuote(text.substring(0, end))
        val replacement = escape(candidate.name, quote) +
            if (candidate.isDirectory) "/" else "${quote ?: ""} "
        return Completion(
            text.substring(0, start) + replacement + text.substring(end),
            start + replacement.length,
            emptyList(),
        )
    }

    fun resolve(path: String, directory: String, variables: Map<String, String>): File {
        var expanded = path
        if (expanded.startsWith("~/")) expanded = (variables["HOME"] ?: "~") + expanded.substring(1)
        if (expanded.startsWith("$")) {
            val name = expanded.drop(1).removePrefix("{").takeWhile { it.isLetterOrDigit() || it == '_' }
            val value = variables[name]
            if (value != null) {
                expanded = value + expanded.substring(1).removePrefix("{").removePrefix(name).removePrefix("}")
            }
        }
        return when {
            expanded.isEmpty() -> File(directory)
            expanded.startsWith("/") -> File(expanded)
            else -> File(directory, expanded)
        }
    }

    private fun openQuote(text: String): Char? {
        var quote: Char? = null
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c == '\\' && quote != '\'' -> i++
                quote != null -> if (c == quote) quote = null
                c == '\'' || c == '"' -> quote = c
            }
            i++
        }
        return quote
    }

    private fun unescape(raw: String): String = buildString {
        val quoted = raw.startsWith("'") || raw.startsWith("\"")
        var i = if (quoted) 1 else 0
        while (i < raw.length) {
            if (!quoted && raw[i] == '\\' && i + 1 < raw.length) i++
            append(raw[i])
            i++
        }
    }

    private fun escape(name: String, quote: Char?): String = when (quote) {
        '\'' -> name.replace("'", "'\\''")
        '"' -> buildString {
            name.forEach {
                if (it in "\"\\$`") append('\\')
                append(it)
            }
        }
        else -> buildString {
            name.forEach {
                if (it in SPECIAL) append('\\')
                append(it)
            }
        }
    }

    private fun commonPrefix(names: List<String>): String {
        var prefix = names.first()
        for (name in names) prefix = prefix.commonPrefixWith(name)
        return prefix
    }
}
