package com.notflix.mobile.settings

import com.nuvio.app.features.settings.SettingsPage
import kotlin.test.*

class NotflixSettingsCatalogTest {
    @Test fun seven_sections_keep_the_approved_order() {
        assertEquals(listOf("PROFILE", "PLAYBACK", "SUBTITLES", "HOME", "ACCOUNTS", "ADDONS", "SYSTEM"), NotflixSettingsSection.entries.map { it.name })
    }
    @Test fun every_existing_page_has_a_reachable_destination() {
        assertEquals(NotflixSettingsCatalog.nodes.size, NotflixSettingsCatalog.byId.size)
        for (page in SettingsPage.entries) {
            val destination = NotflixSettingsCatalog.destination(page)
            if (page == SettingsPage.Root) assertNull(destination) else {
                assertNotNull(destination, page.name)
                val path = NotflixSettingsCatalog.pathTo(destination)
                assertEquals(destination, path.last(), page.name)
                assertEquals(path.size, path.distinct().size, page.name)
                assertNull(NotflixSettingsCatalog.byId.getValue(path.first()).parent)
                path.zipWithNext().forEach { (parent, child) -> assertEquals(parent, NotflixSettingsCatalog.byId.getValue(child).parent) }
            }
        }
    }
    @Test fun returning_to_an_ancestor_does_not_duplicate_routes() {
        val path = NotflixSettingsCatalog.pathTo(SettingsPage.Streams.name)
        assertEquals(listOf("PLAYBACK", "PLAYBACK_ADVANCED", "PlaybackStreamSelection", "Streams"), path)
        assertEquals(path.dropLast(1), NotflixSettingsCatalog.open(path, "PlaybackStreamSelection"))
        assertEquals(listOf("HOME"), NotflixSettingsCatalog.open(path, "HOME"))
        assertEquals(emptyList(), NotflixSettingsCatalog.pathTo("removed-page"))
    }
    @Test fun basic_and_advanced_audio_fields_are_disjoint_and_complete() {
        val root = NotflixSettingsCatalog.byId.getValue("PLAYBACK").parts.single { it.page == SettingsPage.PlaybackAudio }
        val advanced = NotflixSettingsCatalog.byId.getValue("PlaybackAudio").parts.single()
        for (id in NotflixSettingsCatalog.audio + "PlaybackAudioSettings.settings_playback_remember_audio_delay") {
            assertTrue(root.includes(id) xor advanced.includes(id), id)
        }
    }
    @Test fun search_follows_relocated_basic_and_advanced_fields() {
        assertEquals("PLAYBACK", NotflixSettingsCatalog.searchDestination("playback-preferred-audio", SettingsPage.PlaybackAudio))
        assertEquals("SYSTEM", NotflixSettingsCatalog.searchDestination("app-language", SettingsPage.Appearance))
        assertEquals("SUBTITLE_STYLE", NotflixSettingsCatalog.searchDestination("playback-subtitle-font", SettingsPage.PlaybackSubtitles))
        assertEquals("PlaybackAudio", NotflixSettingsCatalog.searchDestination("playback-remember-audio-delay", SettingsPage.PlaybackAudio))
        assertEquals("TRAKT", NotflixSettingsCatalog.searchDestination("trakt-authentication", SettingsPage.TraktAuthentication))
        assertEquals("SIMKL", NotflixSettingsCatalog.searchDestination("simkl-authentication", SettingsPage.TraktAuthentication))
        assertEquals("MDBLIST_ACCOUNT", NotflixSettingsCatalog.searchDestination("mdblist-authentication", SettingsPage.TraktAuthentication))
        assertEquals("TRAILERS", NotflixSettingsCatalog.searchDestination("meta-trailers", SettingsPage.MetaScreen))
        assertEquals("CATALOGS", NotflixSettingsCatalog.searchDestination("home-catalogs", SettingsPage.Homescreen))
    }
    @Test fun trailers_and_subtitles_have_one_location_each() {
        val trailers = NotflixSettingsCatalog.byId.getValue("TRAILERS").parts.single { it.page == SettingsPage.MetaScreen }
        assertEquals(listOf("CATALOGS", "ContinueWatching", "TRAILERS"), NotflixSettingsCatalog.children("HOME").map { it.id })
        NotflixSettingsCatalog.trailer.forEach { assertTrue(trailers.includes(it)) }
        val basic = NotflixSettingsCatalog.byId.getValue("SUBTITLES").parts.single()
        val advanced = NotflixSettingsCatalog.byId.getValue("SUBTITLE_STYLE").parts.single()
        NotflixSettingsCatalog.subtitle.forEach { assertTrue(basic.includes(it)); assertFalse(advanced.includes(it)) }
    }
    @Test fun mdblist_credentials_can_be_opened_from_its_provider_page() {
        assertEquals(listOf("ACCOUNTS", "MDBLIST", "MDBLIST_KEY"), NotflixSettingsCatalog.pathTo("MDBLIST_KEY"))
        assertTrue(NotflixSettingsCatalog.byId.getValue("MDBLIST_KEY").parts.single().includes("MdbListSettingsPage.key"))
    }
    @Test fun numerical_lists_keep_custom_values_and_bounds_without_huge_allocations() {
        val values = notflixNumberOptions(0..Int.MAX_VALUE, 1, 12345)
        assertTrue(12345 in values)
        assertEquals(0, values.first())
        assertEquals(Int.MAX_VALUE, values.last())
        assertTrue(values.size <= 103)
        assertEquals(listOf(2, 3, 4, 5, 6), notflixNumberOptions(2..6, 1, 4))
    }
    @Test fun stale_reset_never_invokes_any_setter_and_stops_if_owner_changes() {
        var writes = 0
        val actions = List(2) { NotflixSettingsResetAction("test$it", NotflixSettingsSection.SYSTEM.title) { writes++ } }
        assertFalse(applyNotflixSettingsReset(actions) { false })
        assertEquals(0, writes)
        assertFalse(applyNotflixSettingsReset(actions) { writes == 0 })
        assertEquals(1, writes)
        writes = 0
        assertTrue(applyNotflixSettingsReset(actions) { true })
        assertEquals(2, writes)
    }
    @Test fun protected_profile_data_and_catalogs_have_no_reset_setters() {
        assertTrue(notflixSettingsResetActions(NotflixSettingsSection.PROFILE).isEmpty())
        assertTrue(notflixSettingsResetActions(NotflixSettingsSection.ADDONS).isEmpty())
        assertTrue("catalogPreferences" in notflixSettingsResetActions(NotflixSettingsSection.HOME).map { it.id })
        NotflixSettingsSection.entries.forEach { section ->
            val ids = notflixSettingsResetActions(section).map { it.id }
            assertEquals(ids.distinct(), ids)
            assertFalse(ids.any { id -> listOf("token", "key", "pin", "password", "hidden", "progress").any { it in id.lowercase() } })
        }
    }
}
