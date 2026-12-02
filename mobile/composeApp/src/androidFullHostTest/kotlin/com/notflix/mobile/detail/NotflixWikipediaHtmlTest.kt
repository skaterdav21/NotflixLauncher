package com.notflix.mobile.detail

import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The TV's parser rules on a small reception section. */
class NotflixWikipediaHtmlTest {
    private val identity = WikipediaIdentity("tt0111161", "movie")
    private val article = "https://es.wikipedia.org/wiki/Cadena_perpetua"
    private val critic = "La película recibió una acogida crítica muy favorable y los críticos elogiaron sus interpretaciones principales."
    private val boxOffice = "En taquilla la película recaudó menos de lo esperado durante su estreno inicial en los cines del país."
    private val quoted = "Un crítico escribió que era «una obra maestra absoluta del cine carcelario moderno» en su reseña."

    private fun payload(html: String, title: String = "Cadena perpetua") = buildJsonObject {
        put("parse", buildJsonObject {
            put("title", title); put("revid", "123"); put("pageid", "456"); put("text", html)
            put("tocdata", buildJsonObject {
                put("sections", buildJsonArray {
                    add(buildJsonObject { put("line", "Recepción crítica"); put("anchor", "Recepción_crítica") })
                })
            })
        })
    }.toString()

    private fun html(vararg paragraphs: String) =
        "<h2 id=\"Recepción_crítica\">Recepción crítica</h2>" + paragraphs.joinToString("") { "<p>$it<sup>[1]</sup></p>" } + "<h2>Premios</h2><p>$critic</p>"

    @Test
    fun keeps_the_critical_paragraphs_and_drops_quotes_box_office_and_references() {
        val extract = assertNotNull(NotflixWikipediaHtml.parse(payload(html(critic, boxOffice, quoted)), identity, "Q172241", "es", article, 1L))
        assertEquals(listOf(critic), extract.paragraphs)
        assertEquals("Recepción crítica", extract.section)
        assertEquals(123L, extract.revisionId)
    }

    @Test
    fun another_article_title_gives_nothing() {
        assertNull(NotflixWikipediaHtml.parse(payload(html(critic), title = "Otra"), identity, "Q172241", "es", article, 1L))
    }

    @Test
    fun only_whole_sentences_fit() {
        assertEquals("Una frase completa.", NotflixWikipediaHtml.completeSentences("Una frase completa. Otra frase más larga", 30))
    }
}
