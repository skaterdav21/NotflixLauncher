package com.nuvio.tv.core.player

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.nuvio.tv.core.player.ExternalPlaybackTracker.Companion.AUTO_NEXT_TAG
import com.nuvio.tv.core.player.ExternalPlaybackTracker.Companion.SKIP_RESOLVE_TIMEOUT_MS
import com.nuvio.tv.core.player.ExternalPlaybackTracker.Companion.TAG

/**
 * Enqueues [launchPlayer] on the tracker's process-scoped [scope] so the launch
 * survives ViewModel / composition clear (e.g. leaving PlayerScreen immediately
 * after "Open in External Player" — see #2560).
 *
 * Optional [prepareSubtitles] runs on this same scope before the intent is fired
 * (subtitle downloads must not be cancelled by ViewModel clear).
 */
/**
 * Launch external player with progress tracking.
 * Uses the Activity-level launcher for ActivityResult. Zidoo's REST monitor runs separately
 * as a fallback for its built-in player, without bypassing results from third-party players.
 * If resumePositionMs is 0, fetches the saved position from the repository.
 *
 * @param metadata Content metadata for progress saving
 * @param url Stream URL to play
 * @param title Display title
 * @param headers HTTP headers for the stream
 * @param resumePositionMs Position to resume from (ms), 0 to auto-fetch
 * @param startFromBeginning Skip saved progress and explicitly start at zero
 * @param context Fallback context for fire-and-forget launch
 */
suspend fun ExternalPlaybackTracker.launchPlayer(
    metadata: ExternalPlaybackMetadata,
    url: String,
    title: String?,
    headers: Map<String, String>?,
    resumePositionMs: Long = 0L,
    startFromBeginning: Boolean = false,
    subtitles: List<SubtitleInput>? = null,
    autoLaunch: Boolean = false,
    nextEpisodeSnapshot: ExternalNextEpisodeSnapshot? = null,
    cloudSessionToken: String? = null,
    ownsTorrentStream: Boolean = false,
    context: Context
): Boolean {
    // Refuse before persisting a pending handoff or starting external-player tracking.
    if (isStalkerPlaybackAddress(url)) return false
    this.ownsTorrentStream = false
    this.pendingOwnsTorrentStream = ownsTorrentStream
    if (shouldCancelPendingAutoLaunch(autoLaunch)) {
        Log.d(AUTO_NEXT_TAG, "auto launch cancelled before tracker setup")
        return false
    }
    val autoNextEnabled = playerSettingsDataStore.playerSettings.first()
        .streamAutoPlayNextEpisodeEnabled
    if (shouldCancelPendingAutoLaunch(autoLaunch)) {
        Log.d(AUTO_NEXT_TAG, "auto launch cancelled while reading player settings")
        return false
    }
    startTracking(
        metadata = metadata,
        autoLaunch = autoLaunch,
        startFromBeginning = startFromBeginning,
        nextEpisodeSnapshot = nextEpisodeSnapshot,
        autoNextEnabled = autoNextEnabled,
        cloudSessionToken = cloudSessionToken
    )

    // Resolve resume position (if not given) and intro/outro skip segments off the main
    // thread, then launch. Skip resolution is bounded so it never stalls the launch for long
    // and is cached, so an auto-next chain pays it only once.
    val launched = coroutineScope {
        val positionDeferred = async {
            when {
                startFromBeginning -> 0L
                resumePositionMs > 0L -> resumePositionMs
                else -> getResumePosition(metadata)
            }
        }
        val skipSegmentsDeferred = async {
            resolveSkipSegmentsJson(metadata)
        }
        val position = positionDeferred.await()
        pendingStartPositionMs = position
        persistStartPosition(position)
        val skipSegmentsJson = skipSegmentsDeferred.await()
        if (shouldCancelPendingAutoLaunch(autoLaunch)) {
            Log.d(AUTO_NEXT_TAG, "auto launch cancelled during player preparation")
            false
        } else {
            withContext(Dispatchers.Main.immediate) {
                val intentSent = doLaunch(
                    url = url,
                    title = title,
                    headers = headers,
                    resumePositionMs = position,
                    startFromBeginning = startFromBeginning,
                    subtitles = subtitles,
                    skipSegmentsJson = skipSegmentsJson,
                    context = context
                )
                if (intentSent) this@launchPlayer.ownsTorrentStream =
                    pendingOwnsTorrentStream
                intentSent
            }
        }
    }
    if (!launched) {
        if (shouldCancelPendingAutoLaunch(autoLaunch)) {
            Log.d(AUTO_NEXT_TAG, "cancelled auto launch cleaned up before external intent")
        } else {
            Log.w(TAG, "External player launch failed")
        }
        releaseAutoNextOverlay(forceRelease = true)
        clearPersistedMetadata()
        stopTracking()
    }
    return launched
}
/**
 * Resolves intro/outro skip segments for [metadata] via the same repository the internal
 * player uses, and serializes them to a JSON array string for the external player. Mirrors
 * the id-format handling in `fetchSkipIntervals`. Returns null when forwarding is disabled, the
 * content can't be identified, or nothing is found.
 */
internal suspend fun ExternalPlaybackTracker.resolveSkipSegmentsJson(metadata: ExternalPlaybackMetadata): String? {
    pendingContentEndSeconds = null
    if (metadata.contentType.equals("cloud", ignoreCase = true)) return null
    val settings = playerSettingsDataStore.playerSettings.first()
    if (!settings.shouldSendSkipSegments()) return null

    // videoId carries the episode-specific id (e.g. mal:/kitsu:/imdb); fall back to contentId.
    val effectiveId = metadata.videoId.takeIf { it.isNotBlank() } ?: metadata.contentId

    val intervals = withTimeoutOrNull(SKIP_RESOLVE_TIMEOUT_MS) {
        when {
            metadata.contentType.equals("movie", ignoreCase = true) ->
                skipIntroRepository.getMovieSkipIntervals(metadata.contentId, effectiveId)
            effectiveId.startsWith("mal:") -> {
                val parts = effectiveId.split(":")
                val malId = parts.getOrNull(1) ?: return@withTimeoutOrNull null
                val ep = parts.getOrNull(2)?.toIntOrNull() ?: metadata.episode ?: return@withTimeoutOrNull null
                val imdb = metadata.contentId.takeIf { it.startsWith("tt") }
                skipIntroRepository.getSkipIntervalsForMal(malId, ep, imdbId = imdb, imdbSeason = metadata.season, imdbEpisode = metadata.episode)
            }
            effectiveId.startsWith("kitsu:") -> {
                val parts = effectiveId.split(":")
                val kitsuId = parts.getOrNull(1) ?: return@withTimeoutOrNull null
                val ep = parts.getOrNull(2)?.toIntOrNull() ?: metadata.episode ?: return@withTimeoutOrNull null
                val imdb = metadata.contentId.takeIf { it.startsWith("tt") }
                skipIntroRepository.getSkipIntervalsForKitsu(kitsuId, ep, imdbId = imdb, imdbSeason = metadata.season, imdbEpisode = metadata.episode)
            }
            else -> {
                val imdbId = effectiveId.split(":").firstOrNull()?.takeIf { it.startsWith("tt") }
                    ?: return@withTimeoutOrNull null
                val s = metadata.season ?: return@withTimeoutOrNull null
                val e = metadata.episode ?: return@withTimeoutOrNull null
                skipIntroRepository.getSkipIntervals(imdbId, s, e)
            }
        }
    }
    pendingContentEndSeconds = intervals
        ?.filter { interval -> interval.type in EXTERNAL_CONTENT_END_TYPES }
        ?.minOfOrNull { interval -> interval.startTime }
    if (intervals.isNullOrEmpty()) return null

    val forwardedIntervals = externalSkipIntervals(intervals)

    val arr = org.json.JSONArray()
    forwardedIntervals.forEach { iv ->
        arr.put(
            org.json.JSONObject()
                .put("type", iv.type)
                .put("start", iv.startTime)
                .put("end", iv.endTime)
        )
    }
    return arr.toString()
}
internal fun ExternalPlaybackTracker.doLaunch(
    url: String,
    title: String?,
    headers: Map<String, String>?,
    resumePositionMs: Long,
    startFromBeginning: Boolean,
    subtitles: List<SubtitleInput>?,
    skipSegmentsJson: String?,
    context: Context
): Boolean {

    val input = ExternalPlayerInput(
        url = url,
        title = title,
        headers = headers,
        resumePositionMs = resumePositionMs,
        startFromBeginning = startFromBeginning,
        subtitles = subtitles,
        skipSegmentsJson = skipSegmentsJson
    )

    // Always prefer ActivityResult, including on Zidoo hardware. A Zidoo may launch Vimu,
    // Just Player, or another third-party player that does return progress. Treating the
    // device itself as the player bypasses that contract and loses resume updates (#3269).
    val launcher = activityLauncher
    if (launcher != null) {
        return try {
            launcher.launch(input)
            true
        } catch (e: Exception) {
            awaitingExternalPlayerResult = false
            Log.w(TAG, "ActivityResultLauncher failed, falling back to fire-and-forget", e)
            ExternalPlayerLauncher.launch(
                context = context,
                url = url,
                title = title,
                headers = headers,
                resumePositionMs = resumePositionMs,
                startFromBeginning = startFromBeginning,
                subtitles = subtitles,
                skipSegmentsJson = skipSegmentsJson
            )
        }
    }

    awaitingExternalPlayerResult = false
    Log.w(TAG, "No activityLauncher registered, using fire-and-forget")
    return ExternalPlayerLauncher.launch(
        context = context,
        url = url,
        title = title,
        headers = headers,
        resumePositionMs = resumePositionMs,
        startFromBeginning = startFromBeginning,
        subtitles = subtitles,
        skipSegmentsJson = skipSegmentsJson
    )
}

// ===================== External-player result handling =====================
