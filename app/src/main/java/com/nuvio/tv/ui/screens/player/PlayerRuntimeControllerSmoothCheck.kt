package com.nuvio.tv.ui.screens.player

import android.content.Context
import android.net.ConnectivityManager
import android.os.SystemClock
import android.util.Log
import com.nuvio.tv.R
import com.nuvio.tv.core.debrid.DirectDebridPlayableResult
import com.nuvio.tv.core.debrid.DirectDebridStreamFilter
import com.nuvio.tv.core.player.EarlyAutoPlay
import com.nuvio.tv.core.player.LinkSweep
import com.nuvio.tv.core.player.PlaybackLinkCheck
import com.nuvio.tv.core.player.SourceHealth
import com.nuvio.tv.data.local.BadStreamLinks
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.domain.model.Stream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Switch Sources That Keep Stopping: watches the source that plays ([SmoothPlaybackWatch]). One that Nuvio picked makes
 * way for the next best that is fast enough, from the same place in the video. For one the viewer picked, a card asks.
 */
internal class SmoothCheckState {
    val watch = SmoothPlaybackWatch()
    /** The video the counts below are for. */
    var video: String? = null
    var switches = 0
    /** Sources the viewer kept, or for which nothing better was found. */
    val left = mutableSetOf<String>()
    var job: Job? = null
}

private const val LOOK_EVERY_MS = 1_000L
/** After this many that did play, it isn't the sources: the connection itself is slow. Dead links don't count. */
private const val MAX_SWITCHES = 3
private const val SOURCES_WAIT_MS = 10_000L
private const val MAX_TESTS = 5
private const val TEST_BUDGET_MS = 30_000L
/** Faster than the video needs by this much counts as smooth. */
private const val ENOUGH_HEADROOM = 1.3
private const val CARD_MS = 20_000L
private const val TOLD_MS = 6_000L
private const val SMOOTH_TAG = "SmoothCheck"

internal fun PlayerRuntimeController.startSmoothCheck() {
    scope.launch {
        while (isActive) {
            delay(LOOK_EVERY_MS)
            if (!canSwitchSource()) continue
            val state = _uiState.value
            val verdict = smoothCheck.watch.look(
                SystemClock.elapsedRealtime(),
                SmoothPlaybackWatch.Look(
                    url = currentStreamUrl,
                    active = hasRenderedFirstFrame && !userPausedManually && !isInBackground && state.error == null,
                    waiting = state.isBuffering,
                    positionMs = currentPlaybackPositionMs() ?: 0L,
                    durationMs = currentPlaybackDurationMs(),
                    aheadMs = aheadWhileLoading()
                )
            )
            if (verdict != SmoothPlaybackWatch.Verdict.FINE) onSourceNotSmooth(verdict)
        }
    }
}

/** Null for the mpv player, which doesn't say. */
private fun PlayerRuntimeController.aheadWhileLoading(): Long? =
    _exoPlayer?.takeIf { !isUsingMpvEngine() && it.isLoading }?.totalBufferedDuration

private fun PlayerRuntimeController.onSourceNotSmooth(verdict: SmoothPlaybackWatch.Verdict) {
    val url = currentStreamUrl
    // One the viewer picked is asked about when it really stops, not before.
    if (verdict == SmoothPlaybackWatch.Verdict.RUNNING_OUT && url != autoSelectedSourceUrl) return
    forgetOtherVideo()
    if (url in smoothCheck.left || smoothCheck.job?.isActive == true || !isConnected()) return
    if (smoothCheck.switches >= MAX_SWITCHES) return
    Log.i(SMOOTH_TAG, "$verdict: ${currentAddonName.orEmpty()}, picked by Nuvio=${url == autoSelectedSourceUrl}")
    if (url == autoSelectedSourceUrl) {
        findSmootherSource(stuck = verdict == SmoothPlaybackWatch.Verdict.STUCK, runningOut = verdict == SmoothPlaybackWatch.Verdict.RUNNING_OUT)
    } else {
        smoothCheck.left += url
        showStoppingCard()
    }
}

/** A plain video from the internet with other sources to go to: not nuTube, a server, a torrent, Usenet or a party. */
private fun PlayerRuntimeController.canSwitchSource(): Boolean =
    switchSourcesThatStop && currentStreamUrl.startsWith("http", ignoreCase = true) && !isLocalAddress(currentStreamUrl) &&
        !isTorrentStream && streamFallbackSession == null && nuTubeVideoId() == null && !contentId.isNullOrBlank() &&
        !contentType.equals("cloud", ignoreCase = true) && !isServerStream && party.state.value.party == null &&
        !com.nuvio.tv.core.player.isStalkerPlaybackAddress(currentStreamUrl)

private fun isLocalAddress(url: String): Boolean =
    android.net.Uri.parse(url).host.orEmpty().let { it == "localhost" || it.startsWith("127.") || it == "::1" }

internal fun PlayerRuntimeController.isConnected(): Boolean =
    (context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)?.activeNetwork != null

private fun PlayerRuntimeController.forgetOtherVideo() {
    val video = streamCacheKey
    if (smoothCheck.video == video) return
    smoothCheck.video = video
    smoothCheck.switches = 0
    smoothCheck.left.clear()
}

private fun PlayerRuntimeController.showStoppingCard() {
    _uiState.update { it.copy(deadLinkCardVisible = true, deadLinkCardStops = true) }
    val url = currentStreamUrl
    scope.launch {
        // Goes by itself once the video plays on; while it stands still, the question stands.
        do delay(CARD_MS) while (currentStreamUrl == url && _uiState.value.isBuffering)
        if (currentStreamUrl == url && _uiState.value.deadLinkCardStops) dismissDeadLinkCard()
    }
}

/** From the card: the viewer wants another source. */
internal fun PlayerRuntimeController.switchFromStoppingCard() {
    dismissDeadLinkCard()
    findSmootherSource(stuck = true, asked = true)
}

/**
 * The video broke off for good after it had played, and trying the same source again didn't help. Returns true when
 * another source is being looked for; [errorMessage] is shown if there is none.
 */
internal fun PlayerRuntimeController.trySwitchAfterBreakdown(errorMessage: String): Boolean {
    if (smoothCheck.job?.isActive == true) return true
    if (!hasRenderedFirstFrame || currentStreamUrl != autoSelectedSourceUrl || !canSwitchSource() || !isConnected()) return false
    forgetOtherVideo()
    if (smoothCheck.switches >= MAX_SWITCHES) return false
    showRecoveryOverlay()
    findSmootherSource(stuck = true, errorMessage = errorMessage)
    return true
}

private class Tested(val listed: Stream, val playable: Stream, val headroom: Double?)

private fun PlayerRuntimeController.findSmootherSource(
    stuck: Boolean, runningOut: Boolean = false, asked: Boolean = false, errorMessage: String? = null
) {
    val url = currentStreamUrl
    val video = currentVideoId ?: contentId ?: return
    val durationMs = currentPlaybackDurationMs()
    smoothCheck.job?.cancel()
    smoothCheck.job = scope.launch {
        // Joins the search Play already made.
        loadSourceStreams(forceRefresh = false)
        withTimeoutOrNull(SOURCES_WAIT_MS) { sourceStreamsJob?.join() }
        val settings = playerSettingsDataStore.playerSettings.first()
        val rules = settings.streamQualityRules
        val addons = streamAddonsFor(video).map { it.displayName }.toSet()
        val left = withContext(Dispatchers.Default) { candidates(url, settings, addons) }.toMutableList()
        var tests = 0
        var best: Tested? = null
        val began = SystemClock.elapsedRealtime()
        while (tests < MAX_TESTS && SystemClock.elapsedRealtime() - began < TEST_BUDGET_MS && currentStreamUrl == url) {
            // However many are dead, they don't use up the tests.
            val candidate = LinkSweep.firstAlive(left) { SourceSpeedTest.isDead(context, it) } ?: break
            left.removeAll { it === candidate || SourceHealth.isResting(it) }
            tests++
            val playable = (directDebridResolver.resolveToPlayableStream(candidate, currentSeason, currentEpisode)
                as? DirectDebridPlayableResult.Success)?.stream ?: continue
            val address = playable.getStreamUrl()?.takeIf { it.startsWith("http", ignoreCase = true) && it != url } ?: continue
            val headers = PlayerMediaSourceFactory.sanitizeHeaders(playable.behaviorHints?.proxyHeaders?.request)
            val result = SourceSpeedTest.test(context, address, headers)
            val size = runCatching { DirectDebridStreamFilter.factsFor(candidate, rules).size }.getOrNull()
            val headroom = SourceSpeedTest.headroom(result, size, durationMs)
            Log.i(SMOOTH_TAG, "tested ${candidate.addonName}: answers=${result.answers} speed=${result.bitsPerSecond} headroom=$headroom")
            if (!result.answers) { SourceHealth.rest(candidate); continue }
            val tested = Tested(candidate, playable, headroom)
            if (headroom == null || headroom >= ENOUGH_HEADROOM) { best = tested; break }
            if (headroom > (best?.headroom ?: 0.0)) best = tested
        }
        if (currentStreamUrl != url) return@launch
        val fast = best?.let { it.headroom == null || it.headroom >= ENOUGH_HEADROOM } == true
        // It picked up again or was paused meanwhile, or nothing here is faster than the connection: better left alone.
        val recovered = !asked && errorMessage == null && (userPausedManually ||
            stuck && !_uiState.value.isBuffering ||
            runningOut && !_uiState.value.isBuffering && (aheadWhileLoading() ?: Long.MAX_VALUE) > SmoothPlaybackWatch.LOW_MS)
        val next = best?.takeIf { (fast || stuck) && !recovered }
        if (next == null) {
            Log.i(SMOOTH_TAG, "keeping the source (tested $tests, recovered=$recovered)")
            smoothCheck.watch.restart()
            // One that only runs low may be looked at again when it really stops.
            if (!recovered && !runningOut) smoothCheck.left += url
            when {
                errorMessage != null -> _uiState.update {
                    it.copy(error = errorMessage, isBuffering = false, showLoadingOverlay = false, showPauseOverlay = false)
                }
                asked -> showSourcesPanel()
            }
            return@launch
        }
        SourceHealth.rest(PlaybackLinkCheck.lastArmedKeys())
        smoothCheck.switches++
        val byNuvio = url == autoSelectedSourceUrl
        Log.i(SMOOTH_TAG, "switching to ${next.listed.addonName} (${smoothCheck.switches} of $MAX_SWITCHES)")
        switchToSourceStream(next.playable, recoveringPlayback = true, listedKey = BadStreamLinks.keyOf(next.listed))
        if (byNuvio) autoSelectedSourceUrl = currentStreamUrl
        if (!asked) tellSwitched()
    }
}

/** The others, best first: what auto selection would pick, one after the other. */
private fun PlayerRuntimeController.candidates(url: String, settings: PlayerSettings, addons: Set<String>): List<Stream> {
    val playing = PlaybackLinkCheck.lastArmedKeys().toSet()
    val pool = untriedSources(
        _uiState.value.sourceAllStreams, setOf("url:$url"), currentAddonName, _uiState.value.currentStreamInfoHash ?: navigationArgs.infoHash
    ).filter { stream ->
        !stream.isExternal() && !stream.isUsenet() && stream.serverTarget == null && !EarlyAutoPlay.saysNotReady(stream) &&
            BadStreamLinks.identityKeys(stream).none { it in playing }
    }
    return LinkSweep.pickOrder(pool, settings, addons)
}

private fun PlayerRuntimeController.tellSwitched() {
    hideStreamSourceIndicatorJob?.cancel()
    _uiState.update {
        it.copy(showStreamSourceIndicator = true, streamSourceIndicatorText = context.getString(R.string.source_stopped_switched))
    }
    hideStreamSourceIndicatorJob = scope.launch {
        delay(TOLD_MS)
        _uiState.update { it.copy(showStreamSourceIndicator = false) }
    }
}
