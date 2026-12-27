package com.nuvio.tv.music

import androidx.compose.ui.unit.em
import com.nuvio.tv.ui.theme.NuvioTextStyles
import com.nuvio.tv.ui.theme.NuvioTypography

/**
 * Text sizes in Music: Nuvio's type scale (docs/THEME.md), by name, so no size is written out. The same steps as
 * Sports' SportsType and Live TV's LiveType, plus the line heights and letter spacing Music sets itself.
 */
internal object MusicType {
    /** 10: badges, tabs, the smallest print. */
    val Tiny = NuvioTypography.labelSmall.fontSize
    /** 12: captions, second lines. */
    val Small = NuvioTypography.bodySmall.fontSize
    /** 14: body text, buttons. */
    val Body = NuvioTypography.bodyMedium.fontSize
    /** 16: row and card titles. */
    val Title = NuvioTypography.titleMedium.fontSize
    /** 20: shelf headings, dialog titles. */
    val Large = NuvioTypography.titleLarge.fontSize
    /** 24: panel headings, lyrics. */
    val Headline = NuvioTypography.headlineMedium.fontSize
    /** 28: smaller page names. */
    val Big = NuvioTypography.headlineLarge.fontSize
    /** 36: a page's name, the line being sung. */
    val Display = NuvioTypography.displayMedium.fontSize
    /** 48: the title on Home's hero. */
    val Hero = NuvioTypography.displayLarge.fontSize

    /** Line heights of text that wraps, beside the size of the same name. */
    val SmallLine = NuvioTypography.bodySmall.lineHeight
    val BodyLine = NuvioTypography.bodyMedium.lineHeight
    val TitleLine = NuvioTypography.titleMedium.lineHeight
    val DisplayLine = NuvioTypography.displayMedium.lineHeight
    /** Page names are set tight. */
    val HeadingLine = 1.1.em
    val HeroLine = 1.em

    /** The letter spacing of small capitals (tags, tab names, section labels). */
    val LabelSpacing = NuvioTextStyles.badge.letterSpacing
}
