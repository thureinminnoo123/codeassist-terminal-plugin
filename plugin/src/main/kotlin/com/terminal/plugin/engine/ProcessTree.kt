package com.terminal.plugin.engine

import java.io.File

/** Finds a shell's child processes through `/proc`, so they can be interrupted without a PTY. */
object ProcessTree {
    /** Every process descended from [root], excluding [root] itself. */
    fun descendants(root: Int, proc: File = File("/proc")): List<Int> {
        if (root <= 0) return emptyList()
        val children = HashMap<Int, MutableList<Int>>()
        proc.list()?.forEach { name ->
            val pid = name.toIntOrNull() ?: return@forEach
            val parent = try {
                parentOf(File(proc, "$name/stat").readText())
            } catch (_: Exception) {
                null // the process ended, or belongs to someone else
            } ?: return@forEach
            children.getOrPut(parent) { mutableListOf() }.add(pid)
        }
        val found = LinkedHashSet<Int>()
        val queue = ArrayDeque(listOf(root))
        while (queue.isNotEmpty()) {
            children[queue.removeFirst()]?.forEach { if (it != root && found.add(it)) queue.add(it) }
        }
        return found.toList()
    }

    /** The processor time [pid] has used so far, in clock ticks; 0 once it is gone. */
    fun cpuTicks(pid: Int, proc: File = File("/proc")): Long = try {
        // utime and stime are the 14th and 15th fields; the 3rd is the first after the name.
        val fields = File(proc, "$pid/stat").readText().substringAfterLast(')').trim().split(' ')
        (fields.getOrNull(11)?.toLongOrNull() ?: 0L) + (fields.getOrNull(12)?.toLongOrNull() ?: 0L)
    } catch (_: Exception) {
        0L
    }

    /** `pid (name) state ppid ...`, where the name itself may contain spaces and parentheses. */
    fun parentOf(stat: String): Int? =
        stat.substringAfterLast(')').trim().split(' ').getOrNull(1)?.toIntOrNull()
}
