package com.terminal.plugin

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.tooling.preview.Preview
import com.terminal.plugin.ui.LiveTerminalPanel
import com.terminal.plugin.ui.TerminalPanel
import dev.ide.plugin.ui.ToolWindow
import dev.ide.plugin.ui.ToolWindowAnchor
import dev.ide.plugin.ui.UiContext
import dev.ide.plugin.ui.UiPlugin
import dev.ide.plugin.ui.UiRegistration

/** The entry point named in `res/raw/codeassist_plugin.toml`: adds a Terminal tab to the bottom panel. */
class CATUiPlugin : UiPlugin {
    override val id = "com.terminal.plugin"

    override fun contribute(ui: UiRegistration) {
        ui.toolWindow(
            ToolWindow(
                id = "com.terminal.plugin.terminal",
                title = "Terminal",
                iconId = "terminal",
                anchor = ToolWindowAnchor.BOTTOM,
            ) { ctx -> LiveTerminalPanel(ctx) },
        )
    }
}

@Preview(widthDp = 380, heightDp = 420)
@Composable
private fun TerminalPanelPreview() {
    val controller = remember { sampleController() }
    MaterialTheme(colorScheme = darkColorScheme()) {
        TerminalPanel(controller, UiContext.preview(activeFilePath = "/Projects/Sample/app/src/Main.kt"))
    }
}

private fun sampleController(): TerminalController {
    val sample = TerminalController()
    sample.showSample("/Projects/Sample")
    return sample
}
