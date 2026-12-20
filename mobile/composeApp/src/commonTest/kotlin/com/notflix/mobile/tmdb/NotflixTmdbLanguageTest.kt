package com.notflix.mobile.tmdb

import com.nuvio.app.features.details.MetaTrailer
import kotlin.test.Test
import kotlin.test.assertEquals

/** Same cases as the TV's DefaultTmdbLanguageTest, plus the trailer language order. */
class NotflixTmdbLanguageTest {
    @Test
    fun the_app_language_becomes_the_tmdb_language() = assertEquals("es", defaultTmdbLanguage("es", "ES"))

    @Test
    fun an_unknown_language_falls_back_to_english() = assertEquals("en", defaultTmdbLanguage("xx"))

    @Test
    fun regional_variants_tmdb_offers_are_kept() {
        assertEquals("pt-br", defaultTmdbLanguage("pt", "BR"))
        assertEquals("pt", defaultTmdbLanguage("pt", "PT"))
        assertEquals("zh-CN", defaultTmdbLanguage("zh", "CN"))
        assertEquals("zh-TW", defaultTmdbLanguage("zh", "TW"))
        assertEquals("es-419", defaultTmdbLanguage("es", "419"))
    }

    @Test
    fun bare_and_legacy_codes() {
        assertEquals("pt", defaultTmdbLanguage("pt"))
        assertEquals("zh-CN", defaultTmdbLanguage("zh"))
        assertEquals("he", defaultTmdbLanguage("iw", "IL"))
        assertEquals("id", defaultTmdbLanguage("in", "ID"))
    }

    @Test
    fun the_script_wins_over_the_region_for_chinese() {
        assertEquals("zh-TW", defaultTmdbLanguage("zh", "CN", "Hant"))
        assertEquals("zh-CN", defaultTmdbLanguage("zh", "TW", "Hans"))
    }

    private fun trailer(id: String, lang: String?) = MetaTrailer(id = id, key = id, name = id, site = "YouTube", iso6391 = lang)

    @Test
    fun trailers_in_the_app_language_come_first_then_english_then_the_rest_in_their_order() {
        val list = listOf(trailer("fr1", "fr"), trailer("en1", "en"), trailer("es1", "es"), trailer("none", null), trailer("es2", "es"))
        assertEquals(listOf("es1", "es2", "en1", "fr1", "none"), preferredTrailerOrder(list, "es").map { it.id })
        assertEquals(listOf("en1", "fr1", "es1", "none", "es2"), preferredTrailerOrder(list, "en").map { it.id })
    }

    @Test
    fun without_a_build_key_tmdb_stays_off_so_the_app_works_with_the_addons() =
        kotlin.test.assertFalse(notflixTmdbEnabledByDefault(buildKey = ""))

    @Test
    fun latin_american_trailers_go_before_castilian_ones() {
        assertEquals(0, trailerRegionRank("MX", "es-MX"))
        assertEquals(1, trailerRegionRank("AR", "es-MX"))
        assertEquals(2, trailerRegionRank("ES", "es-MX"))
        assertEquals(0, trailerRegionRank("ES", "es-ES"))
        assertEquals(2, trailerRegionRank("MX", "es"))
    }
}
