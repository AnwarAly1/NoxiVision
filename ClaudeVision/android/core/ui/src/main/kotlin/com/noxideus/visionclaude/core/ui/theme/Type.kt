package com.noxideus.visionclaude.core.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.noxideus.visionclaude.core.ui.R

/** IBM Plex Sans 3.006 (SIL OFL 1.1, `assets/licenses/ibm-plex-sans-OFL.txt`): NoxForge's UI face. */
val PlexSans = FontFamily(
    Font(R.font.ibm_plex_sans_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_sans_medium, FontWeight.Medium),
    Font(R.font.ibm_plex_sans_semibold, FontWeight.SemiBold),
)

/**
 * NoxForge's scale (DESIGN.md §4): 34 hero, 24 screen title, 20 card heading, 16 body, 14
 * supporting, 13 captions, 11 the floor; weights 400 / 500 / 600 only. Line height 1.45 for
 * reading text and 1.15 from 20 up, where the tracking also tightens to −.02em. Digits are
 * tabular everywhere, so numbers that change do not shift.
 */
private fun style(size: Int, weight: FontWeight, lineHeight: Float = BODY_LEADING) = TextStyle(
    fontFamily = PlexSans,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = (size * lineHeight).sp,
    letterSpacing = if (size >= 20) (-0.02).em else 0.em,
    fontFeatureSettings = "tnum",
)

private const val BODY_LEADING = 1.45f
private const val HEADING_LEADING = 1.15f

private val Hero = style(34, FontWeight.SemiBold, HEADING_LEADING)
private val ScreenTitle = style(24, FontWeight.SemiBold, HEADING_LEADING)
private val CardHeading = style(20, FontWeight.SemiBold, HEADING_LEADING)

val VcTypography = Typography(
    displayLarge = Hero,
    displayMedium = Hero,
    displaySmall = Hero,
    headlineLarge = Hero,
    headlineMedium = ScreenTitle,
    headlineSmall = ScreenTitle,
    titleLarge = ScreenTitle,
    titleMedium = CardHeading,
    titleSmall = style(16, FontWeight.SemiBold, 1.3f),
    bodyLarge = style(16, FontWeight.Normal),
    bodyMedium = style(14, FontWeight.Normal),
    bodySmall = style(13, FontWeight.Normal),
    // Buttons: 16 / 600, as `.btn`.
    labelLarge = style(16, FontWeight.SemiBold, 1.3f),
    // Captions, chips, section labels.
    labelMedium = style(13, FontWeight.Medium),
    // The floor: the bottom bar's labels.
    labelSmall = style(11, FontWeight.Medium),
)
