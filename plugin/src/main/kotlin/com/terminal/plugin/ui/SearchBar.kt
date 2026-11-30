package com.terminal.plugin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.terminal.plugin.LinkChoices
import com.terminal.plugin.TerminalController
import com.terminal.plugin.engine.TerminalSearch

/** Find in output: the query, the position among the matches, and the way to the older and newer ones. */
@Composable
internal fun SearchBar(controller: TerminalController, colors: TerminalColors) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val shape = RoundedCornerShape(10.dp)
    val textStyle = TextStyle(color = colors.text, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
    val count = controller.searchMatches.size
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 38.dp)
            .background(colors.screen, shape)
            .border(1.dp, colors.accent, shape)
            .padding(start = 12.dp, end = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = controller.searchQuery,
            onValueChange = controller::onSearchQueryChange,
            modifier = Modifier
                .weight(1f)
                .focusRequester(focus)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.Enter, Key.NumPadEnter -> controller.moveSearch(if (event.isShiftPressed) 1 else -1)
                        Key.Escape -> controller.closeSearch()
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                },
            singleLine = true,
            textStyle = textStyle,
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Search,
            ),
            keyboardActions = KeyboardActions(onSearch = { controller.moveSearch(-1) }),
            decorationBox = { field ->
                Box {
                    if (controller.searchQuery.length == 0) {
                        Text("Find in output", style = textStyle, color = colors.muted.copy(alpha = 0.7f))
                    }
                    field()
                }
            },
        )
        if (controller.searchQuery.length > 0) {
            // A "+" says that only the newest matches are counted.
            val total = if (count == TerminalSearch.MAX_MATCHES) "$count+" else "$count"
            Text(
                if (count == 0) "No matches" else "${controller.searchIndex + 1}/$total",
                color = if (count == 0) colors.error else colors.muted,
                fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        }
        IconAction(TerminalIcons.up, "Older match", colors.text, enabled = count > 0) { controller.moveSearch(-1) }
        IconAction(TerminalIcons.down, "Newer match", colors.text, enabled = count > 0) { controller.moveSearch(1) }
        IconAction(TerminalIcons.close, "Close search", colors.muted) { controller.closeSearch() }
    }
}

/** Shown when a tapped link fits several files in the project. */
@Composable
internal fun LinkChooser(
    choices: LinkChoices,
    project: String?,
    colors: TerminalColors,
    onChoose: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = 140.dp)
            .background(colors.bar, shape)
            .border(1.dp, colors.border, shape),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (choices.truncated) "${choices.link.path}: partial results" else "${choices.link.path}: choose a file",
                color = colors.muted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconAction(TerminalIcons.close, "Dismiss file choices", colors.muted, onClick = onDismiss)
        }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            choices.paths.forEach { path ->
                Text(
                    if (project != null) path.removePrefix("$project/") else path,
                    color = colors.accent,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    maxLines = 1,
                    // The end of a path is what tells two files apart.
                    overflow = TextOverflow.StartEllipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { onChoose(path) }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                )
            }
        }
    }
}
