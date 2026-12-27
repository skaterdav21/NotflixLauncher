/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import android.content.Context
import android.content.Intent
import com.music.bitchord.data.LikeState
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.innertube.Innertube
import com.music.bitchord.data.webdav.WebDavAuth
import com.nuvio.tv.radio.prepareRadio
import com.nuvio.tv.youtube.AccountScope
import com.nuvio.tv.youtube.YouTubeAccountScopes
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// One set of caches, services and jobs per open profile. Accessors below preserve
// Nuvio One's call sites while allowing the entire session to be discarded.
internal class MusicRuntime(val profile: Int, val account: AccountScope) {
    val job = SupervisorJob()
    @Volatile var removed = false
        private set

    fun removeData() {
        removed = true
        job.cancel()
    }
    fun name(base: String) = "${base}_p$profile"
    val localMusicRepository by lazy { LocalMusicRepositoryStore(this) }
    val musicAccountRepository by lazy { MusicAccountRepositoryStore(this) }
    val musicAddonRegistry by lazy { MusicAddonRegistryStore(this) }
    val musicDownloads by lazy { MusicDownloadsStore(this) }
    val musicDriveUploader by lazy { MusicDriveUploaderStore(this) }
    val musicEmby by lazy { MusicEmbyStore(this) }
    val musicEqualizer by lazy { MusicEqualizerStore(this) }
    val musicFeedCache by lazy { MusicFeedCacheStore(this) }
    val musicGemini by lazy { MusicGeminiStore(this) }
    val musicLibrary by lazy { MusicLibraryStore(this) }
    val musicListenBrainz by lazy { MusicListenBrainzStore(this) }
    val musicListeningStore by lazy { MusicListeningStorage(this) }
    val musicLosslessOutput by lazy { MusicLosslessOutputStore(this) }
    val musicMoodCovers by lazy { MusicMoodCoversStore(this) }
    val musicNavidrome by lazy { MusicNavidromeStore(this) }
    val musicNavidromeSync by lazy { MusicNavidromeSyncStore(this) }
    val musicNavidromeSetup by lazy { MusicNavidromeSetupStore(this) }
    val musicPartyManager by lazy { MusicPartyManagerStore(this) }
    val musicPhoneSetup by lazy { MusicPhoneSetupStore() }
    val musicPlayer by lazy { MusicPlayerStore(this) }
    val musicQueueStore by lazy { MusicQueueStorage(this) }
    val musicScrobbler by lazy { MusicScrobblerStore(this) }
    val musicSecurePreferences by lazy { MusicSecurePreferencesStore(this) }
    val musicSettings by lazy { MusicSettingsStore(profile, job) }
    val musicShareServerManager by lazy { MusicShareServerManagerStore(this) }
    val musicSpotify by lazy { MusicSpotifyStore(this) }
    val musicSpotifyImport by lazy { MusicSpotifyImportStore(this) }
    val musicSpotifyWebSession by lazy { MusicSpotifyWebSessionStore(this) }
    val musicStreamResolver by lazy { MusicStreamResolverStore(this) }
    val musicWebDav by lazy { MusicWebDavStore(this) }

    // Open keysets and cold files away from the TV's UI thread. A broken
    // keystore must not take IPTV or the personal file picker down with it.
    fun prepare(app: Context) {
        MusicImport.run(app, this)
        MusicHomeRows.init(app)
        MusicHomeRows.useProfile(profile)
        MusicHomePins.init(app)
        prepareRadio(app)
        for (store in listOf("nuvio_music_queue", "nuvio_music_library", "nuvio_music_addons_secure",
                "nuvio_music_lastfm_secure", "nuvio_music_listenbrainz_secure", "nuvio_music_webdav", "nuvio_music_navidrome",
                "nuvio_music_drive", "nuvio_music_emby", "music_spotify_web_secure")) {
            musicSecurePreferences.open(app, store)
        }
    }

    fun close(app: Context) {
        if (current !== this) return
        job.cancel()
        musicPartyManager.stop()
        musicPhoneSetup.stop()
        musicNavidromeSetup.stop()
        musicShareServerManager.stop()
        app.stopService(Intent(app, MusicPlaybackService::class.java))
        app.stopService(Intent(app, MusicDownloadService::class.java))
        musicPlayer.release()
        musicDownloads.close()
        WebDavAuth.update(null, null)
        Innertube.cookie = null
        LikeState.clear()
        YtMusicRepository.invalidateHistoryCache()
        current = null
    }

    companion object {
        private val _open = MutableStateFlow<MusicRuntime?>(null)
        /** The open runtime, to follow from outside Music (see [InAppMusic]). */
        val open: StateFlow<MusicRuntime?> = _open.asStateFlow()

        var current: MusicRuntime?
            get() = _open.value
            private set(value) { _open.value = value }

        /** Opens Music for [profile] once [prepare] has read its files. Callers go through [InAppMusic.open]. */
        suspend fun attach(profile: Int, account: AccountScope, prepare: suspend (MusicRuntime) -> Unit): MusicRuntime {
            check(current == null)
            val runtime = MusicRuntime(profile, account)
            prepare(runtime)
            return runtime.also { current = it }
        }
    }
}

internal val library get() = checkNotNull(MusicRuntime.current) { "Music is closed" }
val LocalMusicRepository get() = library.localMusicRepository
val MusicAccountRepository get() = library.musicAccountRepository
val MusicAddonRegistry get() = library.musicAddonRegistry
val MusicDownloads get() = library.musicDownloads
val MusicDriveUploader get() = library.musicDriveUploader
val MusicEmby get() = library.musicEmby
val MusicEqualizer get() = library.musicEqualizer
internal val MusicFeedCache get() = library.musicFeedCache
val MusicGemini get() = library.musicGemini
val MusicLibrary get() = library.musicLibrary
val MusicListenBrainz get() = library.musicListenBrainz
internal val MusicListeningStore get() = library.musicListeningStore
val MusicLosslessOutput get() = library.musicLosslessOutput
internal val MusicMoodCovers get() = library.musicMoodCovers
val MusicNavidrome get() = library.musicNavidrome
val MusicNavidromeSync get() = library.musicNavidromeSync
val MusicNavidromeSetup get() = library.musicNavidromeSetup
val MusicPartyManager get() = library.musicPartyManager
val MusicPhoneSetup get() = library.musicPhoneSetup
val MusicPlayer get() = library.musicPlayer
internal val MusicQueueStore get() = library.musicQueueStore
val MusicScrobbler get() = library.musicScrobbler
internal val MusicSecurePreferences get() = library.musicSecurePreferences
val MusicSettings get() = library.musicSettings
val MusicShareServerManager get() = library.musicShareServerManager
internal val MusicSpotify get() = library.musicSpotify
val MusicSpotifyImport get() = library.musicSpotifyImport
val MusicSpotifyWebSession get() = library.musicSpotifyWebSession
val MusicStreamResolver get() = library.musicStreamResolver
val MusicWebDav get() = library.musicWebDav
