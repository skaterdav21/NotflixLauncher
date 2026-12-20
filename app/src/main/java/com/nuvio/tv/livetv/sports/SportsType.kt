package com.nuvio.tv.livetv.sports

import com.nuvio.tv.ui.theme.NuvioTextStyles
import com.nuvio.tv.ui.theme.NuvioTypography

/**
 * Text sizes on the Sports pages: Nuvio's type scale (docs/THEME.md), by name, so no size is written out.
 * Smallest first: badges, small print, body, card titles, headings.
 */
internal object SportsType {
    /** 10: badges, table headings, the smallest print. */
    val Tiny = NuvioTypography.labelSmall.fontSize
    /** 12: second lines, table cells, card captions. */
    val Small = NuvioTypography.bodySmall.fontSize
    /** 14: body text, card team names. */
    val Body = NuvioTypography.bodyMedium.fontSize
    /** 16: card titles, list rows. */
    val Title = NuvioTypography.titleMedium.fontSize
    /** 20: section headings, big team names. */
    val Large = NuvioTypography.titleLarge.fontSize
    /** 24: page headings, scores. */
    val Headline = NuvioTypography.headlineMedium.fontSize
    /** 28: the big score. */
    val Big = NuvioTypography.headlineLarge.fontSize
    /** 36: the biggest numbers. */
    val Display = NuvioTypography.displayMedium.fontSize
    /** A badge's letter spacing. */
    val BadgeSpacing = NuvioTextStyles.badge.letterSpacing
}
