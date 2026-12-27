package com.nuvio.tv.core.util

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.R

/**
 * English messages that are written where there is no Context, or are saved and matched by their words (a
 * recording's problem), shown in the app's language. Only the display changes: what is made and stored stays
 * English. "%s" stands for a part that varies; that part is translated too if it is itself a known message.
 * A message that isn't listed is shown as it is.
 */
internal object KnownText {
    val messages: List<Pair<String, Int>> = listOf(
        "The addon's manifest couldn't be read." to R.string.music_err_addon_manifest,
        "That isn't a valid addon URL." to R.string.music_err_addon_url,
        "This addon requires BitChord app verification, which Nuvio can't provide." to R.string.music_err_addon_bitchord,
        "This addon asks for a sign-in Nuvio doesn't support yet." to R.string.music_err_addon_signin,
        "That addon doesn't hold this track." to R.string.music_err_addon_no_track,
        "This addon is rate limiting requests. Try again shortly." to R.string.music_err_addon_rate,
        "The addon returned HTTP %s." to R.string.music_err_addon_http,
        "That URL answered, but not with an addon manifest." to R.string.music_err_addon_not_manifest,
        "This addon doesn't offer search." to R.string.music_err_addon_no_search,
        "The addon's search answer wasn't JSON." to R.string.music_err_addon_search_json,
        "The addon's stream answer wasn't JSON." to R.string.music_err_addon_stream_json,
        "This addon returned a DRM-protected stream." to R.string.music_err_addon_drm,
        "This addon didn't return a stream." to R.string.music_err_addon_no_stream,
        "This track came from an addon that is no longer configured." to R.string.music_err_addon_gone,
        "%s is turned off in Music sources." to R.string.music_err_addon_off,
        "%s needs a lossless-capable output (HDMI, USB or wired)." to R.string.music_err_addon_lossless,
        "Couldn't download this track." to R.string.music_err_download,
        "Couldn't save a copy to your folder: %s" to R.string.music_err_download_copy,
        "Emby isn't connected." to R.string.music_err_emby_off,
        "Gemini answered, but not with a usable response." to R.string.music_err_gemini_response,
        "Gemini returned no suggestions." to R.string.music_err_gemini_none,
        "Gemini's suggestions weren't in the expected format." to R.string.music_err_gemini_format,
        "Gemini rejected the API key. Check it and try again." to R.string.music_err_gemini_key,
        "Gemini couldn't understand the request. Check the model name." to R.string.music_err_gemini_request,
        "Gemini rejected this API key, or it isn't allowed to use the Generative Language API." to R.string.music_err_gemini_not_allowed,
        "That Gemini model isn't available for this key." to R.string.music_err_gemini_model,
        "Gemini's quota for this key is used up. Try again later." to R.string.music_err_gemini_quota,
        "Gemini is having trouble right now. Try again shortly." to R.string.music_err_gemini_busy,
        "Gemini returned HTTP %s." to R.string.music_err_gemini_http,
        "Listen to or like a few tracks first, so Gemini has something to work from." to R.string.music_err_gemini_history,
        "Enter a username." to R.string.music_err_navidrome_user,
        "Enter a password." to R.string.music_err_navidrome_password,
        "Navidrome isn't connected." to R.string.music_err_navidrome_off,
        "This track couldn't be played." to R.string.music_err_track_play,
        "Playback failed: %s" to R.string.music_err_playback,
        "Last.fm login isn't configured for this build." to R.string.music_err_lastfm_build,
        "Enter your Last.fm username and password." to R.string.music_err_lastfm_enter,
        "Last.fm rejected the request." to R.string.music_err_lastfm_rejected,
        "Last.fm returned HTTP %s." to R.string.music_err_lastfm_http,
        "Spotify sign-in expired." to R.string.music_err_spotify_expired,
        "Spotify returned HTTP %s." to R.string.music_err_spotify_http,
        "Spotify's %s query failed." to R.string.music_err_spotify_query,
        "This track is age-restricted and can't be played here." to R.string.music_err_age,
        "This track isn't available in your country." to R.string.music_err_country,
        "This track is private." to R.string.music_err_private,
        "This track was removed over a copyright claim." to R.string.music_err_copyright,
        "This track has been removed or isn't available." to R.string.music_err_removed,
        "Sign in to play this track." to R.string.music_err_signin,
        "This track can't be played." to R.string.music_err_cant_play,
        "WebDAV returned HTTP %s." to R.string.music_err_webdav_http,
        "Couldn't start the party." to R.string.music_err_party_start,
        "Reading your Spotify library…" to R.string.music_progress_reading_own_library,
        "Reading %s library…" to R.string.music_progress_reading_library,
        "%s (%s of %s)…" to R.string.music_progress_count,
        "Because you listened to %s" to R.string.music_mix_because,
        "Daily Mix %s" to R.string.music_mix_daily,
        "The recording folder could not be created" to R.string.iptv_problem_folder_create,
        "Not enough storage space to record" to R.string.iptv_problem_no_space,
        "Stopped before anything was recorded" to R.string.iptv_problem_stopped_empty,
        "Nothing could be recorded from this channel" to R.string.iptv_problem_nothing,
        "The portal changed stream format during recording. Start a new recording." to R.string.iptv_problem_portal_format,
        "The portal changed its audio format during recording." to R.string.iptv_problem_portal_audio,
        "Encrypted portal streams cannot be recorded." to R.string.iptv_problem_portal_encrypted,
        "The provider answered HTTP %s" to R.string.iptv_problem_http,
        "Storage ran out, so it stopped early" to R.string.iptv_problem_storage_ran_out,
        "The provider closed the download early" to R.string.iptv_problem_closed_early,
        "The drive it was recording to was removed" to R.string.iptv_problem_drive_removed,
        "The Stalker stream connection dropped" to R.string.iptv_problem_stalker_dropped,
        "The connection dropped (%s)" to R.string.iptv_problem_dropped,
        "%s; it carried on from where it got to" to R.string.iptv_problem_carried_on,
        "%s; it reconnected where it could" to R.string.iptv_problem_reconnected,
        "%s while this box was playing another channel from the same provider (many accounts allow only one connection at a time)" to R.string.iptv_problem_other_channel,
        "%s while this device was playing another channel from the same provider (many accounts allow only one connection at a time)" to R.string.iptv_problem_other_channel,
        "The portal archive download ended before the whole programme was saved." to R.string.iptv_problem_archive_short,
        "This channel's stream couldn't be read" to R.string.iptv_problem_unreadable,
        "This channel is encrypted and can't be recorded" to R.string.iptv_problem_encrypted,
        "The other TV stopped sending this before it finished, so it may stop early" to R.string.iptv_problem_other_tv,
        "The app closed before it finished, so it stops early" to R.string.iptv_problem_closed_partial,
        "The app closed before anything was recorded" to R.string.iptv_problem_closed_empty,
        "The HLS replay sent nothing" to R.string.iptv_problem_hls_nothing,
        "Stopped early: the network folder couldn't take it (%s). What was recorded is kept" to R.string.iptv_problem_net_stopped,
        "copying to it couldn't keep up" to R.string.iptv_problem_net_slow,
        "The recording name could not be saved" to R.string.iptv_problem_name_save,
        "The name was saved on the network folder, but could not be updated here. Reopen Recordings" to R.string.iptv_problem_name_save_net,
        "The network folder isn't set up any more" to R.string.iptv_smb_gone,
        "The network folder didn't work" to R.string.iptv_smb_failed,
        "The network folder didn't work (%s)" to R.string.iptv_smb_failed_detail,
        "Wrong username or password for %s" to R.string.iptv_smb_password,
        "That account is turned off on %s" to R.string.iptv_smb_disabled,
        "That account's password has expired on %s" to R.string.iptv_smb_expired,
        "There's no shared folder called \"%s\" on %s" to R.string.iptv_smb_no_share,
        "That folder can't be saved to. Share it with Read/Write for this user" to R.string.iptv_smb_read_only,
        "That folder isn't there and couldn't be made" to R.string.iptv_smb_missing,
        "The network folder is full" to R.string.iptv_smb_full,
        "%s doesn't allow this. Make sure SMB 2 or 3 file sharing is turned on" to R.string.iptv_smb_version,
        "%s said no (%s)" to R.string.iptv_smb_said_no,
        "Couldn't find \"%s\". Try the computer's IP address instead (like 192.168.1.20)" to R.string.iptv_smb_unknown_host,
        "Couldn't reach %s. Check it's turned on, on the same network, and that file sharing is on" to R.string.iptv_smb_unreachable,
        "%s didn't answer in time. Check it's awake and on the same network" to R.string.iptv_smb_timeout,
        "%s only offers old file sharing (SMB 1). Turn on SMB 2 or 3 on it" to R.string.iptv_smb_old,
        "A test file couldn't be saved there in full" to R.string.iptv_smb_test_short,
        "%s didn't offer its list of shared folders" to R.string.iptv_smb_no_list,
        "The computer wouldn't give its list of shared folders" to R.string.iptv_smb_list_refused,
        "This user isn't allowed to see the list of shared folders" to R.string.iptv_smb_list_forbidden,
        "Couldn't connect." to R.string.music_navidrome_connect_failed,
        "Couldn't start the radio." to R.string.music_player_radio_failed,
        "No radio tracks were found." to R.string.music_player_no_radio,
        "The playlist couldn't be imported." to R.string.music_integrations_import_failed,
        "Discover Weekly" to R.string.music_discover_weekly,
        "Liked Songs" to R.string.music_p2_liked_songs,
        "Add a Gemini API key first." to R.string.music_gemini_add_first,
        "No network folder is set up" to R.string.iptv_recorder_no_network_folder,
        "Every day" to R.string.iptv_recorder_every_day,
        "Weekdays" to R.string.iptv_recorder_weekdays,
        "Weekends" to R.string.iptv_recorder_weekends,
        // Why a Live TV channel won't play: also written in the Start-Up Report, which stays English.
        "Provider refused the stream (HTTP %s): account limit, expired, or blocked" to R.string.iptv_player_err_refused,
        "Stream not found (HTTP 404). Try another stream format in the playlist's settings" to R.string.iptv_player_err_not_found,
        "Too many connections on this account (HTTP %s)" to R.string.iptv_player_err_too_many,
        "Provider's server error (HTTP %s)" to R.string.iptv_player_err_server_error,
        "Provider answered HTTP %s" to R.string.iptv_problem_http,
        "The provider isn't sending this channel properly right now" to R.string.iptv_player_err_not_sending,
        "Can't reach the provider right now" to R.string.iptv_player_err_unreachable,
        "The provider doesn't have this channel's stream right now" to R.string.iptv_player_err_no_stream,
        "This channel is protected and couldn't be unlocked" to R.string.iptv_player_err_protected,
        "This TV couldn't play this channel's picture or sound" to R.string.iptv_player_err_cant_play,
        "This channel isn't playing right now" to R.string.iptv_player_err_not_playing,
        "Stream ended" to R.string.iptv_player_err_ended,
        "Catch-up didn't start: the provider sent nothing for this show" to R.string.iptv_player_err_catchup_nothing,
        "This channel's add-on details are damaged. Update the playlist." to R.string.iptv_player_err_addon_damaged,
        "%s has no link at the moment. Try again later or pick another channel." to R.string.iptv_player_err_addon_no_link,
        "Couldn't reach the add-on for %s. If it's an app on this TV (like CNCVerse Bridge), open it and try again." to R.string.iptv_player_err_addon_unreachable,
        "The add-on for %s didn't answer. If it's an app on this TV (like CNCVerse Bridge), make sure it's running, then try again." to R.string.iptv_player_err_addon_no_answer,
        "The channel no longer exists" to R.string.iptv_player_err_list_gone,
        "No titles could be loaded from its lists" to R.string.iptv_player_err_list_empty,
        "No playable stream was found for %s" to R.string.iptv_player_err_list_no_stream,
        "The channel is not playing anything" to R.string.iptv_player_err_list_idle,
        "That source is not ready (not cached on your debrid service)" to R.string.iptv_player_err_source_not_ready,
    )

    private val exact: Map<String, Int> = messages.filter { "%s" !in it.first }.toMap()

    /** The most specific first: the pattern with the most fixed text wins. */
    private val patterns: List<Pair<Regex, Int>> = messages.filter { "%s" in it.first }
        .sortedByDescending { it.first.replace("%s", "").length }
        .map { (english, id) ->
            Regex(english.split("%s").joinToString("(.*?)") { Regex.escape(it) }, RegexOption.DOT_MATCHES_ALL) to id
        }

    /** The resource for [message] and the varying parts in it, or null when it isn't a known message. */
    fun match(message: String): Pair<Int, List<String>>? {
        exact[message]?.let { return it to emptyList() }
        for ((regex, id) in patterns) {
            val found = regex.matchEntire(message) ?: continue
            return id to found.groupValues.drop(1)
        }
        return null
    }

    fun of(context: Context, message: String): String {
        val (id, parts) = match(message) ?: return message
        val text = context.withAppLocale()
        return if (parts.isEmpty()) text.getString(id)
        else text.getString(id, *parts.map { of(context, it) }.toTypedArray())
    }
}

/** [message] in the app's language (see [KnownText]). */
@Composable
internal fun knownText(message: String): String = KnownText.of(LocalContext.current, message)
