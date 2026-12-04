package com.noxideus.visionclaude.core.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** iOS `Color.anthropicOrange` (ContentView.swift:7). */
val AnthropicOrange = Color(0xFFE87B35)

/** iOS dark-mode system colors used by the state pill and status dot (ContentView.swift). */
object StatusColors {
    val Red = Color(0xFFFF453A)
    val Green = Color(0xFF30D158)
    val Yellow = Color(0xFFFFD60A)
    val Blue = Color(0xFF0A84FF)
    /** Android-only: connecting / reconnecting (iOS has no such state). */
    val Amber = Color(0xFFFF9F0A)
}

private val DarkScheme = darkColorScheme(
    primary = AnthropicOrange,
    onPrimary = Color.Black,
    secondary = AnthropicOrange,
    onSecondary = Color.Black,
    background = Color(0xFF000000),
    onBackground = Color.White,
    surface = Color(0xFF121212),
    onSurface = Color.White,
    surfaceVariant = Color(0xFF1E1E1E),
    onSurfaceVariant = Color(0xFFB8B8B8),
    surfaceContainer = Color(0xFF1A1A1A),
    surfaceContainerHigh = Color(0xFF222222),
    surfaceContainerHighest = Color(0xFF2A2A2A),
    error = StatusColors.Red,
    onError = Color.White,
    errorContainer = Color(0xFF5C1A16),
    onErrorContainer = Color(0xFFFFDAD6),
    outline = Color(0xFF5A5A5A),
)

/** Dark theme only, like iOS (PARITY L1). */
@Composable
fun VisionClaudeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkScheme, content = content)
}
