@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.domain.model.Stream
import android.content.Intent
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.sp
import com.nuvio.tv.ui.appearance.LocalNotflixPresentation
import com.nuvio.tv.ui.appearance.NotflixVisualSpec
import com.nuvio.tv.ui.screens.detail.notflixDetailScrim
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalContext
import androidx.tv.material3.ExperimentalTvMaterial3Api
import com.nuvio.tv.core.performance.PerformanceMode
import com.nuvio.tv.core.streams.StreamBadgeSettings
import com.nuvio.tv.data.local.PlayerPreference
import com.nuvio.tv.livetv.ondemand.rememberCatalogDownloadAction
import com.nuvio.tv.livetv.ondemand.rememberPlaylistDownloadAction
import com.nuvio.tv.ui.components.P2pConsentDialog
import com.nuvio.tv.ui.components.RewatchPromptOverlay
import com.nuvio.tv.ui.screens.player.LoadingOverlay
import com.nuvio.tv.ui.util.ignoreHeldSelect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.delay as coroutineDelay
import kotlinx.coroutines.launch as coroutineLaunch
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import android.util.Log
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun StreamScreen(
    viewModel: StreamScreenViewModel = hiltViewModel(),
    startFromBeginning: Boolean = false,
    downloadSelection: Boolean = false,
    restoreSourceSelection: Boolean = false,
    onSourceSelectionRestoreHandled: () -> Unit = {},
    onBackPress: () -> Unit,
    onStreamSelected: (StreamPlaybackInfo) -> Unit,
    onAutoPlayResolved: (StreamPlaybackInfo) -> Unit,
    onNavigateToAddons: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val mixHasNoSources by viewModel.mixHasNoSources.collectAsStateWithLifecycle()
    LaunchedEffect(mixHasNoSources) { if (mixHasNoSources) onBackPress() }
    val downloadMode = viewModel.downloadMode
    val downloadAction = if (downloadMode) rememberCatalogDownloadAction() else null
    val onDemandDownloadAction = if (downloadMode) rememberPlaylistDownloadAction("stream-list") else null
    val watchProgress = if (downloadMode) null else viewModel.watchProgress.collectAsStateWithLifecycle().value
    val resumeProgress = streamResumeProgress(watchProgress, startFromBeginning)
    val resumePositionMs = resumeProgress?.position?.takeIf { it > 0L }
    val resumePercent = resumeProgress?.progressPercentage?.takeIf { it > 0f }
    val resumeText = when {
        resumePositionMs != null -> stringResource(
            R.string.stream_resume_from_time,
            com.nuvio.tv.ui.screens.detail.formatPlaybackTime(resumePositionMs)
        )
        resumePercent != null -> stringResource(R.string.stream_resume_from_percent, (resumePercent * 100).toInt())
        else -> null
    }
    val sharedStream = if (downloadMode) null else viewModel.sharedStream.collectAsStateWithLifecycle().value
    val partySource = if (downloadMode) null else viewModel.partySource.collectAsStateWithLifecycle().value
    val playerPreference by viewModel.playerPreference.collectAsStateWithLifecycle(
        initialValue = null
    )
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val offlineModel: com.nuvio.tv.core.offline.NotflixOfflineViewModel? =
        if (LocalNotflixPresentation.current.active) hiltViewModel() else null
    val offlineOwner = offlineModel?.owner?.collectAsStateWithLifecycle()?.value
    var notflixOfflineMode by rememberSaveable { mutableStateOf(downloadSelection) }
    var savingOffline by remember { mutableStateOf(false) }
    var focusedStreamIndex by rememberSaveable { mutableStateOf(0) }
    var restoreFocusedStream by rememberSaveable { mutableStateOf(false) }
    var pendingRestoreOnResume by rememberSaveable { mutableStateOf(false) }
    var showPlayerChoiceDialog by remember { mutableStateOf(false) }
    var pendingPlaybackInfo by remember { mutableStateOf<StreamPlaybackInfo?>(null) }
    var showP2pConsentDialog by remember { mutableStateOf(false) }
    var pendingTorrentPlaybackInfo by remember { mutableStateOf<StreamPlaybackInfo?>(null) }
    val p2pEnabled by viewModel.p2pEnabled.collectAsStateWithLifecycle(initialValue = false)
    val streamBadgeSettings by viewModel.streamBadgeSettings.collectAsStateWithLifecycle(
        initialValue = StreamBadgeSettings()
    )
    val scope = rememberCoroutineScope()

    /*
     * Host the question in this screen, beside the P2P consent dialog, instead of the activity
     * level overlay. The local host is what makes the dialog appear over the source list before the
     * player is navigated to; the activity host remains only as a fallback for questions raised
     * after this screen is gone.
     */
    if (!downloadMode) {
        DisposableEffect(viewModel.rewatchConsentRepository) {
            viewModel.rewatchConsentRepository.setLocalHostActive(true)
            onDispose {
                viewModel.rewatchConsentRepository.setLocalHostActive(false)
                if (viewModel.rewatchConsentRepository.question.value != null) {
                    viewModel.rewatchConsentRepository.dismiss()
                }
            }
        }
    }

    val streamHazeState = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !PerformanceMode.active.value) HazeState() else null
    }

    LaunchedEffect(restoreSourceSelection) {
        if (restoreSourceSelection) {
            pendingRestoreOnResume = false
            restoreFocusedStream = true
        }
    }

    fun launchExternalPlayer(playbackInfo: StreamPlaybackInfo) {
        val url = playbackInfo.url ?: if (playbackInfo.isTorrent) "torrent://${playbackInfo.infoHash}" else return
        scope.coroutineLaunch {
            viewModel.launchExternalPlayer(
                playbackInfo = playbackInfo,
                url = url,
                startFromBeginning = startFromBeginning,
                context = context
            )
        }
    }

    fun openExternalInBrowser(playbackInfo: StreamPlaybackInfo): Boolean {
        if (!playbackInfo.isExternal) return false
        val url = playbackInfo.url?.takeIf { it.isNotBlank() } ?: return false
        val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addCategory(Intent.CATEGORY_BROWSABLE)
        val openedInBrowser = runCatching {
            context.startActivity(browserIntent)
        }.isSuccess
        if (!openedInBrowser) {
            // The external player records the provider after its own launch succeeds.
            launchExternalPlayer(playbackInfo)
            return true
        }
        viewModel.rememberPlayedPlugin(playbackInfo.bingeGroup)
        return true
    }

    fun launchInternalPlayer(playbackInfo: StreamPlaybackInfo) {
        scope.coroutineLaunch {
            viewModel.onInternalPlayerLaunching(playbackInfo)
            onStreamSelected(playbackInfo)
        }
    }

    fun routePlayback(playbackInfo: StreamPlaybackInfo) {
        if (openExternalInBrowser(playbackInfo)) {
            return
        }
        val preference = if (playbackInfo.forcesInternalPlayer) PlayerPreference.INTERNAL else playerPreference ?: return // Media-server items follow the player setting too (External, Ask every time)
        if (playbackInfo.isTorrent && !p2pEnabled) {
            pendingTorrentPlaybackInfo = playbackInfo
            showP2pConsentDialog = true
            return
        }
        when (preference) {
            PlayerPreference.INTERNAL -> {
                launchInternalPlayer(playbackInfo = playbackInfo)
            }
            PlayerPreference.EXTERNAL -> {
                if (playbackInfo.url != null || playbackInfo.isTorrent) {
                    launchExternalPlayer(playbackInfo)
                }
            }
            PlayerPreference.ASK_EVERY_TIME -> {
                pendingPlaybackInfo = playbackInfo
                showPlayerChoiceDialog = true
            }
        }
    }

    fun routeAutoPlay(playbackInfo: StreamPlaybackInfo) {
        if (openExternalInBrowser(playbackInfo)) {
            viewModel.onEvent(StreamScreenEvent.OnAutoPlayConsumed)
            return
        }
        // Always check P2P consent for torrents, even in direct auto-play flow
        if (playbackInfo.isTorrent && !p2pEnabled) {
            pendingTorrentPlaybackInfo = playbackInfo
            showP2pConsentDialog = true
            return
        }
        val preference = if (playbackInfo.forcesInternalPlayer) PlayerPreference.INTERNAL else playerPreference ?: return // Media-server items follow the player setting too
        if (uiState.isDirectAutoPlayFlow) {
            // Respect player preference even in direct autoplay flow
            when (preference) {
                PlayerPreference.EXTERNAL -> {
                    val url = playbackInfo.url ?: if (playbackInfo.isTorrent) "torrent://${playbackInfo.infoHash}" else null
                    url?.let { urlString ->
                        scope.coroutineLaunch {
                            viewModel.launchExternalPlayer(
                                playbackInfo = playbackInfo,
                                url = urlString,
                                startFromBeginning = startFromBeginning,
                                autoLaunch = true,
                                context = context
                            )
                            // Delay pop so external player appears on top
                            coroutineDelay(1000)
                            viewModel.onEvent(StreamScreenEvent.OnAutoPlayConsumed)
                            onBackPress()
                        }
                    }
                }
                PlayerPreference.ASK_EVERY_TIME -> {
                    pendingPlaybackInfo = playbackInfo
                    showPlayerChoiceDialog = true
                    viewModel.onEvent(StreamScreenEvent.OnAutoPlayConsumed)
                }
                else -> {
                    scope.coroutineLaunch {
                        viewModel.onInternalPlayerLaunching(playbackInfo)
                        onAutoPlayResolved(playbackInfo)
                    }
                }
            }
            return
        } else {
            pendingRestoreOnResume = true
            routePlayback(playbackInfo)
            viewModel.onEvent(StreamScreenEvent.OnAutoPlayConsumed)
        }
    }

    BackHandler {
        onBackPress()
    }

    LaunchedEffect(uiState.autoPlayStream) {
        if (downloadMode) return@LaunchedEffect
        val stream = uiState.autoPlayStream ?: return@LaunchedEffect
        // User aborted the auto-next chain that navigated here — don't auto-launch; show the list.
        if (viewModel.isAutoNextContinuationAborted()) {
            viewModel.consumeAbortedAutoNextContinuation()
            viewModel.onEvent(StreamScreenEvent.OnAutoPlayConsumed)
            return@LaunchedEffect
        }
        val playbackInfo = viewModel.resolveAutoPlayStreamForPlayback(
            stream = stream,
            progressPercent = (resumePercent?.toDouble() ?: 0.0) * 100.0
        )
        if (playbackInfo == null) {
            viewModel.onEvent(StreamScreenEvent.OnAutoPlayConsumed)
            return@LaunchedEffect
        }
        // Torrent streams have url == null but carry an infoHash; navigation
        // builds a torrent:// sentinel URL downstream.
        if (playbackInfo.url != null || (playbackInfo.isTorrent && playbackInfo.infoHash != null)) {
            viewModel.awaitStreamLinkCacheSave()
            routeAutoPlay(playbackInfo)
        }
    }

    LaunchedEffect(uiState.playbackErrorMessage) {
        val message = uiState.playbackErrorMessage ?: return@LaunchedEffect
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        viewModel.onPlaybackErrorShown()
    }

    // Once streams are resolved, release the MainActivity auto-next loader so it doesn't
    // mask this screen (whether it auto-launches a player or shows the manual list).
    LaunchedEffect(uiState.isLoading) {
        if (!downloadMode && !uiState.isLoading) {
            viewModel.dismissExternalAutoNextOverlay(
                forceRelease = !uiState.isDirectAutoPlayFlow ||
                    playerPreference != PlayerPreference.EXTERNAL
            )
        }
    }

    LaunchedEffect(uiState.autoPlayPlaybackInfo) {
        if (downloadMode) return@LaunchedEffect
        val playbackInfo = uiState.autoPlayPlaybackInfo ?: return@LaunchedEffect
        // User aborted the auto-next chain that navigated here — don't auto-launch; show the list.
        if (viewModel.isAutoNextContinuationAborted()) {
            viewModel.consumeAbortedAutoNextContinuation()
            viewModel.onEvent(StreamScreenEvent.OnAutoPlayConsumed)
            return@LaunchedEffect
        }
        if (playbackInfo.url != null || (playbackInfo.isTorrent && playbackInfo.infoHash != null)) {
            // Torrent cached links still need P2P consent
            if (playbackInfo.isTorrent && !p2pEnabled) {
                pendingTorrentPlaybackInfo = playbackInfo
                showP2pConsentDialog = true
                return@LaunchedEffect
            }
            // Cached last links do not pass through resolveStreamForPlayback, so ask here too.
            viewModel.preparePlayback(
                playbackInfo,
                (resumePercent?.toDouble() ?: 0.0) * 100.0
            )
            // Respect player preference for cached links too
            when (if (playbackInfo.forcesInternalPlayer) PlayerPreference.INTERNAL else playerPreference ?: return@LaunchedEffect) {
                PlayerPreference.EXTERNAL -> {
                    val url = playbackInfo.url ?: if (playbackInfo.isTorrent) "torrent://${playbackInfo.infoHash}" else null
                    url?.let { urlString ->
                        Log.d("StreamScreen", "autoPlayPlaybackInfo EXTERNAL: launching player, will pop after 800ms")
                        viewModel.launchExternalPlayer(
                            playbackInfo = playbackInfo,
                            url = urlString,
                            startFromBeginning = startFromBeginning,
                            autoLaunch = true,
                            context = context
                        )
                    }
                    // Delay pop so external player appears on top, keep overlay visible
                    coroutineDelay(1000)
                    Log.d("StreamScreen", "autoPlayPlaybackInfo EXTERNAL: popping now")
                    viewModel.onEvent(StreamScreenEvent.OnAutoPlayConsumed)
                    onBackPress()
                }
                PlayerPreference.ASK_EVERY_TIME -> {
                    pendingPlaybackInfo = playbackInfo
                    showPlayerChoiceDialog = true
                    viewModel.onEvent(StreamScreenEvent.OnAutoPlayConsumed)
                }
                else -> {
                    viewModel.onInternalPlayerLaunching(playbackInfo)
                    onAutoPlayResolved(playbackInfo)
                    viewModel.onEvent(StreamScreenEvent.OnAutoPlayConsumed)
                }
            }
        }
    }

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                // Always dismiss overlay and stop tracking on resume
                // covers both ActivityResult path and fire-and-forget path.
                if (!downloadMode) viewModel.stopExternalPlayerTracking()
                viewModel.onEvent(StreamScreenEvent.OnResume)
                if (pendingRestoreOnResume) {
                    restoreFocusedStream = true
                    pendingRestoreOnResume = false
                }
            } else if (event == Lifecycle.Event.ON_STOP) {
                // Backgrounded by the external player: playback behind it is healthy,
                // so the stuck-loader timeout must not treat it as stuck.
                viewModel.onHostStopped()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (!downloadMode) viewModel.abandonPendingUsenetPlayback()
        }
    }

    Box(
        modifier = Modifier.fillMaxSize().ignoreHeldSelect() // Holding Play opens this page
    ) {
        // Starts a stream from the list: plays it, saves it for offline viewing (Notflix), or hands it
        // to the download picker when Sources was opened from a poster's Download.
        val selectStream: (Stream) -> Unit = { stream ->
            val currentIndex = uiState.filteredStreams.indexOfFirst {
                it.url == stream.url &&
                    it.infoHash == stream.infoHash &&
                    it.ytId == stream.ytId &&
                    it.serverTarget == stream.serverTarget &&
                    it.addonName == stream.addonName
            }
            if (currentIndex >= 0) {
                focusedStreamIndex = currentIndex
            }
            if (downloadSelection || notflixOfflineMode) {
                scope.coroutineLaunch {
                    if (savingOffline || offlineModel == null || offlineOwner == null) return@coroutineLaunch
                    savingOffline = true
                    try {
                        require(stream.youTubeIdToResolve() == null)
                        val info = requireNotNull(viewModel.resolveStreamForPlayback(stream, saveLastLink = false))
                        offlineModel.enqueue(offlineOwner, info)
                        notflixOfflineMode = false
                        Toast.makeText(context, R.string.notflix_offline_started, Toast.LENGTH_SHORT).show()
                        if (downloadSelection) onBackPress()
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        Toast.makeText(context, R.string.notflix_offline_failed, Toast.LENGTH_LONG).show()
                    } finally {
                        savingOffline = false
                    }
                }
            } else if (downloadAction != null) {
                val onDemandPick = viewModel.onDemandDownloadPick(stream)
                if (onDemandPick != null) onDemandDownloadAction?.invoke(onDemandPick)
                else viewModel.catalogDownloadPick(stream)?.let(downloadAction)
            } else {
                scope.coroutineLaunch {
                    val playbackInfo = viewModel.resolveStreamForPlayback(
                        stream = stream,
                        progressPercent = (resumePercent?.toDouble() ?: 0.0) * 100.0
                    )
                    if (playbackInfo != null) {
                        viewModel.persistBingeGroupForStream(stream)
                        pendingRestoreOnResume = true
                        routePlayback(playbackInfo)
                        viewModel.onEvent(StreamScreenEvent.OnAutoPlayConsumed)
                    }
                }
            }
        }

        StreamScreenContent(
            uiState = uiState,
            downloadMode = downloadMode,
            findCopy = {
                if (!uiState.isLoading && sharedStream == null) com.nuvio.tv.livetv.ondemand.FindInOnDemandButton(
                    title = com.nuvio.tv.livetv.ondemand.FindCopyTitle(
                        uiState.videoId, uiState.contentType, viewModel.contentName ?: uiState.title, uiState.season, uiState.episode
                    ),
                    hasCopy = uiState.addonStreams.any { it.addonName == com.nuvio.tv.livetv.ondemand.OnDemandStreams.GROUP_NAME },
                    onDemandShown = uiState.selectedAddonFilter == com.nuvio.tv.livetv.ondemand.OnDemandStreams.GROUP_NAME,
                    onChanged = { viewModel.onEvent(StreamScreenEvent.OnRefresh) }
                )
            },
            resumeText = resumeText,
            badgeSettings = streamBadgeSettings,
            sharedStream = sharedStream.takeUnless { downloadSelection },
            partySource = partySource.takeUnless { downloadSelection },
            focusedStreamIndex = focusedStreamIndex,
            shouldRestoreFocusedStream = restoreFocusedStream,
            onAddonFilterSelected = { viewModel.onEvent(StreamScreenEvent.OnAddonFilterSelected(it)) },
            onRefresh = { viewModel.onEvent(StreamScreenEvent.OnRefresh) },
            onSharedStreamSelected = { stream ->
                scope.coroutineLaunch {
                    val playbackInfo = viewModel.resolveStreamForPlayback(
                        stream = stream,
                        saveLastLink = false,
                        progressPercent = (resumePercent?.toDouble() ?: 0.0) * 100.0
                    )
                    if (playbackInfo != null) {
                        pendingRestoreOnResume = true
                        routePlayback(playbackInfo)
                        viewModel.onEvent(StreamScreenEvent.OnAutoPlayConsumed)
                    }
                }
            },
            onStreamSelected = selectStream,
            onRestoreFocusedStreamHandled = {
                restoreFocusedStream = false
                if (restoreSourceSelection) {
                    onSourceSelectionRestoreHandled()
                }
            },
            onRetry = { viewModel.onEvent(StreamScreenEvent.OnRetry) },
            onAddAddons = onNavigateToAddons,
            onExpandStreams = { viewModel.expandFilteredStreamsIfNeeded() },
            downloadSelected = notflixOfflineMode && offlineOwner != null,
            downloadSelection = downloadSelection,
            onToggleDownload = offlineOwner?.takeUnless { savingOffline || downloadSelection || downloadMode }
                ?.let { { notflixOfflineMode = !notflixOfflineMode } },
            hazeState = streamHazeState,
            onBackPress = onBackPress
        )

        if (!downloadMode) {
            RewatchPromptOverlay(
                repository = viewModel.rewatchConsentRepository,
                isLocalHost = true
            )
        }

        // Player choice dialog for "Ask every time" preference
        if (showPlayerChoiceDialog && pendingPlaybackInfo != null) {
            PlayerChoiceDialog(
                onInternalSelected = {
                    showPlayerChoiceDialog = false
                    pendingPlaybackInfo?.let { launchInternalPlayer(it) }
                    pendingPlaybackInfo = null
                },
                onExternalSelected = {
                    showPlayerChoiceDialog = false
                    pendingPlaybackInfo?.let { info ->
                        if (info.url != null || info.isTorrent) {
                            launchExternalPlayer(info)
                        }
                    }
                    pendingPlaybackInfo = null
                },
                onDismiss = {
                    viewModel.abandonPendingUsenetPlayback()
                    showPlayerChoiceDialog = false
                    pendingPlaybackInfo = null
                }
            )
        }

        if (showP2pConsentDialog && pendingTorrentPlaybackInfo != null) {
            P2pConsentDialog(
                onEnableP2p = {
                    viewModel.enableP2p()
                    showP2pConsentDialog = false
                    val info = pendingTorrentPlaybackInfo!!
                    pendingTorrentPlaybackInfo = null
                    routePlayback(info)
                },
                onDismiss = {
                    showP2pConsentDialog = false
                    pendingTorrentPlaybackInfo = null
                    // Cancelled P2P consent — fall back to manual stream selection
                    viewModel.onEvent(StreamScreenEvent.OnAutoPlayConsumed)
                }
            )
        }

    }
}
