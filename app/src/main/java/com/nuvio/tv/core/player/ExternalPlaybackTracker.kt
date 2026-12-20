package com.nuvio.tv.core.player

import com.nuvio.tv.data.repository.AddonEventDispatcher
import android.content.Context
import android.util.Log
import com.nuvio.tv.core.cloud.CloudLibraryPlaybackProgressStore
import com.nuvio.tv.core.cloud.CloudLibraryPlaybackSessionStore
import com.nuvio.tv.core.cloud.CloudLibraryRepository
import com.nuvio.tv.core.torrent.TorrentService
import com.nuvio.tv.core.tracking.TrackingScrobbleCoordinator
import com.nuvio.tv.data.local.PlayerSettingsDataStore
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.domain.repository.MetaRepository
import com.nuvio.tv.domain.repository.WatchProgressRepository
import com.nuvio.tv.data.repository.SkipIntroRepository
import com.nuvio.tv.data.repository.SkipInterval
import com.nuvio.tv.ui.screens.player.PlayerNextEpisodeRules
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

internal fun PlayerSettings.shouldSendSkipSegments(): Boolean = externalPlayerSendSkipSegments

/**
 * The segment types and the margin `PlayerContentEndPolicy` uses for the content end.
 *
 * The tracker needs the same point for the Simkl rewatch decision, and it sits in `core`, below
 * the player package. Kept here as a copy rather than importing the UI: the two must move together.
 */
internal val EXTERNAL_CONTENT_END_TYPES = setOf("outro", "ed", "mixed-ed", "movie-credits")
internal const val EXTERNAL_CONTENT_END_TOLERANCE_SECONDS = 5.0

internal fun externalSkipIntervals(
    intervals: List<SkipInterval>
): List<SkipInterval> = intervals.map {
    if (it.type == "movie-credits") it.copy(type = "end-credits") else it
}

/**
 * Metadata about the content being played in an external player.
 * Stored here so progress can be saved regardless of which screen initiated playback.
 */
data class ExternalPlaybackMetadata(
    val contentId: String,
    val contentType: String,
    val contentName: String,
    val poster: String?,
    val backdrop: String?,
    val logo: String?,
    val videoId: String,
    val season: Int?,
    val episode: Int?,
    val episodeTitle: String?,
    val year: String?,
    val profileId: Int
) {
    /**
     * Builds a display title for external players.
     * For series: "Show Name - S02E05" or "Show Name - S02E05 - Episode Title"
     * For movies: just the content name.
     */
    fun buildPlayerTitle(includeEpisodeTitle: Boolean = false): String {
        val base = contentName
        if (contentType.equals("cloud", ignoreCase = true)) {
            return episodeTitle?.takeIf { it.isNotBlank() } ?: base
        }
        if (season == null || episode == null) return base
        val seasonEp = "S${season.toString().padStart(2, '0')}E${episode.toString().padStart(2, '0')}"
        return if (includeEpisodeTitle && !episodeTitle.isNullOrBlank()) {
            "$base - $seasonEp - $episodeTitle"
        } else {
            "$base - $seasonEp"
        }
    }
}

/**
 * Emitted when an external episode finishes and auto-play-next is enabled. Carries
 * the resolved next episode plus the metadata needed to build the Screen.Stream route.
 */
data class ExternalAutoNextEpisode(
    val contentId: String,
    val contentType: String,
    val contentName: String,
    val poster: String?,
    val backdrop: String?,
    val logo: String?,
    val year: String?,
    val nextVideoId: String,
    val nextSeason: Int?,
    val nextEpisode: Int,
    val profileId: Int,
    // Lets the collector skip a value replayed after a config change while still
    // acting on a genuinely new event after a process restart.
    val requestedAtMs: Long = System.currentTimeMillis()
)

/** Visuals for the loader shown while an external episode auto-advances. */
data class ExternalAutoNextOverlay(
    val backdrop: String?,
    val logo: String?,
    val title: String?,
    val message: String? = null,
    val progress: Float? = null
)

data class ExternalNextEpisodeSnapshot(
    val metadataResolved: Boolean,
    val nextVideoId: String? = null,
    val nextSeason: Int? = null,
    val nextEpisode: Int? = null,
    val shufflePlayback: Boolean = false
) {
    val hasNextEpisode: Boolean?
        get() = if (!metadataResolved) null else nextVideoId != null && nextEpisode != null

    companion object {
        val Unknown = ExternalNextEpisodeSnapshot(metadataResolved = false)
        val NoPlayableNextEpisode = ExternalNextEpisodeSnapshot(metadataResolved = true)
    }
}

internal fun resolveExternalNextEpisodeSnapshot(
    videos: List<Video>,
    currentSeason: Int?,
    currentEpisode: Int?
): ExternalNextEpisodeSnapshot {
    if (currentEpisode == null) return ExternalNextEpisodeSnapshot.Unknown
    val currentExists = videos.any { video ->
        video.episode == currentEpisode && (currentSeason == null || video.season == currentSeason)
    }
    if (!currentExists) return ExternalNextEpisodeSnapshot.Unknown

    val nextVideo = PlayerNextEpisodeRules.resolveNextEpisode(
        videos = videos,
        currentSeason = currentSeason,
        currentEpisode = currentEpisode
    ) ?: return ExternalNextEpisodeSnapshot.NoPlayableNextEpisode
    val nextEpisode = nextVideo.episode ?: return ExternalNextEpisodeSnapshot.Unknown
    val isPlayable = ExternalAutoNextPolicy.isPlayableNextEpisode(
        available = nextVideo.available,
        hasAired = PlayerNextEpisodeRules.hasEpisodeAired(nextVideo.released)
    )
    if (!isPlayable) return ExternalNextEpisodeSnapshot.NoPlayableNextEpisode

    return ExternalNextEpisodeSnapshot(
        metadataResolved = true,
        nextVideoId = nextVideo.id,
        nextSeason = nextVideo.season,
        nextEpisode = nextEpisode
    )
}

/**
 * Application-scoped singleton that tracks external player playback.
 *
 * This lives independently of any composable or screen lifecycle, so it survives
 * navigation changes (e.g. StreamScreen being popped from backstack).
 *
 * Responsibilities:
 * - Hold metadata about what's being played externally
 * - Process ActivityResult data when external player returns
 * - Run Zidoo REST API polling on Zidoo devices
 * - Save progress to WatchProgressRepository
 * - Send Trakt scrobble (start + stop)
 * - Start/stop the keep-alive foreground service
 */
@Singleton
class ExternalPlaybackTracker @Inject constructor(
    @ApplicationContext internal val appContext: Context,
    internal val watchProgressRepository: WatchProgressRepository,
    internal val trackingScrobbleCoordinator: TrackingScrobbleCoordinator,
    internal val addonEventDispatcher: AddonEventDispatcher,
    internal val metaRepository: MetaRepository,
    internal val episodeShufflePlayback: EpisodeShufflePlayback,
    internal val playerSettingsDataStore: PlayerSettingsDataStore,
    internal val skipIntroRepository: SkipIntroRepository,
    internal val cloudLibraryRepository: CloudLibraryRepository,
    internal val cloudPlaybackProgressStore: CloudLibraryPlaybackProgressStore,
    internal val cloudPlaybackSessionStore: CloudLibraryPlaybackSessionStore,
    internal val profileManager: com.nuvio.tv.core.profile.ProfileManager,
    internal val torrentService: TorrentService
) {
    companion object {
        internal const val TAG = "ExtPlaybackTracker"
        internal const val AUTO_NEXT_TAG = "ExtAutoNext"
        /** Longer than StreamScreen's 60 second hard timeout, so it owns launch failures. */
        internal const val AUTO_NEXT_OVERLAY_TIMEOUT_MS = 65_000L
        /** Max time to wait for series meta when resolving the next episode. */
        internal const val META_FETCH_TIMEOUT_MS = 15_000L
        /** Retry a failed background lookup while the current episode is still playing. */
        internal const val NEXT_EPISODE_PREFETCH_ATTEMPTS = 3
        internal const val NEXT_EPISODE_PREFETCH_RETRY_DELAY_MS = 5_000L
        /** Do not let a retrying prefetch hold the completion handoff for the full retry window. */
        internal const val NEXT_EPISODE_PREFETCH_RETURN_WAIT_MS = 1_000L
        /** A "completed" playback shorter than this is treated as a debrid cache-sync placeholder
         *  (e.g. Comet's few-second clip), not a real episode: not marked watched, no auto-advance. */
        internal const val MIN_REAL_PLAYBACK_DURATION_MS = 30_000L
        /** A launch within this of an auto-next emit counts as a chain continuation. */
        internal const val CONTINUATION_WINDOW_MS = 12_000L
        /** After returning to the app with a persisted (process-recreated) session, how long to
         *  wait for the player's ActivityResult before treating the session as dead and clearing
         *  the orphaned loader. A redelivered result arrives within ~1s of resume; if none comes
         *  the external session died without ever returning, so the loader must not stay stuck. */
        internal const val STALE_RETURN_WATCHDOG_MS = 8_000L
        /** Upper bound on how long resolving skip segments may delay an external launch. */
        internal const val SKIP_RESOLVE_TIMEOUT_MS = 4_000L
    }

    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    internal var zidooMonitorJob: Job? = null
    internal var awaitingExternalPlayerResult = false
    // Armed only when the loader is raised on return from a persisted (process-recreated) session,
    // where onActivityResult may never fire because the external player killed us and left no
    // pending result. If the result does not arrive within STALE_RETURN_WATCHDOG_MS the session is
    // dead: clear the orphaned persisted copy and drop the loader so it can't get permanently stuck.
    internal var staleReturnWatchdogJob: Job? = null
    // The in-flight auto-next resolution (meta fetch -> emit next episode). Held so the user can
    // cancel it by backing out of the "Loading next episode" loader before it navigates.
    internal var autoNextJob: Job? = null
    // Set when the user backs out of the loader; blocks the loader from re-raising and auto-next
    // from firing for the current return (e.g. while VLC's duration backfill is still running).
    // Reset on each new launch in startTracking.
    internal var autoNextCancelled = false
    // Durable version of autoNextCancelled: survives the auto-launched chain so one Back press
    // stops a runaway loop. Reset on a fresh (non-continuation) launch.
    internal var autoNextChainAborted = false
    // Timestamp of the last auto-next emit. A launch within CONTINUATION_WINDOW_MS of it counts as
    // a chain continuation (so an abort survives it); a later launch is fresh and clears the abort.
    // Using a time window instead of a sticky flag means the abort can never get permanently stuck
    // if a continuation never actually launches (e.g. user backed out before it auto-played).
    internal var lastAutoNextEmitMs = 0L
    // True from next-episode navigation until external playback covers Nuvio or the handoff ends.
    // This distinguishes a cancellable continuation from an unrelated direct auto-play launch.
    internal var autoNextNavigationPending = false
    // Set when the loader is released on a routine screen settle, so a later onStart can't re-raise a
    // loader that no longer has a job behind it (which would leave it stuck). Reset on a fresh launch.
    internal var autoNextOverlaySuppressed = false
    // Resolve the successor while the current episode is playing. Besides making auto-next
    // immediate on return, this lets us avoid showing a loader after a known series finale.
    internal var nextEpisodePrefetchJob: Job? = null
    internal var nextEpisodeSnapshot: ExternalNextEpisodeSnapshot = ExternalNextEpisodeSnapshot.Unknown
    internal var autoNextEnabledForPendingLaunch: Boolean? = null
    internal var pendingCloudSessionToken: String? = null
    internal var pendingStartPositionMs: Long = 0L

    /** Where the credits start for the pending external playback, when the launcher resolved them. */
    internal var pendingContentEndSeconds: Double? = null

    @Volatile
    internal var ownsTorrentStream = false
    val isOwningTorrentStream: Boolean get() = ownsTorrentStream
    internal var pendingOwnsTorrentStream = false

    internal val autoPlayNextNavigationEvents = ExternalAutoNextNavigationEvents(
        maxAgeMs = AUTO_NEXT_OVERLAY_TIMEOUT_MS
    )
    val autoPlayNext = autoPlayNextNavigationEvents.events

    fun claimAutoPlayNextNavigation(event: ExternalAutoNextEpisode): Boolean =
        autoPlayNextNavigationEvents.claim(event)

    // Non-null while auto-advancing: MainActivity shows a loader covering the
    // cold-start/source-resolution window. Cleared on the next launch, failure, or timeout.
    internal val _autoNextOverlay = MutableStateFlow<ExternalAutoNextOverlay?>(null)
    val autoNextOverlay: StateFlow<ExternalAutoNextOverlay?> = _autoNextOverlay.asStateFlow()

    // Disk-persisted copy of pendingMetadata so onActivityResult still works after the
    // player kills our process. Written on startTracking, read + cleared in
    // onActivityResult (not in stopTracking, to avoid racing StreamScreen's ON_RESUME).
    internal val persistedPrefs by lazy {
        appContext.getSharedPreferences("external_playback_pending", Context.MODE_PRIVATE)
    }

    /**
     * The ActivityResultLauncher registered in MainActivity.
     * Set during Activity.onCreate, used to launch external players with result tracking.
     */
    var activityLauncher: androidx.activity.result.ActivityResultLauncher<ExternalPlayerInput>? = null

    /** Currently pending external playback metadata, or null if nothing is playing externally. */
    var pendingMetadata: ExternalPlaybackMetadata? = null
        internal set

    /** True when the external player was launched automatically (not by manual stream click). */
    var isAutoLaunch: Boolean = false
        internal set

    val isTracking: Boolean get() = pendingMetadata != null

    /**
     * Called before launching an external player. Stores metadata and starts keep-alive service.
     */
    fun startTracking(
        metadata: ExternalPlaybackMetadata,
        autoLaunch: Boolean = false,
        startFromBeginning: Boolean = false,
        nextEpisodeSnapshot: ExternalNextEpisodeSnapshot? = null,
        autoNextEnabled: Boolean? = null,
        cloudSessionToken: String? = null
    ) {
        // A manual stream choice supersedes any completion handoff still resolving for the
        // previous player session. Auto-launched continuations keep their handoff alive.
        if (!autoLaunch) {
            autoNextJob?.cancel()
            autoNextJob = null
            autoNextNavigationPending = false
        }
        // A fresh launch supersedes any dead-session recovery still being watched for.
        staleReturnWatchdogJob?.cancel()
        staleReturnWatchdogJob = null
        awaitingExternalPlayerResult = true
        pendingMetadata = metadata
        pendingCloudSessionToken = cloudSessionToken
        isAutoLaunch = autoLaunch
        // A manual launch is always fresh; only an auto-launch within the window is a continuation
        // that keeps a user's abort in effect (so one Back press stops a runaway chain).
        val shouldResetAbort = !autoNextNavigationPending &&
            ExternalAutoNextPolicy.shouldResetChainAbort(
                autoLaunch = autoLaunch,
                nowMs = System.currentTimeMillis(),
                lastAutoNextEmitMs = lastAutoNextEmitMs,
                continuationWindowMs = CONTINUATION_WINDOW_MS
            )
        if (shouldResetAbort) {
            autoNextCancelled = false
            autoNextChainAborted = false
        }
        autoNextOverlaySuppressed = false
        nextEpisodePrefetchJob?.cancel()
        this.nextEpisodeSnapshot = nextEpisodeSnapshot ?: ExternalNextEpisodeSnapshot.Unknown
        autoNextEnabledForPendingLaunch = autoNextEnabled
        // Persist so progress-save + auto-next survive the player killing our process.
        persistMetadata(metadata, cloudSessionToken)
        persistAutoNextState(this.nextEpisodeSnapshot, autoNextEnabled)
        startNextEpisodePrefetch(metadata)

        // Keep the process alive while the external player is foregrounded. Some boxes
        // (e.g. NVIDIA Shield) otherwise kill it, dropping tracking state. Started while
        // we're still foreground, so background-FGS-start restrictions don't apply.
        ExternalPlaybackKeepAliveService.start(appContext)

        Log.d(TAG, "Started tracking: content=${metadata.contentId}, video=${metadata.videoId}")

        // Zidoo's built-in player does not return ActivityResult data, so keep its REST monitor
        // running as a fallback. Third-party players on the same device still use ActivityResult.
        if (ZidooPlayerMonitor.isZidooDevice()) {
            startZidooMonitor(metadata, startFromBeginning)
        }
    }

    internal var loadedNextEpisodeMeta: Pair<ExternalPlaybackMetadata, List<Video>>? = null
}
