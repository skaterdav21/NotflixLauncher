package com.nuvio.tv.livetv.calendar

import com.nuvio.tv.ui.theme.NuvioTypography

/**
 * Text sizes on the Calendar: Nuvio's type scale (docs/THEME.md), by name, so no size is written out (as
 * Sports' SportsType). Smallest first.
 */
internal object CalendarType {
    /** 10: badges, the smallest print. */
    val Tiny = NuvioTypography.labelSmall.fontSize
    /** 12: captions, second lines. */
    val Small = NuvioTypography.bodySmall.fontSize
    /** 14: body text, card lines. */
    val Body = NuvioTypography.bodyMedium.fontSize
    /** 16: card titles, rows. */
    val Title = NuvioTypography.titleMedium.fontSize
    /** 20: headings, scores. */
    val Large = NuvioTypography.titleLarge.fontSize
    /** 24: page headings. */
    val Headline = NuvioTypography.headlineMedium.fontSize
    /** 28: the big title. */
    val Big = NuvioTypography.headlineLarge.fontSize
    /** 36: the biggest numbers. */
    val Display = NuvioTypography.displayMedium.fontSize
}
