package com.noxideus.noxivision.core.ui.theme

import androidx.compose.animation.core.CubicBezierEasing

/**
 * NoxForge's motion (design/redesign/tokens.css, design/DESIGN.md §8): four durations and two
 * curves. Motion answers an action; it never introduces or decorates (android/design/DESIGN.md §7).
 */
object Motion {
    /** A control answering a press. */
    const val ANSWER_MS = 140

    /** A scrim, a toast, something appearing in place. */
    const val FADE_MS = 200

    /** A sheet rising, a page pushed. */
    const val MOVE_MS = 330

    /** Sheets and pushes: iOS's own curve. */
    val Arrive = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

    /** A value moving to a new one. */
    val Settle = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
}
