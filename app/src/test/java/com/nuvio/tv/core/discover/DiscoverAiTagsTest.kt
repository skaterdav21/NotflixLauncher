package com.nuvio.tv.core.discover

import com.nuvio.tv.core.discover.ask.AskCandidate
import com.nuvio.tv.core.discover.ask.AskParsed
import com.nuvio.tv.core.discover.ask.AskPick
import com.nuvio.tv.core.discover.ask.buildTagPrompt
import com.nuvio.tv.core.discover.ask.parseTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoverAiTagsTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = day * 1000

    private fun title(keywords: Int, name: String? = "Title", language: String = "ko") = DiscoverTasteTitle(
        contentId = "movie:1",
        name = name,
        language = language,
        keywords = (1..keywords).map { DiscoverKeyword(it, "word $it") }
    )

    @Test
    fun `only titles with fewer than five useful keywords need tags`() {
        assertTrue(title(4).discoverNeedsTags())
        assertFalse(title(5).discoverNeedsTags())
        assertTrue(title(4).copy(keywords = title(4).keywords + DiscoverKeyword(99, "sequel")).discoverNeedsTags())
        assertFalse(title(0, name = null).discoverNeedsTags())
        assertTrue(title(2, language = "en").discoverNeedsTags())
    }

    @Test
    fun `fresh tags join the keywords once and never start a keyword search`() {
        val entry = DiscoverAiTagEntry(listOf("revenge", "word 1", "small town"), now - day)
        val tagged = title(2).discoverWithTags(entry, now)
        assertEquals(listOf("word 1", "word 2", "revenge", "small town"), tagged.keywords.map { it.name })
        assertEquals(listOf(DISCOVER_AI_TAG_ID, DISCOVER_AI_TAG_ID), tagged.keywords.drop(2).map { it.id })
    }

    @Test
    fun `old tags, missing tags and titles with enough keywords stay as they were`() {
        val plain = title(2)
        assertSame(plain, plain.discoverWithTags(DiscoverAiTagEntry(listOf("revenge"), now - DISCOVER_AI_TAGS_MAX_AGE_MS), now))
        assertSame(plain, plain.discoverWithTags(null, now))
        assertSame(plain, plain.discoverWithTags(DiscoverAiTagEntry(emptyList(), now), now))
        val full = title(6)
        assertSame(full, full.discoverWithTags(DiscoverAiTagEntry(listOf("revenge"), now), now))
    }

    @Test
    fun `tags are well under six months old`() {
        assertTrue(DISCOVER_AI_TAGS_MAX_AGE_MS < 180L * day)
        assertTrue(discoverTagsFresh(DiscoverAiTagEntry(taggedAt = now - 149 * day), now))
        assertFalse(discoverTagsFresh(DiscoverAiTagEntry(taggedAt = now - 150 * day), now))
        assertFalse(discoverTagsFresh(DiscoverAiTagEntry(taggedAt = now + day), now))
    }

    @Test
    fun `the queue puts new titles first, keeps each once and skips titles already tagged`() {
        fun w(key: String) = DiscoverAiTagWaiting(key, key)
        val queue = discoverTagQueue(listOf(w("a"), w("b")), listOf(w("c"), w("a"), w("d")), mapOf("d" to DiscoverAiTagEntry(taggedAt = now)), now)
        assertEquals(listOf("c", "a", "b"), queue.map { it.key })
        assertEquals(400, discoverTagQueue(emptyList(), (1..500).map { w("t$it") }, emptyMap(), now).size)
    }

    @Test
    fun `an AI tag counts in the taste but gives no keyword id`() {
        val liked = title(1).copy(keywords = listOf(DiscoverKeyword(5, "revenge"), DiscoverKeyword(DISCOVER_AI_TAG_ID, "friendship")))
        val vector = discoverTasteVector(listOf(liked to 1.0), emptySet())
        assertTrue((vector.keywords["friendship"] ?: 0.0) > 0.0)
        assertEquals(mapOf("revenge" to 5), vector.keywordIds)
    }

    @Test
    fun `a batch is never bigger than one answer can hold`() {
        assertTrue(DISCOVER_AI_TAG_BATCH <= com.nuvio.tv.core.discover.ask.ASK_MAX_TITLES)
        val text = """[{"rowName":"","includeSeen":false,"titles":[""" + (1..DISCOVER_AI_TAG_BATCH).joinToString(",") {
            """{"title":"$it","year":0,"type":"movie","reason":"revenge, small town"}"""
        } + "]}]"
        val parsed = com.nuvio.tv.core.discover.ask.AskConnectors.parseAnswer(text)!!
        assertEquals(DISCOVER_AI_TAG_BATCH, parseTags(parsed, DISCOVER_AI_TAG_BATCH, setOf("revenge", "small town")).size)
    }

    @Test
    fun `the tag list is the reviewed keywords without franchise or skipped words`() {
        assertEquals(listOf("friendship", "revenge"), discoverTagList(listOf("Revenge", "friendship", "reboot", "prequel", " revenge ", "", "sequel", "woman director")))
    }

    @Test
    fun `with AI sorting off or no key, titles stay exactly as they were`() {
        val titles = mapOf("movie:1" to title(2))
        val tagged = mapOf("movie:1" to DiscoverAiTagEntry(listOf("revenge", "small town"), now))
        assertSame(titles, discoverTitlesWithTags(titles, tagged, on = false, now = now))
        assertEquals(4, discoverTitlesWithTags(titles, tagged, on = true, now = now).getValue("movie:1").keywords.size)
    }

    @Test
    fun `tagging runs at most once a day and rests a day after a failure`() {
        val waiting = listOf(DiscoverAiTagWaiting("movie:1", "A"))
        assertTrue(discoverTagRoundDue(DiscoverAiTagState(waiting = waiting), now))
        assertFalse(discoverTagRoundDue(DiscoverAiTagState(waiting = emptyList()), now))
        assertFalse(discoverTagRoundDue(DiscoverAiTagState(waiting = waiting, roundAt = now - day + 1000), now))
        assertTrue(discoverTagRoundDue(DiscoverAiTagState(waiting = waiting, roundAt = now - day), now))
        assertFalse(discoverTagRoundDue(DiscoverAiTagState(waiting = waiting, failedAt = now - 1000), now))
        assertTrue(discoverTagRoundDue(DiscoverAiTagState(waiting = waiting, roundAt = now + day), now))
    }

    @Test
    fun `the prompt carries the tag list and title facts only`() {
        val prompt = buildTagPrompt(listOf(AskCandidate("movie:1", "Oldboy", 2003, false, "ko"), AskCandidate("tv:2", "Dark", 2017, true, "de")), listOf("revenge", "time travel"))
        assertTrue(prompt.user.contains("Tags: revenge, time travel"))
        assertTrue(prompt.user.contains("1. Oldboy (2003) - movie, Korean"))
        assertTrue(prompt.user.contains("2. Dark (2017) - series, German"))
        assertFalse(prompt.user.contains("liked"))
        assertFalse(prompt.user.contains("lives"))
    }

    @Test
    fun `an answer keeps listed numbers and listed tags, two to six of them`() {
        fun pick(title: String, reason: String) = AskPick(title = title, year = null, isSeries = null, reason = reason)
        val parsed = AskParsed("", listOf(
            pick("1", "Revenge, small town, made up"),
            pick("2", "revenge"),
            pick("9", "revenge, small town"),
            pick("#3", "a, b, c, d, e, f, g"),
            pick("x", "revenge, small town")
        ))
        val allowed = setOf("revenge", "small town", "a", "b", "c", "d", "e", "f", "g")
        assertEquals(mapOf(1 to listOf("revenge", "small town"), 3 to listOf("a", "b", "c", "d", "e", "f")), parseTags(parsed, 3, allowed))
    }
}
