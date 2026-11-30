package com.terminal.plugin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.terminal.plugin.TerminalController
import com.terminal.plugin.engine.FileLink
import com.terminal.plugin.engine.FileLinks
import com.terminal.plugin.engine.LineKind
import com.terminal.plugin.engine.SearchMatch
import com.terminal.plugin.engine.TerminalLine
import com.terminal.plugin.engine.TextStyleBits
import kotlinx.coroutines.flow.drop

/** Large enough to reach the end of any single row; the list clamps it. */
private const val END_OFFSET = 1_000_000

/** The scrollback: only the visible rows are composed, and unchanged rows are not recomposed. */
@Composable
internal fun TerminalOutput(
    controller: TerminalController,
    colors: TerminalColors,
    onLink: (FileLink) -> Unit,
    modifier: Modifier = Modifier,
) {
    val snapshot = controller.snapshot
    val lines = snapshot.lines
    val listState = rememberLazyListState(controller.scrollIndex)
    val latestOnLink by rememberUpdatedState(onLink)
    val openLink: (FileLink) -> Unit = remember { { latestOnLink(it) } }
    var viewportHeight by remember { mutableIntStateOf(0) }

    DisposableEffect(listState) {
        onDispose { controller.scrollIndex = listState.firstVisibleItemIndex }
    }

    // Dragging pauses auto-scroll; coming to rest at the bottom resumes it.
    val dragged by listState.interactionSource.collectIsDraggedAsState()
    var wasDragged by remember { mutableStateOf(false) }
    LaunchedEffect(dragged) {
        if (dragged) {
            wasDragged = true
            controller.follow = false
        } else if (wasDragged && !listState.isScrollInProgress) {
            controller.follow = !listState.canScrollForward
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.drop(1).collect { scrolling ->
            if (!scrolling) controller.follow = !listState.canScrollForward
        }
    }
    val layoutKey = Triple(controller.follow, controller.wrap, controller.fontSize)
    LaunchedEffect(snapshot.version, viewportHeight, layoutKey) {
        // Not while searching: a match near the end would otherwise switch following back on.
        if (controller.follow && !controller.searchOpen && lines.isNotEmpty() && !dragged) {
            listState.scrollToItem(lines.lastIndex, END_OFFSET)
        }
    }

    val matches = controller.searchMatches
    val matchesByLine = remember(matches) { matches.groupBy { it.lineId } }
    val current = matches.getOrNull(controller.searchIndex)
    // Brings the current match's row on screen; the row then scrolls to the match inside itself.
    LaunchedEffect(controller.searchJump) {
        if (controller.searchJump == controller.revealedJump || current == null) return@LaunchedEffect
        val row = lines.indexOfFirst { it.id == current.lineId }
        if (row >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.index == row }) {
            listState.scrollToItem(row)
        }
    }

    val textStyle = TextStyle(
        color = colors.text,
        fontFamily = FontFamily.Monospace,
        fontSize = controller.fontSize.sp,
        lineHeight = (controller.fontSize * 1.4f).sp,
    )

    Box(
        modifier
            .background(colors.screen, RoundedCornerShape(10.dp))
            .border(1.dp, colors.border, RoundedCornerShape(10.dp))
            .onSizeChanged { viewportHeight = it.height },
    ) {
        if (lines.isEmpty()) {
            EmptyState(controller, colors)
        } else {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val listModifier = if (controller.wrap) {
                    Modifier.fillMaxSize()
                } else {
                    val measurer = rememberTextMeasurer()
                    val cell = remember(textStyle) { measurer.measure("MMMMMMMMMM", textStyle).size.width / 10f }
                    val needed = with(LocalDensity.current) { (cell * snapshot.columns).toDp() } + 24.dp
                    Modifier.fillMaxHeight().width(maxOf(maxWidth, needed))
                }
                Box(if (controller.wrap) Modifier else Modifier.horizontalScroll(rememberScrollState())) {
                    LazyColumn(
                        modifier = listModifier,
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        items(
                            count = lines.size,
                            key = { lines[it].id },
                            contentType = { lines[it].kind },
                        ) { index ->
                            val line = lines[index]
                            val currentHere = current?.takeIf { it.lineId == line.id }
                            OutputRow(
                                line, colors, textStyle, controller.wrap, openLink,
                                matches = matchesByLine[line.id].orEmpty(),
                                current = currentHere,
                                reveal = if (currentHere != null) controller.searchJump else 0,
                                controller = controller,
                            )
                        }
                    }
                }
            }
        }

        val showJump by remember(listState) {
            derivedStateOf { !controller.follow && listState.canScrollForward }
        }
        if (showJump && !controller.searchOpen) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(36.dp)
                    .background(colors.bar, CircleShape)
                    .border(1.dp, colors.border, CircleShape)
                    .clickable(role = Role.Button) { controller.follow = true },
                contentAlignment = Alignment.Center,
            ) {
                Icon(TerminalIcons.down, "Jump to latest output", Modifier.size(18.dp), tint = colors.accent)
            }
        }
    }
}

@Composable
private fun OutputRow(
    line: TerminalLine,
    colors: TerminalColors,
    style: TextStyle,
    wrap: Boolean,
    onLink: (FileLink) -> Unit,
    matches: List<SearchMatch>,
    current: SearchMatch?,
    reveal: Int,
    controller: TerminalController,
) {
    val text = remember(line, colors, matches, current) {
        highlight(annotate(line, colors, onLink), matches, current, colors)
    }
    val requester = remember { BringIntoViewRequester() }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    LaunchedEffect(reveal, layout) {
        val result = layout ?: return@LaunchedEffect
        if (current == null || reveal == controller.revealedJump) return@LaunchedEffect
        val length = result.layoutInput.text.length
        if (current.start < length) {
            // Reaches a match far down a wrapped row, or far right with wrapping off.
            controller.revealedJump = reveal
            requester.bringIntoView(result.getBoundingBox(current.start))
        }
    }
    // Selection is per row: auto-scroll disposes rows, which a list-wide selection cannot survive.
    SelectionContainer {
        Text(
            text,
            style = style,
            softWrap = wrap,
            onTextLayout = { layout = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = if (line.kind == LineKind.COMMAND) 4.dp else 0.dp)
                .bringIntoViewRequester(requester),
        )
    }
}

private fun highlight(
    text: AnnotatedString,
    matches: List<SearchMatch>,
    current: SearchMatch?,
    colors: TerminalColors,
): AnnotatedString {
    if (matches.isEmpty()) return text
    return buildAnnotatedString {
        append(text)
        matches.forEach { match ->
            val style = if (match == current) {
                SpanStyle(color = colors.screen, background = colors.warning)
            } else {
                SpanStyle(background = colors.warning.copy(alpha = 0.3f))
            }
            addStyle(style, match.start, match.end)
        }
    }
}

private fun annotate(line: TerminalLine, colors: TerminalColors, onLink: (FileLink) -> Unit): AnnotatedString =
    buildAnnotatedString {
        append(line.text)
        val length = line.text.length
        when (line.kind) {
            LineKind.COMMAND -> addStyle(SpanStyle(color = colors.accent, fontWeight = FontWeight.Bold), 0, length)
            LineKind.INFO -> addStyle(SpanStyle(color = colors.muted), 0, length)
            LineKind.ERROR -> addStyle(SpanStyle(color = colors.error), 0, length)
            LineKind.OUTPUT -> {
                line.spans.forEach { addStyle(spanStyle(it.style, colors), it.start, it.end) }
                FileLinks.find(line.text).forEach { link ->
                    addLink(
                        LinkAnnotation.Clickable(
                            tag = link.path,
                            styles = TextLinkStyles(
                                SpanStyle(color = colors.accent, textDecoration = TextDecoration.Underline),
                            ),
                            linkInteractionListener = { onLink(link) },
                        ),
                        link.start,
                        link.end,
                    )
                }
            }
        }
    }

private fun spanStyle(bits: Int, colors: TerminalColors): SpanStyle {
    var foreground = TextStyleBits.foreground(bits).let { if (it < 0) Color.Unspecified else colors.ansi(it) }
    var background = TextStyleBits.background(bits).let { if (it < 0) Color.Unspecified else colors.ansi(it) }
    if (bits and TextStyleBits.INVERSE != 0) {
        val swapped = if (background == Color.Unspecified) colors.screen else background
        background = if (foreground == Color.Unspecified) colors.text else foreground
        foreground = swapped
    }
    if (bits and TextStyleBits.DIM != 0) {
        foreground = (if (foreground == Color.Unspecified) colors.text else foreground).copy(alpha = 0.65f)
    }
    return SpanStyle(
        color = foreground,
        background = background,
        fontWeight = if (bits and TextStyleBits.BOLD != 0) FontWeight.Bold else null,
        textDecoration = if (bits and TextStyleBits.UNDERLINE != 0) TextDecoration.Underline else null,
    )
}

@Composable
private fun EmptyState(controller: TerminalController, colors: TerminalColors) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("CAT", color = colors.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("CodeAssist Terminal", color = colors.muted, fontSize = 12.sp)
        androidx.compose.foundation.layout.Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf("ls -la", "pwd", "df -h", "getprop ro.build.version.release").forEach { command ->
                Chip(command, colors) { controller.run(command) }
            }
        }
    }
}
