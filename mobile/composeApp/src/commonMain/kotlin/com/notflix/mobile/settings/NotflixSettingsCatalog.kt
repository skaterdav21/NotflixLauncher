package com.notflix.mobile.settings

import com.nuvio.app.features.settings.SettingsPage
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource

/** Presentation only. Every leaf renders the existing settings and uses its existing setters. */
internal enum class NotflixSettingsSection(val title: StringResource) {
    PROFILE(Res.string.notflix_settings_profile_account),
    PLAYBACK(Res.string.notflix_settings_playback),
    SUBTITLES(Res.string.notflix_settings_subtitles),
    HOME(Res.string.notflix_settings_home),
    DOWNLOADS(Res.string.notflix_settings_downloads),
    ACCOUNTS(Res.string.notflix_settings_connected_accounts),
    ADDONS(Res.string.notflix_settings_addons),
    SYSTEM(Res.string.notflix_settings_system),
}

internal data class NotflixSettingsPart(
    val page: SettingsPage,
    val only: Set<String>? = null,
    val except: Set<String> = emptySet(),
) {
    fun includes(id: String?): Boolean = id == null || (id !in except && (only == null || id in only))
}

internal data class NotflixSettingsNode(
    val id: String,
    val section: NotflixSettingsSection,
    val title: StringResource,
    val parent: String? = section.name,
    val parts: List<NotflixSettingsPart> = emptyList(),
)

internal object NotflixSettingsCatalog {
    val audio = setOf("PlaybackAudioSettings.settings_playback_preferred_audio_language", "PlaybackAudioSettings.settings_playback_secondary_audio_language")
    val source = setOf("PlaybackStreamSettings.settings_playback_stream_selection_mode")
    val next = setOf("PlaybackUpNextSettings.settings_playback_auto_play_next_episode")
    val player = setOf("PlaybackPlayerSettings.settings_playback_player_preference")
    val subtitle = setOf(
        "PlaybackSubtitleSettings.settings_playback_preferred_subtitle_language",
        "PlaybackSubtitleSettings.settings_playback_secondary_subtitle_language",
        "PlaybackSubtitleSettings.settings_playback_subtitle_strip_sdh",
        "PlaybackSubtitleSettings.settings_playback_subtitle_use_forced",
        "SubtitleAppearanceSettings.settings_playback_subtitle_size",
        "SubtitleAppearanceSettings.settings_playback_subtitle_text_color",
        "SubtitleAppearanceSettings.settings_playback_subtitle_outline",
        "SubtitleAppearanceSettings.settings_playback_subtitle_outline_color",
        "SubtitleAppearanceSettings.settings_playback_subtitle_vertical_offset",
    )
    val anime = setOf("PlaybackSkipSettings.settings_playback_anime_skip", "PlaybackSkipSettings.settings_playback_anime_skip_client_id")
    val introDbKey = setOf("PlaybackSkipSettings.settings_playback_introdb_api_key")
    val tmdbKey = setOf("TmdbSettingsPage.key")
    val tmdbTrailer = setOf("TmdbSettingsPage.settings_tmdb_module_trailers")
    val mdbKey = setOf("MdbListSettingsPage.key")
    val trailer = setOf("MetaScreenSettingsPage.settings_meta_hero_trailer_playback", "MetaScreenSettingsPage.trailers")
    val language = setOf("AppearanceSettingsPage.settings_appearance_app_language")
    val updates = setOf("UpdateChannelSettings.updates_channel_title", "AboutSettingsPage.compose_settings_root_check_updates_title")
    private fun part(page: SettingsPage, only: Set<String>? = null, except: Set<String> = emptySet()) = NotflixSettingsPart(page, only, except)

    val nodes: List<NotflixSettingsNode> = buildList {
        NotflixSettingsSection.entries.forEach { section ->
            val parts = when (section) {
                NotflixSettingsSection.PLAYBACK -> listOf(part(SettingsPage.PlaybackAudio, audio), part(SettingsPage.PlaybackStreamSelection, source), part(SettingsPage.PlaybackUpNext, next), part(SettingsPage.PlaybackPlayer, player))
                NotflixSettingsSection.SUBTITLES -> listOf(part(SettingsPage.PlaybackSubtitles, subtitle))
                NotflixSettingsSection.SYSTEM -> listOf(part(SettingsPage.Appearance, language))
                else -> emptyList()
            }
            add(NotflixSettingsNode(section.name, section, section.title, parent = null, parts = parts))
        }
        fun leaf(page: SettingsPage, section: NotflixSettingsSection, parent: String = section.name, except: Set<String> = emptySet(), only: Set<String>? = null) {
            add(NotflixSettingsNode(page.name, section, page.titleRes, parent, listOf(part(page, only, except))))
        }
        fun advanced(section: NotflixSettingsSection) = (section.name + "_ADVANCED").also {
            add(NotflixSettingsNode(it, section, Res.string.notflix_settings_advanced_options))
        }
        val playback = advanced(NotflixSettingsSection.PLAYBACK)
        val subtitles = advanced(NotflixSettingsSection.SUBTITLES)
        val accounts = advanced(NotflixSettingsSection.ACCOUNTS)
        val system = advanced(NotflixSettingsSection.SYSTEM)
        leaf(SettingsPage.Account, NotflixSettingsSection.PROFILE)
        leaf(SettingsPage.PlaybackSkipSegments, NotflixSettingsSection.PLAYBACK, except = anime + introDbKey)
        leaf(SettingsPage.PlaybackAudio, NotflixSettingsSection.PLAYBACK, playback, audio)
        leaf(SettingsPage.PlaybackStreamSelection, NotflixSettingsSection.PLAYBACK, playback, source)
        leaf(SettingsPage.PlaybackPlayer, NotflixSettingsSection.PLAYBACK, playback, player)
        leaf(SettingsPage.PlaybackUpNext, NotflixSettingsSection.PLAYBACK, playback, next)
        leaf(SettingsPage.PlaybackVideo, NotflixSettingsSection.PLAYBACK, playback)
        leaf(SettingsPage.PlaybackBuffer, NotflixSettingsSection.PLAYBACK, playback)
        leaf(SettingsPage.PlaybackP2p, NotflixSettingsSection.PLAYBACK, playback)
        leaf(SettingsPage.PlaybackInterface, NotflixSettingsSection.PLAYBACK, playback)
        leaf(SettingsPage.ContinueWatching, NotflixSettingsSection.HOME)
        leaf(SettingsPage.Streams, NotflixSettingsSection.PLAYBACK, SettingsPage.PlaybackStreamSelection.name)
        add(NotflixSettingsNode("SUBTITLE_STYLE", NotflixSettingsSection.SUBTITLES, Res.string.settings_playback_section_subtitle_rendering, subtitles, listOf(part(SettingsPage.PlaybackSubtitles, except = subtitle))))
        add(NotflixSettingsNode("TRAILERS", NotflixSettingsSection.HOME, Res.string.notflix_settings_trailers, parts = listOf(part(SettingsPage.MetaScreen, trailer), part(SettingsPage.TmdbEnrichment, tmdbTrailer))))
        leaf(SettingsPage.TmdbEnrichment, NotflixSettingsSection.ACCOUNTS, except = tmdbKey + tmdbTrailer)
        add(NotflixSettingsNode("TMDB_KEY", NotflixSettingsSection.ACCOUNTS, SettingsPage.TmdbEnrichment.titleRes, accounts, listOf(part(SettingsPage.TmdbEnrichment, tmdbKey))))
        add(NotflixSettingsNode("MDBLIST", NotflixSettingsSection.ACCOUNTS, Res.string.tracking_source_mdblist,
            NotflixSettingsSection.ACCOUNTS.name))
        add(NotflixSettingsNode(SettingsPage.MdbListRatings.name, NotflixSettingsSection.ACCOUNTS, Res.string.settings_mdb_section_title, "MDBLIST", listOf(part(SettingsPage.MdbListRatings, except = mdbKey))))
        add(NotflixSettingsNode("MDBLIST_KEY", NotflixSettingsSection.ACCOUNTS, Res.string.settings_mdb_api_key_title, "MDBLIST", listOf(part(SettingsPage.MdbListRatings, mdbKey))))
        leaf(SettingsPage.Debrid, NotflixSettingsSection.ACCOUNTS)
        add(NotflixSettingsNode("LIBRARY_PROGRESS", NotflixSettingsSection.ACCOUNTS, Res.string.settings_tracking_data_sources,
            accounts, listOf(part(SettingsPage.TraktAuthentication, except = setOf("TrackingProviderCards.trakt", "TrackingProviderCards.simkl", "TrackingProviderCards.mdblist", "TrackingSettingsPage.mdblist_lists")))))
        add(NotflixSettingsNode("TRAKT", NotflixSettingsSection.ACCOUNTS, Res.string.compose_settings_page_trakt,
            parts = listOf(part(SettingsPage.TraktAuthentication, setOf("TrackingProviderCards.trakt")))))
        add(NotflixSettingsNode("SIMKL", NotflixSettingsSection.ACCOUNTS, Res.string.tracking_source_simkl,
            parts = listOf(part(SettingsPage.TraktAuthentication, setOf("TrackingProviderCards.simkl")))))
        add(NotflixSettingsNode("MDBLIST_ACCOUNT", NotflixSettingsSection.ACCOUNTS, Res.string.settings_tracking_mdblist_section,
            "MDBLIST", listOf(part(SettingsPage.TraktAuthentication, setOf("TrackingProviderCards.mdblist", "TrackingSettingsPage.mdblist_lists")))))
        add(NotflixSettingsNode("ANIME_SKIP", NotflixSettingsSection.ACCOUNTS, Res.string.notflix_settings_anime_skip, parts = listOf(part(SettingsPage.PlaybackSkipSegments, anime))))
        // Keep service-specific fields and original authentication gates in the original components.
        add(NotflixSettingsNode("INTRO_DB_KEY", NotflixSettingsSection.ACCOUNTS, Res.string.settings_playback_introdb_api_key, accounts, listOf(part(SettingsPage.PlaybackSkipSegments, introDbKey))))
        leaf(SettingsPage.Addons, NotflixSettingsSection.ADDONS)
        leaf(SettingsPage.Plugins, NotflixSettingsSection.ADDONS)
        leaf(SettingsPage.MediaServers, NotflixSettingsSection.ADDONS)
        leaf(SettingsPage.MediaServer, NotflixSettingsSection.ADDONS, SettingsPage.MediaServers.name)
        leaf(SettingsPage.About, NotflixSettingsSection.SYSTEM, except = updates)
        add(NotflixSettingsNode("UPDATES", NotflixSettingsSection.SYSTEM, Res.string.notflix_settings_updates,
            parts = listOf(part(SettingsPage.About, updates))))
        add(NotflixSettingsNode("CATALOGS", NotflixSettingsSection.HOME, Res.string.settings_homescreen_section_catalogs,
            parts = listOf(part(SettingsPage.Homescreen, setOf("HomescreenSettingsPage.catalogs")))))
        leaf(SettingsPage.SupportersContributors, NotflixSettingsSection.SYSTEM, SettingsPage.About.name)
        leaf(SettingsPage.LicensesAttributions, NotflixSettingsSection.SYSTEM, SettingsPage.About.name)
        leaf(SettingsPage.Notifications, NotflixSettingsSection.SYSTEM)
        leaf(SettingsPage.Advanced, NotflixSettingsSection.SYSTEM, system)
    }
    val byId = nodes.associateBy { it.id }

    fun destination(page: SettingsPage): String? = when (page) {
        SettingsPage.Root -> null
        SettingsPage.Playback -> NotflixSettingsSection.PLAYBACK.name
        SettingsPage.PlaybackSubtitles -> NotflixSettingsSection.SUBTITLES.name
        SettingsPage.Integrations -> NotflixSettingsSection.ACCOUNTS.name
        SettingsPage.TraktAuthentication -> NotflixSettingsSection.ACCOUNTS.name
        SettingsPage.ContentDiscovery -> NotflixSettingsSection.ADDONS.name
        SettingsPage.Appearance, SettingsPage.Layout, SettingsPage.PosterCustomization -> NotflixSettingsSection.HOME.name
        SettingsPage.Homescreen -> "CATALOGS"
        SettingsPage.MetaScreen -> "TRAILERS"
        else -> page.name
    }

    fun pathTo(id: String?): List<String> {
        if (id == null) return emptyList()
        val node = byId[id] ?: return emptyList()
        return pathTo(node.parent) + id
    }

    fun children(id: String): List<NotflixSettingsNode> {
        val order = when (id) {
            "HOME" -> listOf("CATALOGS", SettingsPage.ContinueWatching.name, "TRAILERS")
            "PLAYBACK_ADVANCED" -> listOf("PlaybackStreamSelection", "PlaybackAudio", "PlaybackVideo", "PlaybackBuffer", "PlaybackP2p", "PlaybackPlayer", "PlaybackInterface", "PlaybackUpNext")
            "MDBLIST" -> listOf("MDBLIST_KEY", "MDBLIST_ACCOUNT", "MdbListRatings")
            else -> emptyList()
        }
        return nodes.filter { it.parent == id }.sortedBy { node ->
            if (order.isNotEmpty()) order.indexOf(node.id).takeIf { it >= 0 } ?: Int.MAX_VALUE
            else if (node.id.endsWith("_ADVANCED")) 1 else 0
        }
    }

    fun open(path: List<String>, id: String): List<String> {
        val existing = path.indexOf(id)
        return if (existing >= 0) path.take(existing + 1) else pathTo(id)
    }

    fun searchDestination(key: String, page: SettingsPage): String? = when (key) {
        "app-language" -> "SYSTEM"
        "appearance" -> "HOME"
        "trakt-authentication" -> "TRAKT"
        "simkl-authentication" -> "SIMKL"
        "mdblist-authentication" -> "MDBLIST_ACCOUNT"
        "trakt-library-source", "trakt-watch-progress", "trakt-continue-watching-window",
        "trakt-comments", "trakt-more-like-this-source" -> "LIBRARY_PROGRESS"
        "home-catalogs" -> "CATALOGS"
        "meta-trailers", "tmdb-trailers" -> "TRAILERS"
        "tmdb-key", "tmdb-api-key" -> "TMDB_KEY"
        "mdblist-key", "mdblist-api-key" -> "MDBLIST_KEY"
        "recent-searches" -> null
        "playback-preferred-audio", "playback-secondary-audio", "playback-stream-mode",
        "playback-auto-play-next", "playback-external-player" -> "PLAYBACK"
        "playback-subtitle-font", "playback-subtitle-background-opacity", "playback-subtitle-background-roundness",
        "playback-subtitle-shadow", "playback-libass", "playback-libass-render-mode", "playback-libass-render" -> "SUBTITLE_STYLE"
        "playback-anime-skip", "playback-anime-skip-client" -> "ANIME_SKIP"
        else -> destination(page)
    }
}
