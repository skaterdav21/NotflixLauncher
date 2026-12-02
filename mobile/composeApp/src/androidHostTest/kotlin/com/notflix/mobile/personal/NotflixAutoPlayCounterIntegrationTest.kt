package com.notflix.mobile.personal

import android.app.Application
import androidx.compose.ui.Modifier
import com.nuvio.app.features.player.PlayerPlaybackSnapshot
import com.nuvio.app.features.player.PlayerScreenArgs
import com.nuvio.app.features.player.PlayerScreenRuntime
import com.nuvio.app.features.player.PlayerSettingsUiState
import com.nuvio.app.features.player.playNextEpisode
import com.nuvio.app.features.player.activePlaybackKey
import com.nuvio.app.features.player.switchToEpisodeStream
import com.nuvio.app.features.player.updatePlaybackSnapshot
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.player.skip.NextEpisodeInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotflixAutoPlayCounterIntegrationTest {
    private fun runtime() = PlayerScreenRuntime(PlayerScreenArgs(
            profileId = 1, title = "Review", sourceUrl = "https://review.invalid/video",
            sourceAudioUrl = null, sourceHeaders = emptyMap(), sourceResponseHeaders = emptyMap(),
            streamType = null, providerName = "Review", streamTitle = "Review", streamSubtitle = null,
            initialBingeGroup = null, pauseDescription = null, onBack = {},
            onOpenInExternalPlayer = null, onOpenExternalUrl = null, modifier = Modifier,
            logo = null, poster = null, background = null, seasonNumber = 1, episodeNumber = 1,
            episodeTitle = null, episodeThumbnail = null, contentType = "series", videoId = "review:1:1",
            parentMetaId = "review", parentMetaType = "series", providerAddonId = null,
            torrentInfoHash = null, torrentFileIdx = null, torrentFilename = null, torrentTrackers = emptyList(),
            initialPositionMs = 0, initialProgressFraction = null,
        ))

    @Test fun a_next_episode_request_that_cannot_start_does_not_count_as_watched() {
        NotflixStillWatching.reset()
        val runtime = runtime()
        runtime.scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            runtime.playerSettingsUiState = PlayerSettingsUiState(streamAutoPlayNextEpisodeEnabled = true)
            runtime.playbackSnapshot = PlayerPlaybackSnapshot(isLoading = false, isPlaying = true, isEnded = true, positionMs = 1_800_000, durationMs = 1_800_000)
            runtime.playbackSnapshotKey = runtime.activePlaybackKey
            runtime.initialSeekApplied = true
            runtime.nextEpisodeInfo = NextEpisodeInfo("review:1:2", 1, 2, "Next", null, null, "2020-01-01", true, false, null)
            // The next-episode metadata disappeared: the real Nuvio launcher cannot select a source.
            runtime.playNextEpisode(automatic = true)
            assertEquals(0, NotflixStillWatching.consecutiveAutoPlayCount)
        } finally {
            runtime.scope.cancel()
            NotflixStillWatching.reset()
        }
    }

    @Test fun only_the_selected_episodes_own_playing_snapshot_counts_once_and_manual_play_resets() {
        NotflixStillWatching.reset()
        val runtime = runtime()
        runtime.scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val oldKey = runtime.activePlaybackKey
            val stream = StreamItem(url = "https://review.invalid/next", addonName = "Review", addonId = "review")
            val episode = MetaVideo(id = "review:1:2", title = "Next", season = 1, episode = 2)
            runtime.switchToEpisodeStream(stream, episode, automatic = true)
            assertEquals(0, NotflixStillWatching.consecutiveAutoPlayCount)
            runtime.updatePlaybackSnapshot(PlayerPlaybackSnapshot(isLoading = false, isPlaying = true), oldKey)
            assertEquals(0, NotflixStillWatching.consecutiveAutoPlayCount)
            runtime.updatePlaybackSnapshot(PlayerPlaybackSnapshot(isLoading = true, isPlaying = true))
            assertEquals(0, NotflixStillWatching.consecutiveAutoPlayCount)
            repeat(2) { runtime.updatePlaybackSnapshot(PlayerPlaybackSnapshot(isLoading = false, isPlaying = true)) }
            assertEquals(1, NotflixStillWatching.consecutiveAutoPlayCount)
            runtime.switchToEpisodeStream(stream.copy(url = "https://review.invalid/manual"), episode.copy(id = "review:1:3", episode = 3))
            runtime.updatePlaybackSnapshot(PlayerPlaybackSnapshot(isLoading = false, isPlaying = true))
            assertEquals(0, NotflixStillWatching.consecutiveAutoPlayCount)
        } finally {
            runtime.scope.cancel()
            NotflixStillWatching.reset()
        }
    }
}
