package com.noxideus.noxivision.core.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/** NoxForge's radius scale (DESIGN.md §6): a radius says what kind of object a thing is. */
object Radius {
    /** Chips, tags, badges. */
    val Xs = 6.dp

    /** List rows, steppers. */
    val Sm = 10.dp

    /** Icon tiles, keypad keys. */
    val Tile = 14.dp

    /** Fields, a block that is not a card. */
    val Md = 16.dp

    /** Cards, dialogs and sheet tops. */
    val Card = 22.dp
}

val NoxiShapes = Shapes(
    extraSmall = RoundedCornerShape(Radius.Xs),
    small = RoundedCornerShape(Radius.Sm),
    medium = RoundedCornerShape(Radius.Md),
    large = RoundedCornerShape(Radius.Card),
    extraLarge = RoundedCornerShape(Radius.Card),
)
