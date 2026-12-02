package com.notflix.mobile.settings

import com.nuvio.app.features.settings.SettingsPage
import java.io.File
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Compare presentation destinations with the actual rows, including platform-dependent rows. */
class NotflixSettingsInventoryTest {
    @Test fun retained_rows_have_one_destination_and_removed_design_rows_have_none() {
        val sources = mapOf(
            "PlaybackAudioSettings" to SettingsPage.PlaybackAudio,
            "PlaybackPlayerSettings" to SettingsPage.PlaybackPlayer,
            "PlaybackStreamSettings" to SettingsPage.PlaybackStreamSelection,
            "PlaybackUpNextSettings" to SettingsPage.PlaybackUpNext,
            "PlaybackSubtitleSettings" to SettingsPage.PlaybackSubtitles,
            "SubtitleAppearanceSettings" to SettingsPage.PlaybackSubtitles,
            "AutoSyncPlaybackSettings" to SettingsPage.PlaybackSubtitles,
            "PlaybackSkipSettings" to SettingsPage.PlaybackSkipSegments,
            "AppearanceSettingsPage" to SettingsPage.Appearance,
            "MetaScreenSettingsPage" to SettingsPage.MetaScreen,
            "HomescreenSettingsPage" to SettingsPage.Homescreen,
            "AboutSettingsPage" to SettingsPage.About,
            "UpdateChannelSettings" to SettingsPage.About,
            "TmdbSettingsPage" to SettingsPage.TmdbEnrichment,
            "MdbListSettingsPage" to SettingsPage.MdbListRatings,
        )
        var checked = 0
        sources.forEach { (source, legacy) ->
            val text = File("src/commonMain/kotlin/com/nuvio/app/features/settings/$source.kt").readText()
            val ids = Regex("settingId = \"([^\"]+)\"").findAll(text).map { it.groupValues[1] }.toSet()
            assertTrue(ids.isNotEmpty(), source)
            ids.forEach { id ->
                val retained = when (source) {
                    "AppearanceSettingsPage" -> id in NotflixSettingsCatalog.language
                    "MetaScreenSettingsPage" -> id in NotflixSettingsCatalog.trailer
                    "HomescreenSettingsPage" -> id == "HomescreenSettingsPage.catalogs"
                    else -> true
                }
                val destinations = NotflixSettingsCatalog.nodes.filter { node -> node.parts.any { it.page == legacy && it.includes(id) } }
                assertEquals(if (retained) 1 else 0, destinations.size, "$id -> ${destinations.map { it.id }}")
                checked++
            }
        }
        assertTrue(checked >= 70, "Unexpectedly small source inventory: $checked")
    }
}
