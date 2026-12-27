package com.nuvio.tv.livetv.calendar

import androidx.compose.ui.graphics.Color
import com.nuvio.tv.ui.theme.NuvioColors
import com.nuvio.tv.ui.theme.NuvioPrimitives

/**
 * Calendar's colours, all Nuvio's (docs/THEME.md), named for what they're for. Calendar draws mostly on posters,
 * stills and team colours, so its text and shades are the fixed white and black, not the theme's text colours.
 * Only the teams' own colours (TeamColors) stay their own. Like Sports' SportsLook.
 */
internal object CalendarLook {
    /** Text and icons on a poster, a still or a team's colour. */
    val OnImage = NuvioPrimitives.white
    /** Shades over pictures (gradients, the time tag behind a card's corner). */
    val Shade = NuvioPrimitives.black
    /** A tag laid on a picture: the card's time, a watched tick. */
    val ImageTag = NuvioPrimitives.black.copy(alpha = 0.78f)
    /** A quiet tag (Soon, Watched, Your Channel). */
    val QuietTag = NuvioPrimitives.white.copy(alpha = 0.16f)
    /** A light tag's ink (the network's name on white). */
    val LightTagInk = NuvioPrimitives.neutral925
    /** Text on top of a team colour band (dark ink). */
    val Ink = NuvioPrimitives.neutral950
    /** LIVE, recording, NEW. */
    val Live = NuvioPrimitives.red500
    /** A reminder, and waiting for the guide. */
    val Reminder = NuvioPrimitives.premium
    /** Recorded, this episode confirmed, at home, a switch that's on. */
    val Good = NuvioPrimitives.green700
    /** Finales. */
    val Finale = NuvioPrimitives.amber700
    /** In theaters, on disc. */
    val Release = NuvioPrimitives.neutral750
    val ReleaseInk = NuvioPrimitives.neutral200
    /** On TV. */
    val OnTv = NuvioPrimitives.blue700
    /** A league's name on a game card. */
    val League = NuvioColors.TextSecondary
    /** A button on the detail page's picture. */
    val ImageButton = NuvioPrimitives.neutral800
    /** A game whose team has no colour of its own. */
    val NoTeam = NuvioPrimitives.neutral750
}
