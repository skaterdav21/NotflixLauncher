package com.nuvio.tv.livetv.ui

import com.nuvio.tv.ui.theme.NuvioPrimitives
import com.nuvio.tv.ui.theme.NuvioTypography

/**
 * Text sizes on Live TV's pages (the guide and player, Multiview, On Demand, Recordings): Nuvio's type scale (docs/THEME.md), by name,
 * so no size is written out. The same steps as Sports' SportsType and the Calendar's CalendarType.
 */
internal object LiveType {
    /** 10: badges, the smallest print. */
    val Tiny = NuvioTypography.labelSmall.fontSize
    /** 12: captions, second lines. */
    val Small = NuvioTypography.bodySmall.fontSize
    /** 14: body text. */
    val Body = NuvioTypography.bodyMedium.fontSize
    /** 16: card titles, rows, buttons. */
    val Title = NuvioTypography.titleMedium.fontSize
    /** 20: dialog titles, headings. */
    val Large = NuvioTypography.titleLarge.fontSize
    /** 24: page headings. */
    val Headline = NuvioTypography.headlineMedium.fontSize
    /** 28: the page's name. */
    val Big = NuvioTypography.headlineLarge.fontSize
    /** 36: a channel number being typed. */
    val Display = NuvioTypography.displayMedium.fontSize
}

/** The fixed white and black Live TV's pages draw over pictures and glass, named for what they're for. */
internal object LiveLook {
    /** Text, icons and switch knobs on a picture or a filled track. */
    val OnImage = NuvioPrimitives.white
    /** Shades over pictures and video, and the black behind a video. */
    val Shade = NuvioPrimitives.black
    /** Glass fills and hairlines: always with a low alpha. */
    val Tint = NuvioPrimitives.white
    /** A highlighted button on the play bar: solid white, with dark ink on it. */
    val Highlight get() = ModernLook.colors?.skin?.navFocus?.fill ?: NuvioPrimitives.white
    val HighlightInk get() = ModernLook.colors?.skin?.navFocus?.content ?: NuvioPrimitives.neutral925
}
