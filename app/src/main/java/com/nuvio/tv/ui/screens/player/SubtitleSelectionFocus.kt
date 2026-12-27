@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.player

import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.toArgb

internal object StyleFocusKey {
    const val CustomizeAss = "customize_ass"
    const val FontSizeDecrease = "font_size_decrease"
    const val FontSizeIncrease = "font_size_increase"
    const val Bold = "bold"
    const val OutlineToggle = "outline_toggle"
    const val OffsetDecrease = "offset_decrease"
    const val OffsetIncrease = "offset_increase"
    const val DelaySet = "delay_set"
    const val Reset = "reset"
    const val TextColorPrefix = "text_color"
    const val OpacityDecrease = "opacity_decrease"
    const val OpacityIncrease = "opacity_increase"
    const val HdrBrightnessDecrease = "hdr_brightness_decrease"
    const val HdrBrightnessIncrease = "hdr_brightness_increase"
    const val OutlineColorPrefix = "outline_color"
    const val FontDecrease = "font_decrease"
    const val FontIncrease = "font_increase"
    const val BackgroundColorPrefix = "background_color"
    const val BackgroundOpacityDecrease = "background_opacity_decrease"
    const val BackgroundOpacityIncrease = "background_opacity_increase"
    const val RoundnessDecrease = "roundness_decrease"
    const val RoundnessIncrease = "roundness_increase"
    const val ShadowToggle = "shadow_toggle"
    const val ShadowOpacityDecrease = "shadow_opacity_decrease"
    const val ShadowOpacityIncrease = "shadow_opacity_increase"
    const val ShadowSizeDecrease = "shadow_size_decrease"
    const val ShadowSizeIncrease = "shadow_size_increase"
}

internal enum class OverlayFocusRail {
    LANGUAGE,
    OPTION,
    STYLE
}

internal fun String.isHdrBrightnessFocusKey(): Boolean =
    this == StyleFocusKey.HdrBrightnessDecrease || this == StyleFocusKey.HdrBrightnessIncrease

internal fun String.isAssAlwaysEnabledFocusKey(supportsAssStyleCustomization: Boolean): Boolean =
    this == StyleFocusKey.DelaySet ||
        this == StyleFocusKey.FontSizeDecrease ||
        this == StyleFocusKey.FontSizeIncrease ||
        (supportsAssStyleCustomization && this == StyleFocusKey.CustomizeAss)

/** Optional ASS toggle sits after delay, and HDR brightness sits right after opacity. */
internal fun styleListIndexForFocusKey(
    focusKey: String,
    hasHdrBrightnessItem: Boolean,
    hasCustomizeAssItem: Boolean
): Int {
    if (focusKey == StyleFocusKey.DelaySet) return 0
    if (focusKey == StyleFocusKey.CustomizeAss) return if (hasCustomizeAssItem) 1 else 0
    val customizeOffset = if (hasCustomizeAssItem) 1 else 0
    if (focusKey.isHdrBrightnessFocusKey()) return 6 + customizeOffset
    val index = styleListIndexForFocusKey(focusKey)
    val hdrOffset = if (hasHdrBrightnessItem && index >= 6) 1 else 0
    return index + customizeOffset + hdrOffset
}

internal fun styleListIndexForFocusKey(focusKey: String): Int {
    return when {
        focusKey == StyleFocusKey.DelaySet -> 0
        focusKey == StyleFocusKey.FontSizeDecrease || focusKey == StyleFocusKey.FontSizeIncrease -> 1
        focusKey == StyleFocusKey.FontDecrease || focusKey == StyleFocusKey.FontIncrease -> 2
        focusKey == StyleFocusKey.Bold -> 3
        focusKey.startsWith("${StyleFocusKey.TextColorPrefix}:") -> 4
        focusKey == StyleFocusKey.OpacityDecrease || focusKey == StyleFocusKey.OpacityIncrease -> 5
        focusKey.startsWith("${StyleFocusKey.BackgroundColorPrefix}:") ||
            focusKey == StyleFocusKey.BackgroundOpacityDecrease || focusKey == StyleFocusKey.BackgroundOpacityIncrease ||
            focusKey == StyleFocusKey.RoundnessDecrease || focusKey == StyleFocusKey.RoundnessIncrease -> 6
        focusKey == StyleFocusKey.OutlineToggle || focusKey.startsWith("${StyleFocusKey.OutlineColorPrefix}:") -> 7
        focusKey == StyleFocusKey.ShadowToggle ||
            focusKey == StyleFocusKey.ShadowOpacityDecrease || focusKey == StyleFocusKey.ShadowOpacityIncrease ||
            focusKey == StyleFocusKey.ShadowSizeDecrease || focusKey == StyleFocusKey.ShadowSizeIncrease -> 8
        focusKey == StyleFocusKey.OffsetDecrease || focusKey == StyleFocusKey.OffsetIncrease -> 9
        focusKey == StyleFocusKey.Reset -> 10
        else -> secondSubtitleStyleIndex(focusKey)
    }
}

@Composable
internal fun rememberFocusRequesterMap(keys: List<String>): Map<String, FocusRequester> {
    return remember(keys) { keys.associateWith { FocusRequester() } }
}

@Composable
internal fun rememberStyleFocusRequesters(): Map<String, FocusRequester> {
    return remember {
        listOf(
            StyleFocusKey.CustomizeAss,
            StyleFocusKey.FontSizeDecrease,
            StyleFocusKey.FontSizeIncrease,
            StyleFocusKey.Bold,
            StyleFocusKey.OpacityDecrease,
            StyleFocusKey.OpacityIncrease,
            StyleFocusKey.HdrBrightnessDecrease,
            StyleFocusKey.HdrBrightnessIncrease,
            StyleFocusKey.OutlineToggle,
            StyleFocusKey.OffsetDecrease,
            StyleFocusKey.OffsetIncrease,
            StyleFocusKey.DelaySet,
            StyleFocusKey.Reset,
            StyleFocusKey.FontDecrease,
            StyleFocusKey.FontIncrease,
            StyleFocusKey.BackgroundOpacityDecrease,
            StyleFocusKey.BackgroundOpacityIncrease,
            StyleFocusKey.RoundnessDecrease,
            StyleFocusKey.RoundnessIncrease,
            StyleFocusKey.ShadowToggle,
            StyleFocusKey.ShadowOpacityDecrease,
            StyleFocusKey.ShadowOpacityIncrease,
            StyleFocusKey.ShadowSizeDecrease,
            StyleFocusKey.ShadowSizeIncrease
        ).associateWith { FocusRequester() } +
            SubtitleTextColorPresets.associate { color ->
                "${StyleFocusKey.TextColorPrefix}:${color.toArgb()}" to FocusRequester()
            } +
            SubtitleOutlineColorPresets.associate { color ->
                "${StyleFocusKey.OutlineColorPrefix}:${color.toArgb()}" to FocusRequester()
            } +
            SubtitleBackgroundColorPresets.associate { color ->
                "${StyleFocusKey.BackgroundColorPrefix}:${color.toArgb()}" to FocusRequester()
            } + secondSubtitleFocusRequesters()
    }
}

internal fun preferredVisibleStartIndex(targetIndex: Int): Int {
    if (targetIndex < 0) return 0
    return (targetIndex - 1).coerceAtLeast(0)
}
