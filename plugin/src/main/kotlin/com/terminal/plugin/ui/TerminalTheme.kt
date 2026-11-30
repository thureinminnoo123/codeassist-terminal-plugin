package com.terminal.plugin.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/** Colors derived from the IDE's theme, so the terminal follows its light, dark and accent choices. */
data class TerminalColors(
    val dark: Boolean,
    val screen: Color,
    val bar: Color,
    val border: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val success: Color,
    val warning: Color,
    val error: Color,
) {
    /** A color of the 256-color ANSI palette, adjusted to stay readable on [screen]. */
    fun ansi(index: Int): Color = when {
        index < 16 -> Color((if (dark) DARK_ANSI else LIGHT_ANSI)[index])
        index < 232 -> {
            val n = index - 16
            fun channel(v: Int) = if (v == 0) 0 else 55 + v * 40
            Color(channel(n / 36), channel(n / 6 % 6), channel(n % 6))
        }
        else -> (8 + (index - 232) * 10).let { Color(it, it, it) }
    }

    private companion object {
        val DARK_ANSI = longArrayOf(
            0xFF6B7280, 0xFFF47C7C, 0xFF7FD88F, 0xFFE5C07B, 0xFF74ADF2, 0xFFC99AF0, 0xFF63D0DF, 0xFFD6DAE0,
            0xFF8B93A1, 0xFFFF9E9E, 0xFFA5EDB0, 0xFFF5D99A, 0xFF9CC6FF, 0xFFDDB8FF, 0xFF8CE6F2, 0xFFFFFFFF,
        )
        val LIGHT_ANSI = longArrayOf(
            0xFF1F2328, 0xFFC62828, 0xFF1B7F3B, 0xFF8A6100, 0xFF1F5FBF, 0xFF8430B8, 0xFF00707F, 0xFF5F6670,
            0xFF4B5058, 0xFFB71C1C, 0xFF146C2E, 0xFF6F4E00, 0xFF174EA6, 0xFF6A1B9A, 0xFF005662, 0xFF30343A,
        )
    }
}

/** Equal values compare equal, so composables receiving these still skip; no need to `remember` them. */
@Composable
fun terminalColors(): TerminalColors {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.5f
    return TerminalColors(
        dark = dark,
        screen = scheme.surfaceContainerLowest,
        bar = scheme.surfaceContainerHigh,
        border = scheme.outlineVariant,
        text = scheme.onSurface,
        muted = scheme.onSurfaceVariant,
        accent = scheme.primary,
        success = if (dark) Color(0xFF6FD6A3) else Color(0xFF1B7F4B),
        warning = if (dark) Color(0xFFF2C063) else Color(0xFF8A5A00),
        error = scheme.error,
    )
}
