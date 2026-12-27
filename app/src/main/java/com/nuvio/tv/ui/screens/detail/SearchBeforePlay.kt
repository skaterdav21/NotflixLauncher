package com.nuvio.tv.ui.screens.detail

import android.content.Context
import android.util.Log
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.nuvio.tv.core.player.LinkSweep
import com.nuvio.tv.core.player.PlainWebLink
import com.nuvio.tv.core.player.SourceHealth
import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.mobile.rememberIsMobileView
import com.nuvio.tv.R
import com.nuvio.tv.core.debrid.DirectDebridPlayableResult
import com.nuvio.tv.core.debrid.DirectDebridResolver
import com.nuvio.tv.core.debrid.DirectDebridStreamFilter
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.player.EarlyAutoPlay
import com.nuvio.tv.core.player.EarlyVideo
import com.nuvio.tv.core.player.StreamAutoPlaySelector
import com.nuvio.tv.data.local.InternalPlayerEngine
import com.nuvio.tv.data.local.PlayerPreference
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.data.local.PlayerSettingsDataStore
import com.nuvio.tv.data.local.StreamAutoPlayMode
import com.nuvio.tv.data.local.StreamLinkCacheDataStore
import com.nuvio.tv.domain.model.DebridStreamPreferences
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.repository.StreamRepository
import com.nuvio.tv.domain.repository.WatchProgressRepository
import com.nuvio.tv.ui.screens.player.SourceSpeedTest
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Best Match (Search before Play from Nuvio Arc, merged with Play Best): the details page starts the source search for what Play would play, so
 * the sources (and Best quality's pick) are ready when Play is pressed. The search is the shared one the stream
 * screen joins, so nothing is searched twice. Off in settings for addons that grab content when searched.
 * Returns Arc's source line for the page: the source auto-play will pick, shown under the title.
 * While the page stays open it also gets the pick's link ready (see [SearchBeforePlayViewModel.warm]), and with
 * Load Before Play the first seconds of the video (see [EarlyVideo]).
 */
@Composable
internal fun SearchBeforePlay(type: String, contentId: String, videoId: String, season: Int?, episode: Int?): State<SourceLine?> {
    val viewModel: SearchBeforePlayViewModel = hiltViewModel()
    LaunchedEffect(type, videoId, season, episode) {
        viewModel.search(type, contentId, videoId, season, episode)
    }
    DisposableEffect(Unit) { onDispose(EarlyVideo::leave) }
    return viewModel.line.collectAsState()
}

/** The line under the title: still searching, or the source auto-play will pick (its details joined by " · "). */
data class SourceLine(val searching: Boolean, val text: String = "")

/** Arc's source line: a spinner while searching, then a tick and the picked source. */
@Composable
internal fun SourceLineRow(line: SourceLine) {
    Row(if (rememberIsMobileView()) Modifier else Modifier.fillMaxWidth(0.6f), verticalAlignment = Alignment.CenterVertically) {
        if (line.searching) {
            CircularProgressIndicator(Modifier.size(14.dp), color = Color.White.copy(alpha = 0.7f), strokeWidth = 2.dp)
        } else {
            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = NuvioTheme.colors.FocusRing, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (line.searching) stringResource(R.string.detail_finding_best_source) else line.text,
            color = Color.White.copy(alpha = if (line.searching) 0.6f else 0.85f),
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
    Spacer(Modifier.height(14.dp))
}

@HiltViewModel
class SearchBeforePlayViewModel @Inject constructor(
    private val streamRepository: StreamRepository,
    private val playerSettingsDataStore: PlayerSettingsDataStore,
    private val directDebridResolver: DirectDebridResolver,
    private val okHttpClient: OkHttpClient,
    private val watchProgressRepository: WatchProgressRepository,
    private val streamLinkCache: StreamLinkCacheDataStore,
    @param:ApplicationContext private val context: Context
) : ViewModel() {
    private var job: Job? = null
    private val _line = MutableStateFlow<SourceLine?>(null)
    internal val line: StateFlow<SourceLine?> = _line

    fun search(type: String, contentId: String, videoId: String, season: Int?, episode: Int?) {
        job?.cancel()
        _line.value = null
        job = viewModelScope.launch {
            val settings = playerSettingsDataStore.playerSettings.first()
            if (!settings.bestMatch) return@launch
            // The line shows the pick auto-play makes; with manual selection it is the Best quality pick (Play Best).
            val pickMode = if (settings.streamAutoPlayMode == StreamAutoPlayMode.MANUAL) StreamAutoPlayMode.QUALITY_RANK else settings.streamAutoPlayMode
            _line.value = SourceLine(searching = true)
            // Play opens the last link again while it is still good (Reuse Last Link), whatever the search finds.
            val early = settings.loadBeforePlay && playsInNuvio(settings)
            val lastLink = if (settings.streamReuseLastLinkEnabled) streamLinkCache.getValid(
                contentKey = "${type.lowercase()}|$videoId", maxAgeMs = settings.streamReuseLastLinkCacheHours * 3_600_000L
            ) else null
            if (early && lastLink != null && lastLink.nzbUrl == null && lastLink.url.isNotBlank()) {
                EarlyVideo.load(context, lastLink.url, lastLink.headers, lastLink.filename, startOf(contentId, season, episode))
            }
            var found: List<AddonStreams> = emptyList()
            // Collecting starts the shared search; it keeps running after this page closes, so Play joins it.
            runCatching {
                streamRepository.getStreamsFromAllAddons(type = type, videoId = videoId, season = season, episode = episode)
                    .collect { result ->
                        if (result !is NetworkResult.Success) return@collect
                        found = result.data
                    }
            }
            settle(found, settings, pickMode, season, episode, early && lastLink == null, DEAD_PICKS_SKIPPED) { startOf(contentId, season, episode) }
        }
    }

    /**
     * Picks from [found], shows the pick and gets it ready. A pick whose server says the video isn't there makes way
     * for the next best that works, however many are dead ([LinkSweep]): Play then takes that one too (see [SourceHealth]).
     */
    private suspend fun settle(
        found: List<AddonStreams>, settings: PlayerSettings, mode: StreamAutoPlayMode, season: Int?, episode: Int?,
        early: Boolean, skips: Int, startMs: suspend () -> Long
    ) {
        val pick = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = found.flatMap { it.streams },
            mode = mode,
            regexPattern = settings.streamAutoPlayRegex,
            source = settings.streamAutoPlaySource,
            installedAddonNames = found.map { it.addonName }.toSet(),
            selectedAddons = settings.streamAutoPlaySelectedAddons,
            selectedPlugins = settings.streamAutoPlaySelectedPlugins,
            qualityRules = settings.streamQualityRules,
            lowQualityGroups = settings.streamLowQualityGroups
        )
        _line.value = pick?.let { SourceLine(searching = false, text = describeSource(it, settings.streamQualityRules)) }
        // Nothing else is left when even a resting one is picked.
        if (pick == null || SourceHealth.isResting(pick) || skips < 0) return
        suspend fun next() {
            Log.i(BEFORE_PLAY_TAG, "the pick from ${pick.addonName} isn't there")
            SourceHealth.rest(pick)
            _line.value = SourceLine(searching = true)
            val others = withContext(Dispatchers.Default) {
                LinkSweep.pickOrder(found.flatMap { it.streams }, settings.copy(streamAutoPlayMode = mode), found.map { it.addonName }.toSet())
            }
            LinkSweep.firstAlive(others) { SourceSpeedTest.isDead(context, it) }
            // The dead ones rest now, so the selection comes to the working one by itself.
            settle(found, settings, mode, season, episode, early, skips - 1, startMs)
        }
        when (val warmed = warm(pick, season, episode, early)) {
            Warmed.Dead -> next()
            Warmed.Done -> Unit
            is Warmed.Ready -> {
                val url = warmed.stream.getStreamUrl() ?: return
                val hints = warmed.stream.behaviorHints
                val searching = job
                EarlyVideo.load(context, url, hints?.proxyHeaders?.request, hints?.filename, startMs()) {
                    // Another title or episode may have been opened since.
                    viewModelScope.launch { if (job === searching) next() }
                }
            }
        }
    }

    private sealed interface Warmed {
        /** Opened, or nothing to open. */
        data object Done : Warmed
        /** The server says the video isn't there. */
        data object Dead : Warmed
        /** Its first seconds can be read. */
        data class Ready(val stream: Stream) : Warmed
    }

    override fun onCleared() = EarlyVideo.drop()

    /** Only ExoPlayer can take the early seconds: not another app, nor the mpv player. */
    private fun playsInNuvio(settings: PlayerSettings) = settings.playerPreference != PlayerPreference.EXTERNAL &&
        settings.internalPlayerEngine != InternalPlayerEngine.MVP_PLAYER

    /** Where Play goes on from, as the player works it out. */
    private suspend fun startOf(contentId: String, season: Int?, episode: Int?): Long = runCatching {
        val saved = if (season != null && episode != null) watchProgressRepository.getEpisodeProgress(contentId, season, episode).first()
        else watchProgressRepository.getProgress(contentId).first()
        saved?.takeIf { it.isInProgress() && it.position > 0 }?.resolveResumePosition(saved.duration) ?: 0L
    }.getOrDefault(0L)

    /**
     * Gets the pick's link ready while the title page is open, so Play skips that step: Nuvio's own debrid
     * resolves it (kept in the resolver's cache, which Play uses); an addon link (Torrentio, Comet…) is opened
     * for its first byte, which has the addon and the debrid service turn it into the video link, so Play's
     * own request is answered straight away, at the moment the source line shows the pick: opening a title is
     * taken as meaning to watch it. Only on this page, never on Home. A link the source says isn't cached is
     * left alone, so nothing starts downloading to the debrid account.
     * With [early], returns what [EarlyVideo] can read from: only a link that says it is ready or is a plain file on a
     * website, opened there instead.
     */
    private suspend fun warm(stream: Stream, season: Int?, episode: Int?, early: Boolean): Warmed {
        if (EarlyAutoPlay.saysNotReady(stream)) return Warmed.Done
        runCatching {
            if (directDebridResolver.shouldResolveToPlayableStream(stream)) {
                val resolved = directDebridResolver.resolveToPlayableStream(stream, season, episode)
                return (resolved as? DirectDebridPlayableResult.Success)?.stream?.takeIf { early }?.let { Warmed.Ready(it) } ?: Warmed.Done
            }
            val url = stream.getStreamUrl()?.takeIf { it.startsWith("http") }?.toHttpUrlOrNull() ?: return Warmed.Done
            if (url.host == "localhost" || url.host == "127.0.0.1") return Warmed.Done // The built-in Usenet server
            if (early && (EarlyAutoPlay.isReady(stream) || PlainWebLink.isOne(stream)) &&
                EarlyVideo.wouldLoad(context, url.toString(), stream.behaviorHints?.filename)
            ) return Warmed.Ready(stream)
            val request = Request.Builder().url(url).header("Range", "bytes=0-0").apply {
                stream.behaviorHints?.proxyHeaders?.request?.forEach { (name, value) -> header(name, value) }
            }.build()
            val answer = withContext(Dispatchers.IO) { okHttpClient.newCall(request).execute().use { it.code } }
            if (SourceHealth.isDeadAnswer(answer)) return Warmed.Dead
        }
        return Warmed.Done
    }

}

/** "2160p · HDR10 · HEVC · 18.2 GB · Torrentio": from the same parsing Best quality ranks with. */
internal fun describeSource(stream: Stream, rules: DebridStreamPreferences?): String {
    val facts = rules?.let { runCatching { DirectDebridStreamFilter.factsFor(stream, it) }.getOrNull() }
    return buildList {
        facts?.resolution?.label?.takeIf { it != "Unknown" }?.let(::add)
        facts?.visualTags?.firstOrNull()?.label?.takeIf { it != "Unknown" && it != "SDR" }?.let(::add)
        facts?.encode?.label?.takeIf { it != "Unknown" }?.let(::add)
        facts?.size?.takeIf { it > 0 }?.let { add("%.1f GB".format(it / 1_000_000_000.0)) }
        stream.addonName.takeIf { it.isNotBlank() }?.let(::add)
    }.joinToString(" · ")
}

private const val BEFORE_PLAY_TAG = "SearchBeforePlay"

/** How often one title page looks for a working source anew; each look passes over any number of dead ones. */
private const val DEAD_PICKS_SKIPPED = 3
