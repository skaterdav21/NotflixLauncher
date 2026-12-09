package com.nuvio.tv.ui.screens.settings

import com.nuvio.tv.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class NotflixSettingsHelpTest {

    @Test
    fun every_settings_section_has_contextual_help() {
        NotflixSettingsSection.entries.forEach { section ->
            assertNotNull(NotflixSettingsHelpRegistry.sectionHelpRes(section))
        }
    }

    @Test
    fun key_navigation_and_feature_ids_resolve_to_curated_help() {
        assertEquals(R.string.notflix_settings_help_section_playback, NotflixSettingsHelpRegistry.helpResFor("navigate.PLAYBACK"))
        assertEquals(R.string.notflix_settings_help_advanced, NotflixSettingsHelpRegistry.helpResFor("navigate.PLAYBACK_ADVANCED"))
        assertEquals(R.string.notflix_settings_help_direct_play, NotflixSettingsHelpRegistry.helpResFor("notflix_direct_play"))
        assertEquals(R.string.notflix_settings_help_p2p, NotflixSettingsHelpRegistry.helpResFor("navigate.P2P"))
        assertEquals(R.string.notflix_settings_help_buffer, NotflixSettingsHelpRegistry.helpResFor("navigate.BUFFER"))
        assertEquals(R.string.notflix_settings_help_trailers, NotflixSettingsHelpRegistry.helpResFor("navigate.TRAILERS"))
        assertEquals(R.string.notflix_settings_help_custom_posters, NotflixSettingsHelpRegistry.helpResFor("navigate.CUSTOM_POSTERS"))
        assertEquals(R.string.notflix_settings_help_experience, NotflixSettingsHelpRegistry.helpResFor("experience_mode"))
    }

    @Test
    fun resolveEntry_prefers_curated_text_and_falls_back_to_subtitle() {
        val curated = NotflixSettingsHelpRegistry.resolveEntry(
            id = "notflix_direct_play",
            title = "Solo Play",
            subtitle = "Short",
            curatedDescription = "Detailed explanation"
        )
        assertEquals("Detailed explanation", curated?.description)

        val fallback = NotflixSettingsHelpRegistry.resolveEntry(
            id = "custom_row",
            title = "Audio delay",
            subtitle = "Shift audio timing",
            curatedDescription = null
        )
        assertEquals("Shift audio timing", fallback?.description)

        assertNull(
            NotflixSettingsHelpRegistry.resolveEntry(
                id = "empty_row",
                title = "Empty",
                subtitle = "   ",
                curatedDescription = null
            )
        )
    }
}
