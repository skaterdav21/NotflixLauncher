package com.notflix.mobile.filter

import com.notflix.mobile.age.AgeGateSnapshot
import com.notflix.mobile.age.AgeLevel
import com.notflix.mobile.age.ageRatingKey
import com.notflix.mobile.hidden.HiddenTitlesData
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.collection.FolderTab
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.search.DiscoverUiState
import com.nuvio.app.features.search.SearchUiState
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class NotflixTitleFilterTest {
    private fun preview(id: String, type: String = "movie", age: String? = null) =
        MetaPreview(id = id, type = type, name = "T-$id", ageRating = age)

    private fun section(key: String, vararg items: MetaPreview) = HomeCatalogSection(
        key = key, title = key, subtitle = "", addonName = "addon",
        target = CatalogTarget.Addon(manifestUrl = "https://example.invalid/manifest.json", contentType = "movie", catalogId = key),
        items = items.toList(),
    )

    private val hiding = NotflixTitleFilter(hidden = HiddenTitlesData().hide("movie:tt1", "Film", null, 1))
    private val kids = NotflixTitleFilter(age = AgeGateSnapshot(AgeLevel.A7, mapOf(ageRatingKey("movie", "known") to AgeLevel.TP)))

    @Test
    fun no_hidden_titles_and_no_limit_change_nothing() {
        val items = listOf(preview("a"), preview("b"))
        val open = NotflixTitleFilter()
        assertFalse(open.isActive)
        assertSame(items, open.items(items))
    }

    @Test
    fun hidden_titles_disappear_from_lists_and_the_same_id_of_another_type_stays() {
        val items = listOf(preview("tt1"), preview("tt1", "series"), preview("tt2"))
        assertEquals(listOf("series:tt1", "movie:tt2"), hiding.items(items).map { "${it.type}:${it.id}" })
    }

    @Test
    fun a_row_that_only_held_filtered_titles_disappears_but_an_empty_row_stays() {
        val rows = listOf(section("only", preview("tt1")), section("mixed", preview("tt1"), preview("tt2")), section("empty"))
        val result = hiding.sections(rows)
        assertEquals(listOf("mixed", "empty"), result.map { it.key })
        assertEquals(listOf("tt2"), result.first().items.map { it.id })
    }

    @Test
    fun search_discover_and_collections_are_filtered() {
        val search = hiding.search(SearchUiState(sections = listOf(section("s", preview("tt1"), preview("tt3")))))
        assertEquals(listOf("tt3"), search.sections.single().items.map { it.id })
        assertEquals(listOf("tt4"), hiding.discover(DiscoverUiState(items = listOf(preview("tt1"), preview("tt4")))).items.map { it.id })
        val tabs = hiding.tabs(listOf(FolderTab(label = "a", items = listOf(preview("tt1"), preview("tt5")))))
        assertEquals(listOf("tt5"), tabs.single().items.map { it.id })
    }

    @Test
    fun a_limited_profile_keeps_own_and_known_ratings_inside_the_limit_and_drops_the_rest() {
        val items = listOf(
            preview("tp", age = "TP"), preview("seven", age = "7"), preview("adult", age = "16"),
            preview("unknown"), preview("known"),
        )
        assertEquals(listOf("tp", "seven", "known"), kids.items(items).map { it.id })
    }

    @Test
    fun continue_watching_uses_what_is_known_about_the_title() {
        fun resume(id: String) = ContinueWatchingItem(
            parentMetaId = id, parentMetaType = "movie", videoId = id, title = id, subtitle = "", imageUrl = null,
            resumePositionMs = 0, durationMs = 0, progressFraction = 0f,
        )
        assertEquals(listOf("known"), kids.continueWatching(listOf(resume("known"), resume("other"))).map { it.parentMetaId })
        assertEquals(listOf("other"), hiding.continueWatching(listOf(resume("tt1"), resume("other"))).map { it.parentMetaId })
    }

    @Test
    fun hiding_and_the_age_limit_add_up() {
        val both = NotflixTitleFilter(hiding.hidden, kids.age)
        assertTrue(both.allows("movie", "known", null))
        assertFalse(both.allows("movie", "tt1", "TP"))
        assertFalse(both.allows("movie", "adult", "16"))
    }
}
