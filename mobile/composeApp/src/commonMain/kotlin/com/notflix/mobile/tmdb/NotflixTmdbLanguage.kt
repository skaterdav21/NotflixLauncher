package com.notflix.mobile.tmdb

import com.notflix.mobile.appearance.AppAppearance
import com.notflix.mobile.appearance.NotflixAppearanceRepository
import com.nuvio.app.features.details.MetaTrailer
import com.nuvio.app.features.tmdb.TmdbConfig

/** TMDB language codes Notflix TV offers (`AVAILABLE_TMDB_LANGUAGES`), same values. */
val NOTFLIX_TMDB_LANGUAGES: List<String> = listOf(
    "af", "sq", "am", "ar", "hy", "az", "eu", "be", "bn", "bs", "bg", "my", "ca", "zh", "zh-CN", "zh-TW",
    "hr", "cs", "da", "nl", "en", "et", "tl", "fi", "fr", "gl", "ka", "de", "el", "gu", "he", "hi", "hu",
    "is", "id", "ga", "it", "ja", "kn", "kk", "km", "ko", "lo", "lv", "lt", "mk", "ms", "ml", "mt", "mr",
    "mn", "ne", "no", "pa", "fa", "pl", "pt", "pt-br", "ro", "ru", "sr", "si", "sk", "sl", "es", "es-419",
    "sw", "sv", "ta", "te", "th", "tr", "uk", "ur", "uz", "vi", "cy", "zu", "en-AU", "en-CA", "en-GB",
)

/** When TMDB has no video in the preferred language, the TV asks again in this one. */
const val TMDB_TRAILER_FALLBACK_LANGUAGE = "en-US"

/**
 * Port of the TV's `defaultTmdbLanguage`: the TMDB language that follows the app language when the
 * user never chose one. Unknown languages fall back to English.
 */
fun defaultTmdbLanguage(language: String, region: String = "", script: String = ""): String {
    val lang = when (val raw = language.lowercase()) {
        "iw" -> "he"
        "in" -> "id"
        "ji" -> "yi"
        else -> raw
    }
    val reg = region.uppercase()
    val candidates = buildList {
        when (lang) {
            "pt" -> add(if (reg == "BR") "pt-br" else "pt")
            "zh" -> add(
                when {
                    script.equals("Hant", ignoreCase = true) -> "zh-TW"
                    script.equals("Hans", ignoreCase = true) -> "zh-CN"
                    reg == "TW" || reg == "HK" || reg == "MO" -> "zh-TW"
                    else -> "zh-CN"
                },
            )
            "es" -> if (reg == "419") add("es-419")
        }
        add(lang)
    }
    return candidates.firstNotNullOfOrNull { candidate ->
        NOTFLIX_TMDB_LANGUAGES.firstOrNull { it.equals(candidate, ignoreCase = true) }
    } ?: "en"
}

/** The TMDB language of the app's current language, only with the Notflix look (Nuvio keeps its "en"). */
fun notflixDefaultTmdbLanguageOrNull(): String? {
    NotflixAppearanceRepository.ensureLoaded()
    if (NotflixAppearanceRepository.appearance.value != AppAppearance.NOTFLIX) return null
    val selected = com.nuvio.app.features.settings.ThemeSettingsRepository.selectedAppLanguage.value
    if (selected != com.nuvio.app.features.settings.AppLanguage.DEVICE) {
        val parts = selected.code.split('-', '_')
        return defaultTmdbLanguage(parts.firstOrNull().orEmpty(), parts.getOrNull(1).orEmpty())
    }
    val locale = androidx.compose.ui.text.intl.Locale.current
    return defaultTmdbLanguage(locale.language, locale.region, locale.script)
}

/**
 * TMDB on or off until the user picks: on with the Notflix look when the build has a key (the TV's
 * default is on); without a key, off, so the app keeps working with the add-ons alone.
 */
fun notflixTmdbEnabledByDefault(buildKey: String = TmdbConfig.API_KEY): Boolean =
    buildKey.isNotBlank() && notflixDefaultTmdbLanguageOrNull() != null

/** With the Notflix look, an empty localized trailer list is asked again in English (as the TV does). */
fun notflixTrailerFallbackLanguage(requested: String): String? =
    TMDB_TRAILER_FALLBACK_LANGUAGE.takeIf {
        NotflixAppearanceRepository.appearance.value == AppAppearance.NOTFLIX &&
            !requested.substringBefore('-').equals("en", ignoreCase = true)
    }

private val LATIN_AMERICAN_REGIONS = setOf(
    "MX", "AR", "CO", "CL", "PE", "VE", "EC", "GT", "CU", "BO", "DO", "HN", "PY", "SV", "NI", "CR", "PA", "UY", "PR", "US", "419",
)

/**
 * 0: the region of [language] ("es-MX"), 1: another Latin American country when that is the
 * preference, 2: anything else. Keeps Castilian trailers behind the Latin American ones.
 */
fun trailerRegionRank(region: String?, language: String): Int {
    val wanted = language.replace('_', '-').substringAfter('-', "").uppercase().takeIf { it.isNotEmpty() } ?: return 2
    val candidate = region?.trim()?.uppercase() ?: return 2
    return when {
        candidate == wanted -> 0
        language.startsWith("es", ignoreCase = true) && wanted in LATIN_AMERICAN_REGIONS &&
            candidate in LATIN_AMERICAN_REGIONS -> 1
        else -> 2
    }
}

/** The trailer to play first: the app language, then English, then whatever there is (order kept). */
fun preferredTrailerOrder(trailers: List<MetaTrailer>, appLanguage: String): List<MetaTrailer> {
    val wanted = appLanguage.substringBefore('-').lowercase()
    fun rank(trailer: MetaTrailer): Int = when (trailer.iso6391?.lowercase()) {
        wanted -> 0
        "en" -> 1
        else -> 2
    }
    return trailers.sortedBy(::rank)
}
