package com.nuvio.app.features.settings

import com.nuvio.app.features.player.DeviceLanguagePreferences
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.lang_arabic
import nuvio.composeapp.generated.resources.lang_albanian
import nuvio.composeapp.generated.resources.lang_bosnian
import nuvio.composeapp.generated.resources.lang_chinese_simplified
import nuvio.composeapp.generated.resources.lang_chinese_traditional
import nuvio.composeapp.generated.resources.lang_danish
import nuvio.composeapp.generated.resources.lang_hindi
import nuvio.composeapp.generated.resources.lang_lithuanian
import nuvio.composeapp.generated.resources.lang_serbian
import nuvio.composeapp.generated.resources.lang_slovenian
import nuvio.composeapp.generated.resources.lang_spanish_latin_america
import nuvio.composeapp.generated.resources.lang_swedish
import nuvio.composeapp.generated.resources.lang_ukrainian
import nuvio.composeapp.generated.resources.lang_bengali
import nuvio.composeapp.generated.resources.lang_bulgarian
import nuvio.composeapp.generated.resources.lang_croatian
import nuvio.composeapp.generated.resources.lang_czech
import nuvio.composeapp.generated.resources.lang_dutch
import nuvio.composeapp.generated.resources.lang_english
import nuvio.composeapp.generated.resources.lang_french
import nuvio.composeapp.generated.resources.lang_german
import nuvio.composeapp.generated.resources.lang_greek
import nuvio.composeapp.generated.resources.lang_hebrew
import nuvio.composeapp.generated.resources.lang_hungarian
import nuvio.composeapp.generated.resources.lang_indonesian
import nuvio.composeapp.generated.resources.lang_italian
import nuvio.composeapp.generated.resources.lang_polish
import nuvio.composeapp.generated.resources.lang_portuguese_brazil
import nuvio.composeapp.generated.resources.lang_portuguese_portugal
import nuvio.composeapp.generated.resources.lang_romanian
import nuvio.composeapp.generated.resources.lang_russian
import nuvio.composeapp.generated.resources.lang_slovak
import nuvio.composeapp.generated.resources.lang_spanish
import nuvio.composeapp.generated.resources.lang_turkish
import nuvio.composeapp.generated.resources.lang_tamil
import nuvio.composeapp.generated.resources.lang_urdu
import nuvio.composeapp.generated.resources.lang_norwegian
import nuvio.composeapp.generated.resources.lang_japanese
import nuvio.composeapp.generated.resources.lang_vietnamese
import nuvio.composeapp.generated.resources.settings_appearance_app_language_device
import org.jetbrains.compose.resources.StringResource

enum class AppLanguage(
    val code: String,
    val labelRes: StringResource,
    private val notflixOnly: Boolean = false, // Notflix: keep Nuvio's original language choices.
) {
    DEVICE("device", Res.string.settings_appearance_app_language_device),
    ARABIC("ar", Res.string.lang_arabic),
    BENGALI("bn", Res.string.lang_bengali),
    BULGARIAN("bg", Res.string.lang_bulgarian),
    CROATIAN("hr", Res.string.lang_croatian),
    CZECH("cs", Res.string.lang_czech),
    DUTCH("nl", Res.string.lang_dutch),
    ENGLISH("en", Res.string.lang_english),
    FRENCH("fr", Res.string.lang_french),
    GERMAN("de", Res.string.lang_german),
    GREEK("el", Res.string.lang_greek),
    HEBREW("he", Res.string.lang_hebrew),
    HUNGARIAN("hu", Res.string.lang_hungarian),
    INDONESIAN("id", Res.string.lang_indonesian),
    ITALIAN("it", Res.string.lang_italian),
    POLISH("pl", Res.string.lang_polish),
    PORTUGUESE_BRAZIL("pt-BR", Res.string.lang_portuguese_brazil),
    PORTUGUESE("pt", Res.string.lang_portuguese_portugal),
    ROMANIAN("ro", Res.string.lang_romanian),
    RUSSIAN("ru", Res.string.lang_russian),
    SLOVAK("sk", Res.string.lang_slovak),
    SPANISH("es", Res.string.lang_spanish),
    TAMIL("ta", Res.string.lang_tamil),
    TURKISH("tr", Res.string.lang_turkish),
    URDU("ur", Res.string.lang_urdu),
    NORWEGIAN("nb", Res.string.lang_norwegian),
    JAPANESE("ja", Res.string.lang_japanese),
    VIETNAMESE("vi", Res.string.lang_vietnamese),
    // Notflix: the TV languages missing from NuvioMobile; existing Urdu remains available.
    ALBANIAN("sq", Res.string.lang_albanian, true),
    BOSNIAN("bs", Res.string.lang_bosnian, true),
    CHINESE_SIMPLIFIED("zh-CN", Res.string.lang_chinese_simplified, true),
    CHINESE_TRADITIONAL("zh-TW", Res.string.lang_chinese_traditional, true),
    DANISH("da", Res.string.lang_danish, true),
    HINDI("hi", Res.string.lang_hindi, true),
    LITHUANIAN("lt", Res.string.lang_lithuanian, true),
    SERBIAN_LATIN("sr-Latn", Res.string.lang_serbian, true),
    SLOVENIAN("sl", Res.string.lang_slovenian, true),
    SPANISH_LATIN_AMERICA("es-419", Res.string.lang_spanish_latin_america, true),
    SWEDISH("sv", Res.string.lang_swedish, true),
    UKRAINIAN("uk", Res.string.lang_ukrainian, true),
    ;

    fun isRightToLeft(): Boolean {
        val languageCode = if (this == DEVICE) DeviceLanguagePreferences.preferredLanguageCodes().firstOrNull() else code
        return normalizedCode(languageCode)?.substringBefore('-') in setOf(ARABIC.code, HEBREW.code, URDU.code)
    }

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code.equals(normalizedCode(code), ignoreCase = true) } ?: DEVICE

        // Notflix: retain a selected new language when switching back, so the choice stays reversible.
        fun availableForAppearance(notflix: Boolean, selected: AppLanguage): List<AppLanguage> =
            entries.filter { notflix || !it.notflixOnly || it == selected }

        private fun normalizedCode(code: String?): String? = when (val value = code?.trim()?.replace('_', '-')?.lowercase()) {
            "iw" -> "he"
            "in" -> "id"
            "no" -> "nb"
            "pt-pt" -> "pt"
            "zh-hans" -> "zh-cn"
            "zh-hant" -> "zh-tw"
            "sr" -> "sr-latn"
            else -> value
        }
    }
}
