package com.terminal.plugin

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.terminal.plugin.engine.PtyTerminal

/**
 * The open terminals. Each has its own shell, scrollback and history, so a server can keep running in one while
 * commands are typed in another. Used from the main thread only.
 */
class TerminalTabs {
    private val tabs = mutableStateListOf<TerminalController>()
    private var lastNumber = 0

    val all: List<TerminalController> get() = tabs
    var active by mutableStateOf(create(null))
        private set
    val canAdd: Boolean get() = tabs.size < MAX_TABS

    fun add() {
        if (canAdd) active = create(active)
    }

    /** Opens a full (PTY) terminal, for editors and other full-screen programs. */
    fun addFull() {
        if (canAdd) active = create(active, PtyTerminal())
    }

    fun select(tab: TerminalController) {
        if (tab in tabs) active = tab
    }

    /** Ends [tab]'s shell and everything running in it. The last tab stays. */
    fun close(tab: TerminalController) {
        val index = tabs.indexOf(tab)
        if (index < 0 || tabs.size == 1) return
        tabs.removeAt(index)
        if (active === tab) active = tabs[index.coerceAtMost(tabs.lastIndex)]
        tab.dispose()
    }

    private fun create(like: TerminalController?, full: PtyTerminal? = null): TerminalController {
        val tab = TerminalController(++lastNumber, full)
        tab.tabs = this
        if (like != null) tab.copyPreferences(like)
        tabs.add(tab)
        return tab
    }

    companion object {
        /** The terminals of the running IDE. */
        val shared by lazy { TerminalTabs() }

        private const val MAX_TABS = 6
    }
}
