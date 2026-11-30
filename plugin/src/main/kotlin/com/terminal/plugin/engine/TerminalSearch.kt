package com.terminal.plugin.engine

/** One hit in the scrollback: characters [start] until [end] of the line with [lineId]. */
data class SearchMatch(val lineId: Long, val start: Int, val end: Int)

object TerminalSearch {
    const val MAX_MATCHES = 2_000

    /** Case-insensitive plain-text matches, oldest first. Past [limit], the oldest ones are left out. */
    fun find(lines: List<TerminalLine>, query: String, limit: Int = MAX_MATCHES): List<SearchMatch> {
        if (query.length == 0) return emptyList()
        val newestFirst = ArrayList<SearchMatch>()
        var row = lines.size - 1
        while (row >= 0 && newestFirst.size < limit) {
            val line = lines[row]
            val inLine = ArrayList<SearchMatch>()
            var from = line.text.indexOf(query, 0, ignoreCase = true)
            while (from >= 0) {
                inLine.add(SearchMatch(line.id, from, from + query.length))
                from = line.text.indexOf(query, from + query.length, ignoreCase = true)
            }
            var i = inLine.size - 1
            while (i >= 0 && newestFirst.size < limit) newestFirst.add(inLine[i--])
            row--
        }
        newestFirst.reverse()
        return newestFirst
    }

    /**
     * Where [selected] is in [matches]. When it has scrolled out of the buffer or was redrawn, the next match
     * after it; with nothing selected, the newest. -1 when there are no matches.
     */
    fun indexOf(matches: List<SearchMatch>, selected: SearchMatch?): Int {
        if (matches.size == 0) return -1
        if (selected == null) return matches.size - 1
        val next = matches.indexOfFirst {
            it.lineId > selected.lineId || (it.lineId == selected.lineId && it.start >= selected.start)
        }
        return if (next < 0) matches.size - 1 else next
    }
}
