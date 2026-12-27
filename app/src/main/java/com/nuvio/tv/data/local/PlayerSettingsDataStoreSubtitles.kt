package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.edit

suspend fun PlayerSettingsDataStore.setSubtitleSecondaryLanguage(language: String?) {
    store().edit { prefs ->
        val normalizedLanguage = language?.takeIf { it.isNotBlank() }?.let(::normalizeSelectableLanguageCode)
        if (normalizedLanguage != null) prefs[subtitleSecondaryLanguageKey] = normalizedLanguage
        else prefs.remove(subtitleSecondaryLanguageKey)
        clearShowOnlyPreferredWithoutLanguage(prefs)
    }
}
internal fun PlayerSettingsDataStore.clearShowOnlyPreferredWithoutLanguage(prefs: MutablePreferences) {
    if (!isSubtitleLanguageChoice(prefs[subtitlePreferredLanguageKey] ?: SubtitleLanguageOption.DEVICE) &&
        !isSubtitleLanguageChoice(prefs[subtitleSecondaryLanguageKey])
    ) {
        prefs[subtitleShowOnlyPreferredLanguagesKey] = false
    }
}
suspend fun PlayerSettingsDataStore.setSecondSubtitleStyle(style: SecondSubtitleStyle) {
    store().edit { it[subtitleSecondStyleKey] = style.encode() }
}
/** Settings -> Subtitles -> Second Subtitle: changes the stored style, not a copy that may be out of date. */
suspend fun PlayerSettingsDataStore.updateSecondSubtitleStyle(change: (SecondSubtitleStyle) -> SecondSubtitleStyle) {
    store().edit { it[subtitleSecondStyleKey] = change(SecondSubtitleStyle.decode(it[subtitleSecondStyleKey])).encode() }
}
suspend fun PlayerSettingsDataStore.setSecondSubtitleAutoLanguage(language: String?) {
    store().edit { prefs ->
        val code = language?.takeIf { it.isNotBlank() }?.let(::normalizeSelectableLanguageCode)
        if (code != null) prefs[subtitleSecondAutoLanguageKey] = code else prefs.remove(subtitleSecondAutoLanguageKey)
    }
}
suspend fun PlayerSettingsDataStore.setSubtitleVerticalOffset(offset: Int, ass: Boolean = false) {
    store().edit { it[if (ass) assSubtitleVerticalOffsetKey else subtitleVerticalOffsetKey] = offset.coerceIn(-20, 50) }
}
suspend fun PlayerSettingsDataStore.setSubtitleBold(bold: Boolean, ass: Boolean = false) {
    store().edit { it[if (ass) assSubtitleBoldKey else subtitleBoldKey] = bold }
}
suspend fun PlayerSettingsDataStore.setSubtitleTextColor(color: Int, ass: Boolean = false) {
    store().edit { it[if (ass) assSubtitleTextColorKey else subtitleTextColorKey] = color }
}
suspend fun PlayerSettingsDataStore.setSubtitleBackgroundColor(color: Int, ass: Boolean = false) {
    store().edit { it[if (ass) assSubtitleBackgroundColorKey else subtitleBackgroundColorKey] = color }
}
suspend fun PlayerSettingsDataStore.setSubtitleOutlineEnabled(enabled: Boolean, ass: Boolean = false) {
    store().edit { it[if (ass) assSubtitleOutlineEnabledKey else subtitleOutlineEnabledKey] = enabled }
}
suspend fun PlayerSettingsDataStore.setSubtitleOutlineColor(color: Int, ass: Boolean = false) {
    store().edit { it[if (ass) assSubtitleOutlineColorKey else subtitleOutlineColorKey] = color }
}
suspend fun PlayerSettingsDataStore.setSubtitleOutlineWidth(width: Int, ass: Boolean = false) {
    store().edit {
        it[if (ass) assSubtitleOutlineWidthKey else subtitleOutlineWidthKey] = width.coerceIn(
            SubtitleStyleSettings.OUTLINE_WIDTH_MIN,
            SubtitleStyleSettings.OUTLINE_WIDTH_MAX
        )
    }
}
suspend fun PlayerSettingsDataStore.setSubtitleCustomFontId(fontId: String?) {
    store().edit { prefs ->
        val clean = fontId?.trim()?.takeIf { it.isNotEmpty() }
        if (clean == null) prefs.remove(subtitleCustomFontIdKey)
        else prefs[subtitleCustomFontIdKey] = clean
    }
}
suspend fun PlayerSettingsDataStore.setSubtitleHdrStyleEnabled(enabled: Boolean) { store().edit { it[subtitleHdrStyleEnabledKey] = enabled } }
suspend fun PlayerSettingsDataStore.setSubtitleHdrTextColor(color: Int) { store().edit { it[subtitleHdrTextColorKey] = color } }
suspend fun PlayerSettingsDataStore.setSubtitleHdrDimPlayerControls(enabled: Boolean) {
    store().edit { it[subtitleHdrDimPlayerControlsKey] = enabled }
}
suspend fun PlayerSettingsDataStore.setSubtitleHdrBrightness(brightness: Int) {
    store().edit {
        it[subtitleHdrBrightnessKey] = brightness.coerceIn(
            SubtitleStyleSettings.HDR_BRIGHTNESS_MIN,
            SubtitleStyleSettings.HDR_BRIGHTNESS_MAX
        )
    }
}
suspend fun PlayerSettingsDataStore.setSubtitleFontId(fontId: String, ass: Boolean = false) {
    store().edit { it[if (ass) assSubtitleFontIdKey else subtitleFontIdKey] = fontId }
}
suspend fun PlayerSettingsDataStore.setSubtitleBackgroundRadius(radius: Int, ass: Boolean = false) {
    store().edit {
        it[if (ass) assSubtitleBackgroundRadiusKey else subtitleBackgroundRadiusKey] =
            radius.coerceIn(0, SubtitleStyleSettings.BACKGROUND_RADIUS_MAX)
    }
}
suspend fun PlayerSettingsDataStore.setSubtitleShadowEnabled(enabled: Boolean, ass: Boolean = false) {
    store().edit { it[if (ass) assSubtitleShadowEnabledKey else subtitleShadowEnabledKey] = enabled }
}
suspend fun PlayerSettingsDataStore.setSubtitleShadowOpacity(opacity: Int, ass: Boolean = false) {
    store().edit { it[if (ass) assSubtitleShadowOpacityKey else subtitleShadowOpacityKey] = opacity.coerceIn(0, 100) }
}
suspend fun PlayerSettingsDataStore.setSubtitleShadowSize(size: Int, ass: Boolean = false) {
    store().edit {
        it[if (ass) assSubtitleShadowSizeKey else subtitleShadowSizeKey] =
            size.coerceIn(SubtitleStyleSettings.SHADOW_SIZE_MIN, SubtitleStyleSettings.SHADOW_SIZE_MAX)
    }
}
suspend fun PlayerSettingsDataStore.setSubtitleCustomizeAss(enabled: Boolean) {
    store().edit { it[subtitleCustomizeAssKey] = enabled }
}
suspend fun PlayerSettingsDataStore.resetSubtitleAppearance(resetHdrText: Boolean = false) {
    val defaults = SubtitleStyleSettings()
    store().edit { prefs ->
        prefs[subtitleSizeKey] = defaults.size
        prefs[subtitleVerticalOffsetKey] = defaults.verticalOffset
        prefs[subtitleBoldKey] = defaults.bold
        if (resetHdrText) {
            prefs[subtitleHdrTextColorKey] = defaults.hdrTextColor
            prefs[subtitleHdrBrightnessKey] = defaults.hdrBrightness
        } else {
            prefs[subtitleTextColorKey] = defaults.textColor
        }
        prefs[subtitleBackgroundColorKey] = defaults.backgroundColor
        prefs[subtitleOutlineEnabledKey] = defaults.outlineEnabled
        prefs[subtitleOutlineColorKey] = defaults.outlineColor
        prefs[subtitleOutlineWidthKey] = defaults.outlineWidth
        prefs[subtitleFontIdKey] = defaults.fontId
        prefs[subtitleBackgroundRadiusKey] = defaults.backgroundRadius
        prefs[subtitleShadowEnabledKey] = defaults.shadowEnabled
        prefs[subtitleShadowOpacityKey] = defaults.shadowOpacity
        prefs[subtitleShadowSizeKey] = defaults.shadowSize
    }
}
suspend fun PlayerSettingsDataStore.resetAssSubtitleAppearance() {
    store().edit { prefs ->
        prefs.remove(assSubtitleSizeKey)
        prefs.remove(assSubtitleVerticalOffsetKey)
        prefs.remove(assSubtitleBoldKey)
        prefs.remove(assSubtitleTextColorKey)
        prefs.remove(assSubtitleBackgroundColorKey)
        prefs.remove(assSubtitleOutlineEnabledKey)
        prefs.remove(assSubtitleOutlineColorKey)
        prefs.remove(assSubtitleOutlineWidthKey)
        prefs.remove(assSubtitleFontIdKey)
        prefs.remove(assSubtitleBackgroundRadiusKey)
        prefs.remove(assSubtitleShadowEnabledKey)
        prefs.remove(assSubtitleShadowOpacityKey)
        prefs.remove(assSubtitleShadowSizeKey)
        prefs.remove(subtitleCustomizeAssKey)
    }
}
suspend fun PlayerSettingsDataStore.setUseForcedSubtitles(enabled: Boolean) {
    store().edit { prefs ->
        prefs[subtitleUseForcedSubtitlesKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setSubtitleShowOnlyPreferredLanguages(enabled: Boolean) {
    store().edit { prefs ->
        prefs[subtitleShowOnlyPreferredLanguagesKey] = enabled &&
            (isSubtitleLanguageChoice(prefs[subtitlePreferredLanguageKey] ?: SubtitleLanguageOption.DEVICE) ||
                isSubtitleLanguageChoice(prefs[subtitleSecondaryLanguageKey]))
    }
}
suspend fun PlayerSettingsDataStore.setSubtitlesOnRewind(enabled: Boolean) {
    store().edit { it[subtitlesOnRewindKey] = enabled }
}

suspend fun PlayerSettingsDataStore.setSubtitleStripSdh(enabled: Boolean) {
    store().edit { prefs ->
        prefs[subtitleStripSdhKey] = enabled
    }
}

// Buffer settings functions
