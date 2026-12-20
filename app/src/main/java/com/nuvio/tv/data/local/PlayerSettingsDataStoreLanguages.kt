package com.nuvio.tv.data.local

import com.nuvio.tv.data.local.PlayerSettingsDataStore.ResolvedSubtitlePreferredLanguage

internal fun PlayerSettingsDataStore.parseSubtitleOrganizationMode(value: String?): SubtitleOrganizationMode {
    return when (value) { "BY_LANGUAGE" -> SubtitleOrganizationMode.BY_LANGUAGE; "BY_ADDON" -> SubtitleOrganizationMode.BY_ADDON; else -> SubtitleOrganizationMode.NONE }
}
internal fun PlayerSettingsDataStore.parseMpvHardwareDecodeMode(value: String?): MpvHardwareDecodeMode {
    return when (value) { "AUTO_SAFE" -> MpvHardwareDecodeMode.AUTO_SAFE; "HARDWARE_COPY" -> MpvHardwareDecodeMode.HARDWARE_COPY; "DISABLED" -> MpvHardwareDecodeMode.DISABLED; "LEGACY_DIRECT_COPY" -> MpvHardwareDecodeMode.LEGACY_DIRECT_COPY; else -> MpvHardwareDecodeMode.HARDWARE_DIRECT }
}
internal fun PlayerSettingsDataStore.normalizeSelectableLanguageCode(language: String): String {
    val code = language.trim().lowercase()
    return when (code) {
        "pt-br", "pt_br", "br", "pob" -> "pt-br"
        "pt-pt", "pt_pt", "por" -> "pt"
        "forced", "force", "forc" -> SUBTITLE_LANGUAGE_FORCED
        "iw", "heb", "hbo" -> "he"
        "zh-cn", "zh_cn" -> "zh-CN"
        "zh-tw", "zh_tw" -> "zh-TW"
        "en-au", "en_au" -> "en-AU"
        "en-ca", "en_ca" -> "en-CA"
        "en-gb", "en_gb" -> "en-GB"
        else -> code
    }
}
internal fun PlayerSettingsDataStore.normalizeSecondaryAudioLanguageCode(language: String): String? {
    val normalized = normalizeSelectableLanguageCode(language)
    return when (normalized) {
        AudioLanguageOption.DEFAULT,
        AudioLanguageOption.DEVICE,
        SUBTITLE_LANGUAGE_FORCED -> null
        else -> normalized
    }
}
internal fun PlayerSettingsDataStore.resolveDeviceSubtitleLanguage(): String {
    val locale = if (android.os.Build.VERSION.SDK_INT >= 24) {
        android.content.res.Resources.getSystem().configuration.locales[0]
    } else {
        @Suppress("DEPRECATION")
        android.content.res.Resources.getSystem().configuration.locale
    }
    
    val rawLanguage = locale?.language.orEmpty()
    val legacyMapped = when (rawLanguage) {
        "iw" -> "he"
        "in" -> "id"
        "ji" -> "yi"
        else -> rawLanguage
    }
    val country = locale?.country.orEmpty()

    if (country.isNotBlank()) {
        val regionSpecific = normalizeSelectableLanguageCode("$legacyMapped-$country")
        if (AVAILABLE_SUBTITLE_LANGUAGES.any { it.code == regionSpecific }) {
            return regionSpecific
        }
    }

    val candidate = normalizeSelectableLanguageCode(legacyMapped)
    val isSupported = candidate.isNotBlank() && AVAILABLE_SUBTITLE_LANGUAGES.any { it.code == candidate }
    return if (isSupported) candidate else "en"
}
internal fun PlayerSettingsDataStore.resolveSubtitlePreferredLanguage(
    preferredLanguage: String?,
    secondaryLanguage: String?
): ResolvedSubtitlePreferredLanguage {
    val preferred = preferredLanguage?.let(::normalizeSelectableLanguageCode)
    if (preferred == null || preferred == SubtitleLanguageOption.DEVICE) {
        return ResolvedSubtitlePreferredLanguage(resolveDeviceSubtitleLanguage(), isSystemDefault = true)
    }
    if (preferred != SUBTITLE_LANGUAGE_FORCED) {
        return ResolvedSubtitlePreferredLanguage(preferred, isSystemDefault = false)
    }

    val migratedFromForced = secondaryLanguage
        ?.let(::normalizeSelectableLanguageCode)
        ?.takeUnless { it == SUBTITLE_LANGUAGE_FORCED || it == "none" }
    return if (migratedFromForced != null) {
        ResolvedSubtitlePreferredLanguage(migratedFromForced, isSystemDefault = false)
    } else {
        ResolvedSubtitlePreferredLanguage(resolveDeviceSubtitleLanguage(), isSystemDefault = true)
    }
}
