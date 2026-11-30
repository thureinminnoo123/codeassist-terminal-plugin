package com.terminal.plugin.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.terminal.plugin.TerminalController
import com.terminal.plugin.TerminalTabs
import dev.ide.plugin.ui.UiContext

/**
 * The tool window body. The bottom sheet can be very short while the keyboard is open, so the header and then
 * the key row give up their space to the output.
 */
@Composable
internal fun TerminalPanel(controller: TerminalController, ctx: UiContext) {
    val colors = terminalColors()
    val full = controller.full
    if (full != null) {
        key(controller.number) { FullTerminalPanel(controller, full, ctx, colors) }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val showHeader = maxHeight >= 200.dp
        val showKeys = maxHeight >= 130.dp
        val showTabs = maxHeight >= 240.dp
        Column(
            Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (showHeader) HeaderBar(controller, ctx, colors)
            // On a shorter panel the tabs are reached through the menu instead.
            val tabs = controller.tabs
            if (tabs != null && tabs.all.size > 1 && showTabs && !controller.searchOpen) {
                TabStrip(tabs, colors)
            }
            if (!controller.searchOpen) SetupBanner(controller, colors)
            if (controller.searchOpen) SearchBar(controller, colors)
            controller.linkChoices?.let { choices ->
                LinkChooser(
                    choices,
                    ctx.projectPath,
                    colors,
                    onChoose = { controller.chooseLink(ctx, it) },
                    onDismiss = { controller.dismissLinkChoices() },
                )
            }
            // Keyed, so that each tab keeps its own scroll position.
            val outputModifier = Modifier.weight(1f).fillMaxWidth()
            key(controller.number) {
                val selectable = controller.selectableText
                if (selectable != null) {
                    SelectTextView(
                        selectable,
                        controller.fontSize,
                        colors,
                        onDone = { controller.closeTextSelection() },
                        modifier = outputModifier,
                    )
                } else {
                    TerminalOutput(
                        controller,
                        colors,
                        onLink = { controller.openLink(ctx, it) },
                        modifier = outputModifier,
                    )
                }
            }
            if (controller.running) ActivityStrip(controller, colors)
            // While searching, the output gets the room: the command keys go, and on a very short panel the
            // prompt does too.
            if (showKeys && !controller.searchOpen) {
                SuggestionRow(controller, colors)
                KeyRow(controller, colors)
            }
            if (showKeys || !controller.searchOpen) InputBar(controller, ctx, colors, showMenu = !showHeader)
        }
    }
}

/** Connects [TerminalPanel] to the running shell for as long as it is on screen. */
@Composable
internal fun LiveTerminalPanel(ctx: UiContext) {
    val controller = TerminalTabs.shared.active
    DisposableEffect(controller) {
        controller.attach()
        onDispose { controller.detach() }
    }
    DisposableEffect(controller, ctx.projectPath) {
        controller.open(ctx.projectPath, ctx.activeFilePath)
        onDispose { }
    }
    TerminalPanel(controller, ctx)
}
