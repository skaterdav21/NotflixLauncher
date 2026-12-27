package com.nuvio.tv.music

import com.music.bitchord.data.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

internal object MusicLikes {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Adds [song] to Liked Songs or takes it out, in the library and on the account or server it comes from. */
    fun toggle(song: Song) {
        val music = MusicRuntime.current ?: return
        val likedNow = music.musicLibrary.toggleLike(song)
        when {
            song.videoId.startsWith("navidrome:") -> scope.launch { music.musicNavidrome.setStarred(song, likedNow) }
            song.localUri.isNullOrBlank() -> music.musicAccountRepository.syncLike(song, likedNow)
        }
    }
}
