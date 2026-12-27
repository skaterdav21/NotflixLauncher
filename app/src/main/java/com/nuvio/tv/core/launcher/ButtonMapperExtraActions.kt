package com.nuvio.tv.core.launcher

import android.content.Context
import android.content.Intent
import com.nuvio.tv.core.media.NowPlaying
import com.nuvio.tv.core.media.NowPlayingSource
import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.youtube.NuTubeOldNames

/**
 * The side menu's pages a remote button can open (Button Mapper's "Pages" section), beyond the
 * ones that have their own action already (Home, Search, Library, Settings, Live TV).
 *
 * [id] is what is saved, so it must never change; [route] is where the page lives.
 */
enum class MappablePage(val id: String, val route: String) {
    DISCOVER("DISCOVER", Screen.Discover.route),
    NUTUBE("NUTUBE", Screen.YouTube.route),
    MUSIC("MUSIC", Screen.Music.route),
    APPS("APPS", Screen.Apps.route),
    CALENDAR("CALENDAR", Screen.Calendar.route),
    SPORTS("SPORTS", Screen.Sports.route),
    ON_DEMAND("ON_DEMAND", Screen.OnDemand.route),
    RECORDINGS("RECORDINGS", Screen.Recordings.route),
    DOWNLOADS("DOWNLOADS", Screen.DownloadsPage.route),
    COLLECTIONS("COLLECTIONS", Screen.Collections.route);

    companion object {
        fun fromId(id: String): MappablePage? =
            if (id == NuTubeOldNames.PAGE_ID) NUTUBE else entries.firstOrNull { it.id == id }
    }
}

/** Storage keys and parsing for the actions in this file; [ButtonAction.fromStorageKey] asks here first. */
internal object ButtonMapperExtraActions {
    const val OPEN_PAGE_PREFIX = "OPEN_PAGE:"

    fun fromStorageKey(value: String): ButtonAction? {
        if (value.startsWith(OPEN_PAGE_PREFIX)) {
            return MappablePage.fromId(value.removePrefix(OPEN_PAGE_PREFIX))?.let { ButtonAction.OpenPage(it) }
        }
        return when (value) {
            ButtonAction.OpenQuickSettings.storageKey -> ButtonAction.OpenQuickSettings
            ButtonAction.OpenGoogleHome.storageKey -> ButtonAction.OpenGoogleHome
            ButtonAction.OpenNowPlaying.storageKey -> ButtonAction.OpenNowPlaying
            ButtonAction.BackgroundAudioPlayPause.storageKey -> ButtonAction.BackgroundAudioPlayPause
            ButtonAction.OpenRecentApps.storageKey -> ButtonAction.OpenRecentApps
            else -> null
        }
    }

    /** Google TV's Google Home panel (the gear menu's Google Home tile), or null where the TV has none. */
    fun googleHomeIntent(context: Context): Intent? = runCatching {
        Intent().setClassName(
            "com.google.android.apps.tv.dreamx",
            "com.google.android.libraries.tv.smarthome.core.SmartHomeMainActivity",
        )
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .takeIf { context.packageManager.resolveActivity(it, 0) != null }
    }.getOrNull()

    /** Something is playing or paused that Home's Now playing card can show. */
    fun nowPlayingSource(): NowPlayingSource? = (NowPlaying.card.value ?: NowPlaying.current.value)?.source

    /** Another app's audio: opens that app on its player. False when it isn't another app's. */
    fun openExternalNowPlaying(context: Context): Boolean {
        val now = NowPlaying.card.value ?: NowPlaying.current.value ?: return false
        if (now.source != NowPlayingSource.EXTERNAL) return false
        return NowPlaying.open(context, now.packageName) {
            val pm = context.packageManager
            val intent = pm.getLeanbackLaunchIntentForPackage(now.packageName) ?: pm.getLaunchIntentForPackage(now.packageName)
            intent != null && runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        }
    }

    /** Nuvio's own audio (Music, a nuTube video carried on as sound): its Now Playing or video again. */
    fun openInAppNowPlaying(): Boolean {
        val now = NowPlaying.card.value ?: NowPlaying.current.value ?: return false
        if (now.source == NowPlayingSource.EXTERNAL) return false
        NowPlaying.openInApp(now)
        return true
    }

    /** Pauses or resumes what Home's Now playing card follows; false when nothing is. */
    fun toggleBackgroundAudio(): Boolean {
        if (nowPlayingSource() == null) return false
        NowPlaying.playPause()
        return true
    }
}
