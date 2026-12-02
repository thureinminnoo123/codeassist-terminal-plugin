package com.thurein.cat.ui

import android.graphics.Typeface
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thurein.cat.TerminalController
import com.thurein.cat.engine.PtyTerminal
import com.termux.terminal.KeyHandler
import com.termux.view.TerminalRenderer
import dev.ide.plugin.ui.UiContext

/** The Ctrl and Alt keys of the key row: each applies to the next key only. */
private class Modifiers {
    var ctrl by mutableStateOf(false)
    var alt by mutableStateOf(false)

    fun release() {
        ctrl = false
        alt = false
    }
}

/** A full terminal tab: the emulator's screen, a hidden field for the keyboard, and the keys phones lack. */
@Composable
internal fun FullTerminalPanel(
    controller: TerminalController,
    terminal: PtyTerminal,
    ctx: UiContext,
    colors: TerminalColors,
) {
    val clipboard = LocalClipboardManager.current
    val modifiers = remember(controller) { Modifiers() }
    var selectable by remember(controller) { mutableStateOf<String?>(null) }
    val focus = remember(controller) { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    fun showKeyboard() {
        focus.requestFocus()
        keyboard?.show()
    }
    fun paste() {
        clipboard.getText()?.text?.let(terminal::paste)
    }
    fun select() {
        selectable = terminal.text().trimEnd().split('\n').takeLast(600).joinToString("\n")
    }
    // Null while the search bar is closed.
    var query by remember(terminal) { mutableStateOf<String?>(null) }
    // The current result counted back from the newest, so that new output doesn't move it.
    var back by remember(terminal) { mutableStateOf(0) }
    val searched = query
    val matches = if (searched == null) {
        emptyList()
    } else {
        val frame = terminal.frame
        remember(terminal, searched, frame) { terminal.find(searched) }
    }
    val current = matches.getOrNull(matches.size - 1 - back.coerceIn(0, maxOf(matches.size - 1, 0)))
    fun show(results: List<PtyTerminal.Match>, wanted: Int) {
        if (results.isEmpty()) {
            back = 0
            return
        }
        back = (wanted + results.size) % results.size
        terminal.reveal(results[results.size - 1 - back].parts.first().line)
    }
    fun openSearch() {
        selectable = null
        back = 0
        query = ""
    }
    fun closeSearch() {
        query = null
        terminal.scrollToEnd()
    }
    DisposableEffect(terminal, clipboard) {
        terminal.onCopy = { clipboard.setText(AnnotatedString(it)) }
        terminal.onPasteRequest = ::paste
        onDispose {
            terminal.onCopy = {}
            terminal.onPasteRequest = {}
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val showHeader = maxHeight >= 170.dp
        val showTabs = maxHeight >= 240.dp
        Column(
            Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (showHeader) {
                Row(Modifier.fillMaxWidth().height(34.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Full terminal" + if (terminal.alive) "" else " (ended)",
                        color = colors.text,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(start = 6.dp),
                    )
                    Chip("Find", colors, tint = colors.accent) { if (query == null) openSearch() else closeSearch() }
                    Chip("Select", colors, tint = colors.accent) { select() }
                    Chip("Paste", colors, tint = colors.accent) { paste() }
                    FullMenu(controller, colors, ::openSearch)
                }
            }
            if (searched != null) {
                FindBar(
                    searched,
                    position = if (matches.isEmpty()) 0 else matches.size - back.coerceIn(0, matches.size - 1),
                    total = matches.size,
                    colors = colors,
                    onChange = {
                        query = it
                        show(terminal.find(it), 0)
                    },
                    onOlder = { show(matches, back + 1) },
                    onNewer = { show(matches, back - 1) },
                    onClose = ::closeSearch,
                )
            }
            val tabs = controller.tabs
            if (tabs != null && tabs.all.size > 1 && showTabs) TabStrip(tabs, colors)

            controller.notice?.let { message ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        message,
                        color = colors.warning,
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(start = 6.dp),
                    )
                    Chip("✕", colors) { controller.notice = null }
                }
            }
            controller.linkChoices?.let { choices ->
                LinkChooser(
                    choices,
                    ctx.projectPath,
                    colors,
                    onChoose = { controller.chooseLink(ctx, it) },
                    onDismiss = { controller.dismissLinkChoices() },
                )
            }

            val selected = selectable
            if (selected != null) {
                SelectTextView(
                    selected, controller.fontSize, colors,
                    onDone = { selectable = null },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            } else {
                Screen(
                    controller,
                    terminal,
                    Modifier.weight(1f).fillMaxWidth(),
                    onTap = { column, row ->
                        val link = terminal.linkAt(column, row)
                        if (link != null) {
                            controller.notice = null
                            controller.openLink(ctx, link)
                        } else {
                            showKeyboard()
                        }
                    },
                    onLongPress = ::select,
                    matches = matches,
                    current = current,
                )
            }
            KeyboardCatcher(terminal, modifiers, focus)
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                fun key(code: Int) = sendKey(terminal, modifiers, code, 0)
                Chip("⌨", colors, tint = colors.accent) { showKeyboard() }
                if (!showHeader) FullMenu(controller, colors, ::openSearch)
                Chip("Esc", colors) { key(AndroidKeyEvent.KEYCODE_ESCAPE) }
                Chip("Tab", colors) { key(AndroidKeyEvent.KEYCODE_TAB) }
                Chip("Ctrl", colors, tint = if (modifiers.ctrl) colors.warning else colors.accent) {
                    modifiers.ctrl = !modifiers.ctrl
                }
                Chip("Alt", colors, tint = if (modifiers.alt) colors.warning else colors.accent) {
                    modifiers.alt = !modifiers.alt
                }
                IconKey(TerminalIcons.up, "Up", colors) { key(AndroidKeyEvent.KEYCODE_DPAD_UP) }
                IconKey(TerminalIcons.down, "Down", colors) { key(AndroidKeyEvent.KEYCODE_DPAD_DOWN) }
                IconKey(TerminalIcons.left, "Left", colors) { key(AndroidKeyEvent.KEYCODE_DPAD_LEFT) }
                IconKey(TerminalIcons.right, "Right", colors) { key(AndroidKeyEvent.KEYCODE_DPAD_RIGHT) }
                Chip("Home", colors) { key(AndroidKeyEvent.KEYCODE_MOVE_HOME) }
                Chip("End", colors) { key(AndroidKeyEvent.KEYCODE_MOVE_END) }
                Chip("PgUp", colors) { key(AndroidKeyEvent.KEYCODE_PAGE_UP) }
                Chip("PgDn", colors) { key(AndroidKeyEvent.KEYCODE_PAGE_DOWN) }
                listOf("/", "-", "|", "~", ":").forEach { symbol ->
                    Chip(symbol, colors) { typeText(terminal, modifiers, symbol) }
                }
            }
        }
    }
}

@Composable
private fun Screen(
    controller: TerminalController,
    terminal: PtyTerminal,
    modifier: Modifier,
    onTap: (column: Int, row: Int) -> Unit,
    onLongPress: () -> Unit,
    matches: List<PtyTerminal.Match>,
    current: PtyTerminal.Match?,
) {
    // The gesture detector below outlives recompositions, so it reaches the newest callbacks through these.
    val tapped by rememberUpdatedState(onTap)
    val pressed by rememberUpdatedState(onLongPress)
    val textPixels = with(LocalDensity.current) { controller.fontSize.sp.toPx() }.toInt().coerceAtLeast(8)
    val renderer = remember(textPixels) { TerminalRenderer(textPixels, Typeface.MONOSPACE) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(size, renderer) {
        if (size.width > 0 && size.height > 0) {
            val columns = (size.width / renderer.fontWidth).toInt().coerceAtLeast(10)
            // A quarter of a line is left for the letters that reach below the last one.
            val rows = ((size.height - renderer.fontLineSpacing / 4) / renderer.fontLineSpacing).coerceAtLeast(3)
            controller.sizeFullTerminal(columns, rows)
        }
    }
    Box(
        modifier
            .background(Color.Black)
            .onSizeChanged { size = it }
            // Two fingers change the text size. Keyed without the renderer, which each new size replaces.
            .pointerInput(controller) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    var zoom = 1f
                    var pinched = false
                    do {
                        // Seen before taps and scrolling, which must not react to a pinch.
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.count { it.pressed } >= 2) {
                            pinched = true
                            zoom *= event.calculateZoom()
                            if (zoom > ZOOM_STEP || zoom < 1f / ZOOM_STEP) {
                                val step = if (zoom > 1f) 1f else -1f
                                controller.fontSize = (controller.fontSize + step).coerceIn(7f, 20f)
                                zoom = 1f
                            }
                        }
                        if (pinched) event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(terminal, renderer) {
                detectTapGestures(
                    onTap = {
                        tapped((it.x / renderer.fontWidth).toInt(), (it.y / renderer.fontLineSpacing).toInt())
                    },
                    onLongPress = { pressed() },
                )
            }
            .pointerInput(terminal, renderer) {
                var dragged = 0f
                detectVerticalDragGestures(onDragStart = { dragged = 0f }) { change, amount ->
                    change.consume()
                    dragged += amount
                    val lines = (dragged / renderer.fontLineSpacing).toInt()
                    if (lines != 0) {
                        dragged -= lines * renderer.fontLineSpacing
                        // Dragging down reveals older lines.
                        terminal.scroll(-lines)
                    }
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize().clipToBounds()) {
            terminal.frame // read here, so that new output draws again
            val emulator = terminal.emulator ?: return@Canvas
            drawIntoCanvas { renderer.render(emulator, it.nativeCanvas, terminal.topRow, -1, -1, -1, -1) }
            matches.forEach { match ->
                val tint = FIND_COLOR.copy(alpha = if (match === current) 0.55f else 0.25f)
                match.parts.forEach { part ->
                    val row = part.line - terminal.topRow
                    if (row >= 0 && row < emulator.mRows) {
                        drawRect(
                            tint,
                            Offset(part.from * renderer.fontWidth, (row + 0.2f) * renderer.fontLineSpacing),
                            Size((part.to - part.from) * renderer.fontWidth, renderer.fontLineSpacing.toFloat()),
                        )
                    }
                }
            }
            // Marks what can be tapped: a tint over each file link, and a line under it.
            val line = 1.5.dp.toPx()
            terminal.linkSpans().forEach { span ->
                val left = span.from * renderer.fontWidth
                val width = (span.to - span.from) * renderer.fontWidth
                // A row's baseline is one line height below the one above it.
                val baseline = (span.row + 1f) * renderer.fontLineSpacing
                drawRect(
                    LINK_COLOR.copy(alpha = 0.22f),
                    Offset(left, baseline - renderer.fontLineSpacing * 0.8f),
                    Size(width, renderer.fontLineSpacing.toFloat()),
                )
                drawRect(LINK_COLOR, Offset(left, baseline + line), Size(width, line))
            }
        }
    }
}

/** The search field over the full terminal, with the position among the results. */
@Composable
private fun FindBar(
    query: String,
    position: Int,
    total: Int,
    colors: TerminalColors,
    onChange: (String) -> Unit,
    onOlder: () -> Unit,
    onNewer: () -> Unit,
    onClose: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(
        Modifier.fillMaxWidth().height(34.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f).padding(start = 6.dp)) {
            if (query.length == 0) Text("Find in output", color = colors.muted, fontSize = 13.sp)
            BasicTextField(
                value = query,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(color = colors.text, fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                ),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        Text("$position/$total", color = colors.muted, fontSize = 11.sp)
        IconKey(TerminalIcons.up, "Older result", colors) { onOlder() }
        IconKey(TerminalIcons.down, "Newer result", colors) { onNewer() }
        Chip("✕", colors) { onClose() }
    }
}

/**
 * The soft keyboard needs a text field to type into. This one is invisible and holds filler: what is added to
 * it is typed at the terminal, and what is removed from it becomes backspaces.
 */
@Composable
private fun KeyboardCatcher(terminal: PtyTerminal, modifiers: Modifiers, focus: FocusRequester) {
    val filler = remember { TextFieldValue(FILLER, TextRange(FILLER.length)) }
    var value by remember(terminal) { mutableStateOf(filler) }
    BasicTextField(
        value = value,
        onValueChange = { next ->
            val old = value.text
            val new = next.text
            var same = 0
            while (same < old.length && same < new.length && old[same] == new[same]) same++
            repeat(old.length - same) { sendKey(terminal, modifiers, AndroidKeyEvent.KEYCODE_DEL, 0) }
            if (new.length > same) typeText(terminal, modifiers, new.substring(same))
            value = if (new.length < FILLER.length / 2 || new.length > FILLER.length * 4 || '\n' in new) {
                filler
            } else {
                next
            }
        },
        // A password keyboard doesn't compose words, suggest or learn, which a terminal needs.
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Password,
        ),
        modifier = Modifier
            .size(1.dp)
            .alpha(0f)
            .focusRequester(focus)
            .onPreviewKeyEvent { hardwareKey(it, terminal, modifiers) },
    )
}

private val LINK_COLOR = Color(0xFF58A6FF)
private val FIND_COLOR = Color(0xFFE3B341)

/** How far fingers must spread or close for one step of text size. */
private const val ZOOM_STEP = 1.12f

private const val FILLER = "                "

private fun typeText(terminal: PtyTerminal, modifiers: Modifiers, text: String) {
    var typed = text.replace('\n', '\r')
    if (modifiers.ctrl && typed.length > 0) {
        controlCode(typed[0])?.let { typed = it.toString() + typed.substring(1) }
    }
    if (modifiers.alt) typed = "\u001b$typed"
    modifiers.release()
    terminal.type(typed)
}

/** What Ctrl with [c] sends. */
private fun controlCode(c: Char): Char? = when (c) {
    in 'a'..'z' -> (c - 'a' + 1).toChar()
    in 'A'..'Z' -> (c - 'A' + 1).toChar()
    ' ' -> 0.toChar()
    in '['..'_' -> (c - '[' + 27).toChar()
    '/' -> 31.toChar()
    else -> null
}

/** Types a special key the way the running program expects it. False when [code] isn't one. */
private fun sendKey(terminal: PtyTerminal, modifiers: Modifiers, code: Int, held: Int): Boolean {
    val emulator = terminal.emulator ?: return false
    var mode = held
    if (modifiers.ctrl) mode = mode or KeyHandler.KEYMOD_CTRL
    if (modifiers.alt) mode = mode or KeyHandler.KEYMOD_ALT
    val sequence = KeyHandler.getCode(
        code, mode, emulator.isCursorKeysApplicationMode, emulator.isKeypadApplicationMode,
    ) ?: return false
    modifiers.release()
    terminal.type(sequence)
    return true
}

private fun hardwareKey(event: KeyEvent, terminal: PtyTerminal, modifiers: Modifiers): Boolean {
    val key = event.nativeKeyEvent
    // Back must keep closing the keyboard.
    if (event.type != KeyEventType.KeyDown || key.keyCode == AndroidKeyEvent.KEYCODE_BACK) return false
    var held = 0
    if (key.isCtrlPressed) held = held or KeyHandler.KEYMOD_CTRL
    if (key.isAltPressed) held = held or KeyHandler.KEYMOD_ALT
    if (key.isShiftPressed) held = held or KeyHandler.KEYMOD_SHIFT
    if (sendKey(terminal, modifiers, key.keyCode, held)) return true
    if (!key.isCtrlPressed) return false // ordinary text arrives through the field
    val letter = key.getUnicodeChar(0)
    val code = if (letter > 0) controlCode(letter.toChar()) else null
    if (code != null) terminal.type(code.toString())
    return code != null
}

@Composable
private fun FullMenu(controller: TerminalController, colors: TerminalColors, onFind: () -> Unit) {
    var open by remember { mutableStateOf(false) }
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
            controller.tabs?.let { tabs ->
                item("New tab", tabs.canAdd) { tabs.add() }
                item("New full terminal", tabs.canAdd) { tabs.addFull() }
                tabs.all.filter { it !== controller }.forEach { other ->
                    item("Switch to ${tabLabel(other)}") { tabs.select(other) }
                }
                if (tabs.all.size > 1) item("Close this tab (ends its programs)") { tabs.close(controller) }
            }
            item("Find") { onFind() }
            item("Larger text", controller.fontSize < 20f, keepOpen = true) { controller.fontSize += 1f }
            item("Smaller text", controller.fontSize > 7f, keepOpen = true) { controller.fontSize -= 1f }
            item("Restart") { controller.restartFullTerminal() }
        }
    }
}
