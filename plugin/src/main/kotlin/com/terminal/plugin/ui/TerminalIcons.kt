package com.terminal.plugin.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.PathData
import androidx.compose.ui.unit.dp

/** Line icons drawn in code: a plugin can't load drawables from its own package. */
internal object TerminalIcons {
    val copy = icon("copy") {
        moveTo(9f, 9f); lineTo(19f, 9f); lineTo(19f, 20f); lineTo(9f, 20f); close()
        moveTo(15f, 5f); lineTo(5f, 5f); lineTo(5f, 16f)
    }
    val search = icon("search") {
        moveTo(4f, 10.5f)
        arcTo(6.5f, 6.5f, 0f, true, true, 17f, 10.5f)
        arcTo(6.5f, 6.5f, 0f, true, true, 4f, 10.5f)
        moveTo(15.5f, 15.5f); lineTo(20f, 20f)
    }
    val close = icon("close") {
        moveTo(7f, 7f); lineTo(17f, 17f)
        moveTo(17f, 7f); lineTo(7f, 17f)
    }
    val check = icon("check") { moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7f) }
    val clear = icon("clear") {
        moveTo(4f, 7f); lineTo(20f, 7f)
        moveTo(9f, 7f); lineTo(9f, 4f); lineTo(15f, 4f); lineTo(15f, 7f)
        moveTo(6f, 7f); lineTo(7f, 20f); lineTo(17f, 20f); lineTo(18f, 7f)
    }
    val history = icon("history") {
        moveTo(4f, 12f)
        arcTo(8f, 8f, 0f, true, true, 6.5f, 17.8f)
        moveTo(4f, 7f); lineTo(4f, 12f); lineTo(9f, 12f)
        moveTo(12f, 8f); lineTo(12f, 12.5f); lineTo(15f, 14f)
    }
    val more = icon("more", 3f) {
        moveTo(12f, 5f); lineTo(12f, 5.01f)
        moveTo(12f, 12f); lineTo(12f, 12.01f)
        moveTo(12f, 19f); lineTo(12f, 19.01f)
    }
    val stop = icon("stop", 2.5f) {
        moveTo(7f, 7f); lineTo(17f, 7f); lineTo(17f, 17f); lineTo(7f, 17f); close()
    }
    val play = icon("play", 2f, filled = true) {
        moveTo(8f, 5f); lineTo(19f, 12f); lineTo(8f, 19f); close()
    }
    val stopFilled = icon("stopFilled", 2f, filled = true) {
        moveTo(7f, 7f); lineTo(17f, 7f); lineTo(17f, 17f); lineTo(7f, 17f); close()
    }
    val send = icon("send") {
        moveTo(19f, 6f); lineTo(19f, 12f); lineTo(6f, 12f)
        moveTo(10f, 8f); lineTo(6f, 12f); lineTo(10f, 16f)
    }
    val up = icon("up") {
        moveTo(12f, 19f); lineTo(12f, 5f)
        moveTo(7f, 10f); lineTo(12f, 5f); lineTo(17f, 10f)
    }
    val down = icon("down") {
        moveTo(12f, 5f); lineTo(12f, 19f)
        moveTo(7f, 14f); lineTo(12f, 19f); lineTo(17f, 14f)
    }
    val left = icon("left") {
        moveTo(19f, 12f); lineTo(5f, 12f)
        moveTo(10f, 7f); lineTo(5f, 12f); lineTo(10f, 17f)
    }
    val right = icon("right") {
        moveTo(5f, 12f); lineTo(19f, 12f)
        moveTo(14f, 7f); lineTo(19f, 12f); lineTo(14f, 17f)
    }
}

private fun icon(
    name: String,
    width: Float = 1.8f,
    filled: Boolean = false,
    path: PathBuilder.() -> Unit,
): ImageVector {
    val builder = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    builder.addPath(
        pathData = PathData(path),
        fill = if (filled) SolidColor(Color.Black) else null,
        stroke = SolidColor(Color.Black), // replaced by the Icon tint
        strokeLineWidth = width,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    )
    return builder.build()
}
