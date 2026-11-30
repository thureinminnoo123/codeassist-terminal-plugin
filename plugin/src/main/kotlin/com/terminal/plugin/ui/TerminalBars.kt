package com.terminal.plugin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.terminal.plugin.TerminalController
import dev.ide.plugin.ui.UiContext
import java.io.File
import kotlinx.coroutines.delay

/** Status, working directory and the scrollback actions. */
@Composable
internal fun HeaderBar(controller: TerminalController, ctx: UiContext, colors: TerminalColors) {
    Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
        val status = when {
            controller.running -> colors.warning
            controller.lastExit.let { it != null && it != 0 } -> colors.error
            else -> colors.success
        }
        Box(Modifier.padding(start = 4.dp, end = 8.dp).size(8.dp).background(status, CircleShape))
        Text(
            shortPath(controller.directory, controller.projectPath),
            color = colors.text,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.StartEllipsis,
            modifier = Modifier.weight(1f),
        )
        if (controller.running) RunningTime(controller.startedAt, colors)
        if (AdbSwitch.phase == AdbSwitch.Phase.CONNECTED) ApkButton(controller, colors)
        AdbButton(controller, colors)
        IconAction(
            TerminalIcons.search, "Find in output",
            if (controller.searchOpen) colors.accent else colors.muted,
        ) { if (controller.searchOpen) controller.closeSearch() else controller.openSearch() }
        HistoryButton(controller, colors)
        CopyButton(controller, colors)
        IconAction(TerminalIcons.clear, "Clear output", colors.muted) { controller.clear() }
        MenuButton(controller, ctx, colors)
    }
}

@Composable
private fun RunningTime(startedAt: Long, colors: TerminalColors) {
    var now by remember(startedAt) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(startedAt) {
        while (true) {
            delay(1_000)
            now = System.currentTimeMillis()
        }
    }
    val seconds = ((now - startedAt) / 1_000).coerceAtLeast(0)
    Text(
        "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}",
        color = colors.warning,
        fontSize = 11.sp,
        modifier = Modifier.padding(horizontal = 6.dp),
    )
}

@Composable
private fun CopyButton(controller: TerminalController, colors: TerminalColors) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_500)
            copied = false
        }
    }
    IconAction(
        if (copied) TerminalIcons.check else TerminalIcons.copy,
        if (copied) "Copied" else "Copy all output",
        if (copied) colors.success else colors.muted,
    ) {
        val text = controller.buffer.plainText()
        if (text.isNotEmpty()) {
            clipboard.setText(AnnotatedString(text))
            copied = true
        }
    }
}

@Composable
private fun HistoryButton(controller: TerminalController, colors: TerminalColors) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconAction(
            TerminalIcons.history, "Command history", colors.muted,
            enabled = controller.history.isNotEmpty(),
        ) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            // Newest first; choosing one puts it on the input line for editing rather than running it.
            controller.history.asReversed().asSequence().distinct().take(15).forEach { command ->
                DropdownMenuItem(
                    text = {
                        Text(
                            command,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 280.dp),
                        )
                    },
                    onClick = {
                        open = false
                        controller.useHistory(command)
                    },
                )
            }
        }
    }
}

@Composable
internal fun MenuButton(
    controller: TerminalController,
    ctx: UiContext,
    colors: TerminalColors,
    /** The header is hidden, so the menu also offers what its buttons would. */
    compact: Boolean = false,
) {
    var open by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    Box {
        IconAction(TerminalIcons.more, "More terminal actions", colors.muted) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            @Composable
            fun item(label: String, enabled: Boolean = true, keepOpen: Boolean = false, action: () -> Unit) {
                DropdownMenuItem(
                    text = { Text(label, fontSize = 13.sp) },
                    enabled = enabled,
                    onClick = {
                        if (!keepOpen) open = false
                        action()
                    },
                )
            }
            val idle = !controller.running
            controller.tabs?.let { tabs ->
                item("New tab", tabs.canAdd) { tabs.add() }
                item("New full terminal (vim, htop)", tabs.canAdd) { controller.openFullTerminal() }
                tabs.all.filter { it !== controller }.forEach { other ->
                    item("Switch to ${tabLabel(other)}" + if (other.running) " (running)" else "") {
                        tabs.select(other)
                    }
                }
                // A tab with a running command is closed from the tab strip, which asks first.
                if (tabs.all.size > 1) item("Close this tab", idle) { tabs.close(controller) }
            }
            item("Go to project folder", idle && controller.projectPath != null) { controller.goToProject() }
            val fileFolder = ctx.activeFilePath?.let { File(it).parent }
            item("Go to current file's folder", idle && fileFolder != null) {
                fileFolder?.let(controller::changeDirectory)
            }
            item(if (controller.wrap) "Turn line wrap off" else "Turn line wrap on") {
                controller.wrap = !controller.wrap
            }
            item("Larger text", controller.fontSize < 20f, keepOpen = true) { controller.fontSize += 1f }
            item("Smaller text", controller.fontSize > 9f, keepOpen = true) { controller.fontSize -= 1f }
            item("Find in output") { controller.openSearch() }
            item("Select text (several lines)") { controller.openTextSelection() }
            if (compact) {
                item("Copy all output") { clipboard.setText(AnnotatedString(controller.buffer.plainText())) }
                item("Clear output") { controller.clear() }
                item(AdbSwitch.actionLabel, AdbSwitch.phase != AdbSwitch.Phase.BUSY) {
                    AdbSwitch.toggle(context, controller)
                }
                if (AdbSwitch.phase == AdbSwitch.Phase.CONNECTED) {
                    item("Install and run APK", !ApkRunner.busy) { ApkRunner.run(context, controller) }
                }
            }
            val limit = controller.timeoutSeconds
            item(
                "Command timeout: " + if (limit == 0) "Off" else TerminalController.durationLabel(limit),
                keepOpen = true,
            ) { controller.cycleTimeout() }
            item("Restart shell") { controller.restart() }
        }
    }
}

/** Tab-completion choices. */
@Composable
internal fun SuggestionRow(controller: TerminalController, colors: TerminalColors) {
    val candidates = controller.candidates
    if (candidates.isEmpty()) return
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(candidates, key = { it.name }) { candidate ->
            Chip(
                if (candidate.isDirectory) "${candidate.name}/" else candidate.name,
                colors,
                tint = if (candidate.isDirectory) colors.accent else colors.text,
            ) { controller.accept(candidate) }
        }
    }
}

/** The Ctrl shortcuts offered as keys, so they work without opening the keyboard. */
private val CONTROL_KEYS = listOf("C", "L", "A", "E", "U", "K", "W", "F")

private val SYMBOLS = listOf("/", "-", "|", "~", ".", "_", "\"", "'", "$", "&", ">", "<", "*", ";", "=", "(", ")")

/** Keys a soft keyboard hides or lacks. */
@Composable
internal fun KeyRow(controller: TerminalController, colors: TerminalColors) {
    val clipboard = LocalClipboardManager.current
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (controller.running) Chip("^C", colors, tint = colors.error) { controller.stop() }
        Chip("Esc", colors) { controller.escape() }
        Chip(
            if (controller.ctrlArmed) "Ctrl +" else "Ctrl",
            colors,
            tint = if (controller.ctrlArmed) colors.warning else colors.accent,
        ) { controller.toggleCtrl() }
        // Right after Ctrl, so they are on screen as soon as it is tapped.
        if (controller.ctrlArmed) {
            CONTROL_KEYS.forEach { key -> Chip("^$key", colors, tint = colors.warning) { controller.control(key[0]) } }
        }
        if (controller.running) {
            Chip(
                if (controller.hideInput) "Hidden ✓" else "Hide input",
                colors,
                tint = if (controller.hideInput) colors.warning else colors.accent,
            ) { controller.toggleHideInput() }
        }
        Chip("Tab", colors, tint = colors.accent) { controller.complete() }
        IconKey(TerminalIcons.up, "Previous command", colors, controller.history.isNotEmpty()) {
            controller.historyOlder()
        }
        IconKey(TerminalIcons.down, "Next command", colors, controller.canGoNewer) { controller.historyNewer() }
        IconKey(TerminalIcons.left, "Move cursor left", colors) { controller.moveCursor(-1) }
        IconKey(TerminalIcons.right, "Move cursor right", colors) { controller.moveCursor(1) }
        SYMBOLS.forEach { symbol -> Chip(symbol, colors) { controller.insert(symbol) } }
        Chip("Paste", colors) {
            clipboard.getText()?.text?.let { controller.insert(it.trimEnd('\n').replace('\n', ' ')) }
        }
    }
}

/** The prompt line. While a command runs, what is typed here goes to the program's standard input. */
@Composable
internal fun InputBar(
    controller: TerminalController,
    ctx: UiContext,
    colors: TerminalColors,
    showMenu: Boolean,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val textStyle = TextStyle(color = colors.text, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 42.dp)
            .background(colors.screen, shape)
            .border(1.dp, if (focused) colors.accent else colors.border, shape)
            .padding(start = 12.dp, end = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (controller.running) "›" else "$",
            style = textStyle,
            color = if (controller.running) colors.warning else colors.success,
            modifier = Modifier.padding(end = 8.dp),
        )
        BasicTextField(
            value = controller.input,
            onValueChange = controller::onInputChange,
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { focused = it.isFocused }
                .onPreviewKeyEvent { handleKey(it, controller) },
            singleLine = true,
            textStyle = textStyle,
            cursorBrush = SolidColor(colors.accent),
            visualTransformation = if (controller.hideInput) {
                PasswordVisualTransformation()
            } else {
                VisualTransformation.None
            },
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                // Also asks the keyboard not to learn or suggest what is typed.
                keyboardType = if (controller.hideInput) KeyboardType.Password else KeyboardType.Text,
                imeAction = ImeAction.Send,
            ),
            // Replacing the default action also keeps the keyboard open between commands.
            keyboardActions = KeyboardActions(onSend = { controller.submit() }),
            decorationBox = { field ->
                Box {
                    if (controller.input.text.isEmpty()) {
                        Text(
                            if (controller.running) "Input for the running program" else "Command",
                            style = textStyle,
                            color = colors.muted.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    field()
                }
            },
        )
        if (controller.running) {
            IconAction(TerminalIcons.stop, "Stop command", colors.error) { controller.stop() }
        }
        IconAction(
            TerminalIcons.send,
            if (controller.running) "Send input" else "Run command",
            colors.accent,
            enabled = controller.running || controller.input.text.isNotBlank(),
        ) { controller.submit() }
        if (showMenu) MenuButton(controller, ctx, colors, compact = true)
    }
}

/** Hardware keyboard shortcuts. */
private fun handleKey(event: KeyEvent, controller: TerminalController): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    when {
        event.key == Key.Enter || event.key == Key.NumPadEnter -> controller.submit()
        event.key == Key.DirectionUp -> controller.historyOlder()
        event.key == Key.DirectionDown -> controller.historyNewer()
        event.key == Key.Tab -> controller.complete()
        event.isCtrlPressed && event.key == Key.L -> controller.clear()
        event.isCtrlPressed && event.key == Key.F -> controller.openSearch()
        // With text selected, Ctrl+C keeps its usual meaning: copy.
        event.isCtrlPressed && event.key == Key.C && controller.input.selection.collapsed && controller.running ->
            controller.stop()
        else -> return false
    }
    return true
}

/** The directory, with the project root shortened to the project's name. */
private fun shortPath(directory: String, project: String?): String = when {
    project != null && (directory == project || directory.startsWith("$project/")) ->
        File(project).name + directory.removePrefix(project)
    directory.startsWith("/storage/emulated/0") -> "/sdcard" + directory.removePrefix("/storage/emulated/0")
    else -> directory
}
