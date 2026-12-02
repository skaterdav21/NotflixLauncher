package com.notflix.mobile.detail

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The TV's Wikipedia rules: identity, article addresses, Wikidata answer, budget. */
class NotflixWikipediaTest {
    @Test fun corrupt_or_future_budgets_never_restore_network_quota() {
        listOf(
            NotflixWikipedia.Budget(schema = 2),
            NotflixWikipedia.Budget(requests = -1),
            NotflixWikipedia.Budget(notBefore = -1),
            NotflixWikipedia.Budget(identities = listOf("invalid")),
            NotflixWikipedia.Budget(identities = listOf("tt0111161", "tt0111161")),
            NotflixWikipedia.Budget(requests = 0, identities = listOf("tt0111161")),
        ).forEach { assertNull(NotflixWikipedia.reserve(it, "tt0111161", 100), it.toString()) }
        assertNull(NotflixWikipedia.reserve(NotflixWikipedia.Budget(), "invalid", 100))
    }

    @Test
    fun only_one_exact_imdb_id_of_a_movie_or_series_is_an_identity() {
        assertEquals(WikipediaIdentity("tt0111161", "movie"), WikipediaIdentity.resolve("tt0111161", null, "movie"))
        assertNull(WikipediaIdentity.resolve("tmdb:278", null, "movie"))
        assertNull(WikipediaIdentity.resolve("tt0111161", "tt0068646", "movie"))
        assertNull(WikipediaIdentity.resolve("tt0111161", null, "channel"))
    }

    @Test
    fun only_plain_articles_of_the_language_are_accepted() {
        assertEquals("Cadena perpetua", NotflixWikipediaPolicy.article("https://es.wikipedia.org/wiki/Cadena_perpetua", "es")?.second)
        assertNull(NotflixWikipediaPolicy.article("https://en.wikipedia.org/wiki/Cadena_perpetua", "es"))
        assertNull(NotflixWikipediaPolicy.article("https://es.wikipedia.org/wiki/Especial:Buscar", "es"))
        assertNull(NotflixWikipediaPolicy.article("http://es.wikipedia.org/wiki/X", "es"))
    }

    @Test
    fun the_wikidata_answer_needs_one_entity_and_one_article_per_language() {
        fun row(item: String, es: String?) = """{"item":{"type":"uri","value":"$item"}""" +
            (es?.let { ""","es":{"type":"uri","value":"$it"}""" } ?: "") + "}"
        val ok = """{"results":{"bindings":[${row("http://www.wikidata.org/entity/Q172241", "https://es.wikipedia.org/wiki/Cadena_perpetua")}]}}"""
        val resolved = assertNotNull(NotflixWikipedia.resolve(ok))
        assertEquals("Q172241", resolved.first)
        assertEquals("https://es.wikipedia.org/wiki/Cadena_perpetua", resolved.second["es"])
        val two = """{"results":{"bindings":[${row("http://www.wikidata.org/entity/Q1", null)},${row("http://www.wikidata.org/entity/Q2", null)}]}}"""
        assertNull(NotflixWikipedia.resolve(two))
    }

    @Test
    fun the_budget_allows_thirty_requests_and_six_titles_and_waits_when_asked() {
        var budget = NotflixWikipedia.Budget()
        repeat(6) { budget = assertNotNull(NotflixWikipedia.reserve(budget, "tt000000$it", now = 10)) }
        assertNull(NotflixWikipedia.reserve(budget, "tt0000099", now = 10))
        budget = assertNotNull(NotflixWikipedia.reserve(budget, "tt0000001", now = 10))
        assertNull(NotflixWikipedia.reserve(budget.copy(requests = 30), "tt0000001", now = 10))
        assertNull(NotflixWikipedia.reserve(budget.copy(notBefore = 20), "tt0000001", now = 10))
    }

    @Test
    fun the_retrieval_date_is_shown_in_utc() {
        assertEquals("2026-11-17", isoDateUtc(1_794_916_800_000L))
        assertEquals("1970-01-01", isoDateUtc(0))
    }
}
