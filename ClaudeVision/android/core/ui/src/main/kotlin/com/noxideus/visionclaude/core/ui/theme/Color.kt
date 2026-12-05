package com.noxideus.visionclaude.core.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * NoxForge's default theme, "Graphite", dark (noxforge `frontend/src/lib/themes.js`: hue 220,
 * saturation 5, accent hsl(214 26% 86%), lift 9), resolved to sRGB with the same formulas.
 *
 * A ground, three surface steps above it, one ink at four strengths and one accent. Elevation is a
 * step up this ramp, never a shadow. Colour is functional, never decorative: no gradients, no
 * second accent (noxforge `design/DESIGN.md` §3).
 */
object Graphite {
    /** `--bg`: the ground. */
    val Ground = Color(0xFF1F2123)

    /** `--bg-el`: dialogs and sheets. */
    val Elevated = Color(0xFF27282B)

    /** `--surface`: a card. */
    val Surface = Color(0xFF2D2E32)

    /** `--surface-2`: a control on a card, a field, a tile. */
    val Surface2 = Color(0xFF37393F)

    /** `--surface-3`: a control pressed, a tinted button on a control. */
    val Surface3 = Color(0xFF42454D)

    /** `--label`: the ink. */
    val Ink = Color(0xFFE9E9EB)

    /** `--label-2` (.70): values and secondary text. Readable on every surface. */
    val Label2 = Ink.copy(alpha = 0.70f)

    /** `--label-3` (.56): captions, section labels, placeholders. AA on the ground and on a card only. */
    val Label3 = Ink.copy(alpha = 0.56f)

    /** `--label-4` (.22): chevrons, dots, hairline icons. Never text. */
    val Label4 = Ink.copy(alpha = 0.22f)

    /** `--line`: a hairline around something floating. */
    val Line = Ink.copy(alpha = 0.10f)

    /** `--sep`: the hairline between rows. */
    val Separator = Ink.copy(alpha = 0.09f)

    /** `--acc`: pale steel. The primary action and the active state, and nothing else. */
    val Accent = Color(0xFFD2DAE5)

    /** `--acc-2`: the accent while pressed. */
    val AccentPressed = Color(0xFFBCC8D7)

    /** `--acc-text`: the accent as text (a link). */
    val AccentText = Color(0xFFC2CFE0)

    /** `--on-acc`: text and icons on the accent. */
    val OnAccent = Color(0xFF0E0F11)

    /** `--acc-soft`: the selected thumb of a segmented control. */
    val AccentSoft = Accent.copy(alpha = 0.16f)

    /** `--acc-line`: the hairline around [AccentSoft]. */
    val AccentLine = Accent.copy(alpha = 0.34f)

    /** `--success`: status only. */
    val Success = Color(0xFF54B780)

    /** `--warning`: status only. */
    val Warning = Color(0xFFD9A441)

    /** `--danger`: errors, a live microphone, destructive actions. */
    val Danger = Color(0xFFF2787C)

    /** What floats over the camera: the ground at .88, like NoxForge's tab bar. */
    val Bar = Ground.copy(alpha = 0.88f)
}
