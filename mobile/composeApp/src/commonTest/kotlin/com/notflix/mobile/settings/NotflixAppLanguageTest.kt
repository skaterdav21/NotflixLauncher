package com.notflix.mobile.settings

import com.nuvio.app.features.settings.AppLanguage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotflixAppLanguageTest {
    @Test fun every_tv_language_is_selectable_without_removing_mobile_urdu() {
        val codes = setOf("ar", "bg", "bn", "bs", "cs", "da", "de", "el", "en", "es", "es-419", "fr", "he", "hi", "hr", "hu", "id", "it", "ja", "lt", "nb", "nl", "pl", "pt", "pt-BR", "ro", "ru", "sk", "sl", "sq", "sr-Latn", "sv", "ta", "tr", "uk", "ur", "vi", "zh-CN", "zh-TW")
        assertEquals(codes, AppLanguage.entries.filter { it != AppLanguage.DEVICE }.map { it.code }.toSet())
        codes.forEach { assertEquals(it, AppLanguage.fromCode(it).code, it) }
    }

    @Test fun stored_legacy_and_platform_locale_aliases_keep_their_language() {
        mapOf("iw" to "he", "in" to "id", "no" to "nb", "pt_PT" to "pt", "pt_br" to "pt-BR", "zh-Hans" to "zh-CN", "zh-Hant" to "zh-TW", "sr" to "sr-Latn")
            .forEach { (stored, expected) -> assertEquals(expected, AppLanguage.fromCode(stored).code, stored) }
        assertEquals(AppLanguage.DEVICE, AppLanguage.fromCode("unknown"))
        assertEquals(AppLanguage.DEVICE, AppLanguage.fromCode(null))
    }

    @Test fun arabic_hebrew_and_urdu_keep_right_to_left_layout() {
        listOf("ar", "he", "iw", "ur").forEach { assertTrue(AppLanguage.fromCode(it).isRightToLeft(), it) }
        listOf("en", "es", "ja", "zh-CN", "zh-TW").forEach { code ->
            val language = AppLanguage.fromCode(code)
            assertFalse(language == AppLanguage.DEVICE, code)
            assertFalse(language.isRightToLeft(), code)
        }
    }

    @Test fun nuvio_keeps_its_original_choices_and_can_revert_a_selected_new_language() {
        val original = setOf("device", "ar", "bn", "bg", "hr", "cs", "nl", "en", "fr", "de", "el", "he", "hu", "id", "it", "pl", "pt-BR", "pt", "ro", "ru", "sk", "es", "ta", "tr", "ur", "nb", "ja", "vi")
        assertEquals(original, AppLanguage.availableForAppearance(false, AppLanguage.DEVICE).map { it.code }.toSet())
        val chinese = AppLanguage.fromCode("zh-TW")
        assertEquals(original + "zh-TW", AppLanguage.availableForAppearance(false, chinese).map { it.code }.toSet())
        assertEquals(40, AppLanguage.availableForAppearance(true, AppLanguage.DEVICE).size)
    }
}
