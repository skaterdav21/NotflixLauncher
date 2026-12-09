package com.nuvio.tv.ui.components

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * The shared "liquid glass" look for floating panels and pickers: a translucent gradient fill with
 * a thin light rim. No backdrop blur on purpose: blurring what is behind the panel (often a playing
 * video) re-samples it every frame, which costs GPU time and drops frames on low-end TV boxes.
 */
internal val GlassFill: Brush = Brush.verticalGradient(listOf(Color(0xD92A2A33), Color(0xE6101014)))

/**
 * Tint laid over the frosted copy (see [GlassBackdropLayer]). Stronger than [GlassFill] so the
 * blurred scene stays soft and text stays readable.
 */
internal val GlassTintOverBlur: Brush = Brush.verticalGradient(listOf(Color(0x9E2A2A33), Color(0xD0101014)))

/** Rim colour for [NuvioDialog]'s border, matching the glass fill. */
internal val GlassRimColor: Color = Color(0x73FFFFFF)
