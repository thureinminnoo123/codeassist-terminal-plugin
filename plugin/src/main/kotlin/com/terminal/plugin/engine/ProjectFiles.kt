package com.terminal.plugin.engine

import java.io.File
import java.nio.file.Files

/** [files] found for a link; [truncated] when the search stopped before covering the whole project. */
class FileSearch(val files: List<File>, val truncated: Boolean)

/** Finds a linked file anywhere in a project. Touches the file system, so call it off the main thread. */
object ProjectFiles {
    private val SKIPPED = setOf("build", ".gradle", ".git", ".platform", ".idea", "node_modules")
    private const val MAX_VISITED = 50_000
    const val MAX_RESULTS = 30

    /**
     * Every file under [root] whose path ends with [path]: a bare name (`MainActivity.kt`) or a partial path
     * (`ui/MainActivity.kt`). Whole segments only. Build output, tool directories and linked directories are
     * not searched. Shallower files come first.
     */
    fun find(root: File, path: String, maxVisited: Int = MAX_VISITED): FileSearch {
        var wanted = path
        while (wanted.startsWith("./")) wanted = wanted.substring(2)
        if (wanted.length == 0 || wanted.startsWith("/") || wanted.startsWith("~") || wanted.startsWith("$") ||
            wanted.split('/').any { it == ".." }
        ) {
            return FileSearch(emptyList(), false)
        }
        val name = wanted.substringAfterLast('/')
        val suffix = "/$wanted"
        val found = ArrayList<File>()
        // Breadth first, so a search cut short has still covered the shallow part of every module.
        val pending = ArrayDeque<File>()
        pending.addLast(root)
        var visited = 0
        while (pending.size > 0) {
            val children = pending.removeFirst().listFiles() ?: continue
            children.sortBy { it.name }
            for (child in children) {
                if (++visited > maxVisited) return FileSearch(found, true)
                if (child.isDirectory) {
                    if (child.name !in SKIPPED && !Files.isSymbolicLink(child.toPath())) pending.addLast(child)
                } else if (child.name == name && child.path.endsWith(suffix)) {
                    if (found.size == MAX_RESULTS) return FileSearch(found, true)
                    found.add(child)
                }
            }
        }
        return FileSearch(found, false)
    }
}
