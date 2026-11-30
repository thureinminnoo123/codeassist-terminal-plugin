package com.terminal.plugin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.terminal.plugin.TerminalController
import com.terminal.plugin.TerminalTabs

/** "2 · app": the tab's number and the name of the folder its shell is in. */
internal fun tabLabel(tab: TerminalController): String =
    "${tab.number} · ${tab.directory.trimEnd('/').substringAfterLast('/').ifEmpty { "/" }}"

/** One chip per terminal, and one that adds another. A running command shows in the dot's colour. */
@Composable
internal fun TabStrip(tabs: TerminalTabs, colors: TerminalColors) {
    var closing by remember { mutableStateOf<TerminalController?>(null) }
    val shape = RoundedCornerShape(8.dp)
    Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(
            Modifier.weight(1f, fill = false),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(tabs.all, key = { it.number }) { tab ->
                val selected = tab === tabs.active
                Row(
                    Modifier
                        .height(30.dp)
                        .background(if (selected) colors.screen else colors.bar, shape)
                        .border(1.dp, if (selected) colors.accent else colors.border, shape)
                        .clickable(role = Role.Tab) { tabs.select(tab) }
                        .padding(start = 8.dp, end = if (selected) 0.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val status = when {
                        tab.running -> colors.warning
                        tab.lastExit.let { it != null && it != 0 } -> colors.error
                        else -> colors.success
                    }
                    Box(Modifier.size(6.dp).background(status, CircleShape))
                    Text(
                        tabLabel(tab),
                        color = if (selected) colors.text else colors.muted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 6.dp).widthIn(max = 120.dp),
                    )
                    // Only the selected tab can be closed, so switching can't close one by accident.
                    if (selected) {
                        Text(
                            "✕",
                            color = colors.muted,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .clickable(onClickLabel = "Close tab", role = Role.Button) {
                                    if (tab.running) closing = tab else tabs.close(tab)
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
        if (tabs.canAdd) {
            Text(
                "+",
                color = colors.accent,
                fontSize = 18.sp,
                modifier = Modifier
                    .clickable(onClickLabel = "New tab", role = Role.Button) { tabs.add() }
                    .padding(horizontal = 12.dp),
            )
        }
    }
    closing?.let { tab ->
        AlertDialog(
            onDismissRequest = { closing = null },
            title = { Text("Close tab ${tab.number}?") },
            text = { Text("A command is still running in it and will be stopped.") },
            confirmButton = {
                TextButton(onClick = {
                    closing = null
                    tabs.close(tab)
                }) { Text("Close") }
            },
            dismissButton = { TextButton(onClick = { closing = null }) { Text("Cancel") } },
        )
    }
}
