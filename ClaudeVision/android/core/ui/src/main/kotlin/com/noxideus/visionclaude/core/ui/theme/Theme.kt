package com.noxideus.visionclaude.core.ui.theme

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import kotlinx.coroutines.launch

private val GraphiteScheme = darkColorScheme(
    primary = Graphite.Accent,
    onPrimary = Graphite.OnAccent,
    primaryContainer = Graphite.Surface3,
    onPrimaryContainer = Graphite.Ink,
    inversePrimary = Graphite.AccentText,
    secondary = Graphite.Accent,
    onSecondary = Graphite.OnAccent,
    secondaryContainer = Graphite.Surface3,
    onSecondaryContainer = Graphite.Ink,
    tertiary = Graphite.Accent,
    onTertiary = Graphite.OnAccent,
    tertiaryContainer = Graphite.Surface3,
    onTertiaryContainer = Graphite.Ink,
    background = Graphite.Ground,
    onBackground = Graphite.Ink,
    surface = Graphite.Ground,
    onSurface = Graphite.Ink,
    surfaceVariant = Graphite.Surface2,
    onSurfaceVariant = Graphite.Label2,
    surfaceTint = Graphite.Ground,
    // A snackbar is a toast: a surface step, not an inverted block.
    inverseSurface = Graphite.Surface3,
    inverseOnSurface = Graphite.Ink,
    error = Graphite.Danger,
    onError = Graphite.OnAccent,
    errorContainer = Graphite.Surface2,
    onErrorContainer = Graphite.Ink,
    outline = Graphite.Label3,
    outlineVariant = Graphite.Separator,
    surfaceBright = Graphite.Surface3,
    surfaceDim = Graphite.Ground,
    surfaceContainerLowest = Graphite.Ground,
    surfaceContainerLow = Graphite.Elevated,
    surfaceContainer = Graphite.Surface,
    surfaceContainerHigh = Graphite.Elevated,
    surfaceContainerHighest = Graphite.Surface3,
)

/**
 * NoxForge's Graphite, dark only (PARITY L1 Δ): IBM Plex Sans, the 6 / 10 / 14 / 16 / 22 radius
 * scale, and a press that answers with a surface step instead of a ripple.
 */
@Composable
fun VisionClaudeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = GraphiteScheme, typography = VcTypography, shapes = VcShapes) {
        CompositionLocalProvider(LocalIndication provides PressWash, content = content)
    }
}

/**
 * NoxForge has no ripple: a pressed row steps up a surface (`.lrow.tap:active`). Here, a wash of
 * the ink over whatever was pressed, for as long as it is held. Motion only in answer to a touch.
 */
private object PressWash : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = PressWashNode(interactionSource)

    override fun equals(other: Any?): Boolean = other === this

    override fun hashCode(): Int = javaClass.hashCode()
}

private class PressWashNode(private val source: InteractionSource) : Modifier.Node(), DrawModifierNode {
    private var presses = 0

    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.collect { interaction ->
                val before = presses
                when (interaction) {
                    is PressInteraction.Press -> presses++
                    is PressInteraction.Release, is PressInteraction.Cancel -> presses = (presses - 1).coerceAtLeast(0)
                }
                if ((before > 0) != (presses > 0)) invalidateDraw()
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (presses > 0) drawRect(Graphite.Ink.copy(alpha = PRESS_WASH_ALPHA))
    }
}

private const val PRESS_WASH_ALPHA = 0.07f
