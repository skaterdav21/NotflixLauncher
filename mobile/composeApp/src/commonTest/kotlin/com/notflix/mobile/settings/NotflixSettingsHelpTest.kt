package com.notflix.mobile.settings

import nuvio.composeapp.generated.resources.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NotflixSettingsHelpTest {

    @Test
    fun key_navigation_and_feature_ids_resolve_to_curated_help() {
        assertEquals(Res.string.notflix_settings_help_section_profile, NotflixSettingsHelpRegistry.helpResFor("navigate.PROFILE"))
        assertEquals(Res.string.notflix_settings_help_section_playback, NotflixSettingsHelpRegistry.helpResFor("sidebar.PLAYBACK"))
        assertEquals(Res.string.notflix_settings_help_advanced, NotflixSettingsHelpRegistry.helpResFor("navigate.PLAYBACK_ADVANCED"))
        assertEquals(Res.string.notflix_settings_help_direct_play, NotflixSettingsHelpRegistry.helpResFor("notflix_direct_play"))
        assertEquals(Res.string.notflix_settings_help_p2p, NotflixSettingsHelpRegistry.helpResFor("navigate.PlaybackP2p"))
        assertEquals(Res.string.notflix_settings_help_buffer, NotflixSettingsHelpRegistry.helpResFor("navigate.PlaybackBuffer"))
        assertEquals(Res.string.notflix_settings_help_trailers, NotflixSettingsHelpRegistry.helpResFor("navigate.TRAILERS"))
        assertEquals(Res.string.notflix_settings_help_config_transfer, NotflixSettingsHelpRegistry.helpResFor("notflix_config_export"))
        assertNull(NotflixSettingsHelpRegistry.helpResFor(null))
        assertNull(NotflixSettingsHelpRegistry.helpResFor("   "))
    }
}
