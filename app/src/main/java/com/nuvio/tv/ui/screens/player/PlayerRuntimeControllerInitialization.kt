package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.data.local.PlayerSettings
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.CaptioningManager
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.ScrubbingModeParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.trackselection.MappingTrackSelector.MappedTrackInfo
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.TsExtractor
import com.nuvio.tv.R
import com.nuvio.tv.core.player.DolbyVisionBaseLayerPolicy
import com.nuvio.tv.core.player.BitrateAwareLoadControl
import com.nuvio.tv.core.player.AdaptiveVodBufferLimit
import com.nuvio.tv.core.player.DolbyVisionConversionConfig
import com.nuvio.tv.core.player.DolbyVisionConversionStats
import com.nuvio.tv.core.player.DolbyVisionExtractorsFactory
import com.nuvio.tv.core.player.DoviBridge
import com.nuvio.tv.core.player.LastPlaybackDiagnostics
import com.nuvio.tv.core.player.MovieStartupStep
import com.nuvio.tv.core.player.MovieStartupTrace
import com.nuvio.tv.core.tracking.TrackingScrobbleAction
import com.nuvio.tv.core.util.findCause
import com.nuvio.tv.ui.screens.settings.MemoryBudget
import com.nuvio.tv.data.local.Dv7HandlingMode
import com.nuvio.tv.data.local.InternalPlayerEngine
import com.nuvio.tv.data.local.LibassRenderMode
import com.nuvio.tv.data.repository.PlaybackIssueErrorInput
import com.nuvio.tv.domain.model.Subtitle
import com.nuvio.stalker.StalkerPlaybackLocator
import com.nuvio.tv.livetv.multiview.StalkerPlayerEntryPoint
import com.nuvio.tv.livetv.record.RecordingResume
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.net.SocketTimeoutException
import androidx.media3.common.Tracks
import com.nuvio.tv.livetv.stalker.StalkerGateway

private const val MPV_AFR_SETTLE_DELAY_MS = 2_000L
private const val PLAYER_RELEASE_TIMEOUT_MS = 3000L
private const val PLAYER_REBUILD_SETTLE_DELAY_MS = 120L
private const val ADAPTIVE_QUALITY_INCREASE_MIN_DURATION_MS = 2_000
private const val ADAPTIVE_INITIAL_BITRATE_ESTIMATE_BPS = 25_000_000L

internal data class StartupSubtitlePreparation(
    val fetchedSubtitles: List<Subtitle>,
    val attachedSubtitles: List<Subtitle>,
    val fetchCompleted: Boolean
)

private suspend fun PlayerRuntimeController.resolveCurrentStreamMimeType(
    url: String,
    headers: Map<String, String>
) {
    currentStreamMimeType?.let { resolvedMimeType ->
        Log.d(
            PlayerRuntimeController.TAG,
            "Resolved stream mimeType=$resolvedMimeType"
        )
        return
    }
    currentStreamMimeType = PlayerMediaSourceFactory.probeMimeType(
        url = url,
        headers = headers,
        filename = currentFilename,
        responseHeaders = currentStreamResponseHeaders
    )
    Log.d(
        PlayerRuntimeController.TAG,
        "Resolved stream mimeType=${currentStreamMimeType ?: "unknown"}"
    )
}

/**
 * A Blu-ray clip served over HTTP may be one part of its feature: ExoPlayer then plays the feature
 * playlist beside it. Checked once per stream, within a few seconds, before the first start.
 */
private suspend fun PlayerRuntimeController.resolveClipPlaylist(
    url: String,
    headers: Map<String, String>,
    engine: InternalPlayerEngine
) {
    if (engine == InternalPlayerEngine.MVP_PLAYER || currentStreamBluray != null || clipPlaylistProbedUrl == url) return
    clipPlaylistProbedUrl = url
    if (!BlurayPlaylistResolver.isLikelyBdavM2tsUrl(url) || !url.contains("/BDMV/STREAM/", ignoreCase = true)) return
    val disc = withTimeoutOrNull(CLIP_PLAYLIST_TIMEOUT_MS) {
        PlayerMediaSourceFactory.probeBlurayDisc(url = url, headers = headers)
    } ?: return
    showDiscTitles(disc)
    val playlist = disc.feature ?: return
    Log.i(
        PlayerRuntimeController.TAG,
        "Blu-ray clip is part of playlist ${playlist.name}; playing its ${playlist.segmentUrls.size} clips"
    )
    currentStreamBluray = playlist
}

private const val CLIP_PLAYLIST_TIMEOUT_MS = 8_000L

private fun MediaLoadData.isStartupMediaLoad(): Boolean =
    dataType == C.DATA_TYPE_MANIFEST || (dataType == C.DATA_TYPE_MEDIA && trackType != C.TRACK_TYPE_TEXT)

private fun PlayerRuntimeController.disposeExoPlayerBeforeRebuild() {
    pauseWatchStatsPlayback()
    notifyAudioSessionUpdate(false)
    releaseMediaSession()
    stopLibassAddonSubtitle()
    _exoPlayer?.let { player ->
        runCatching { player.playWhenReady = false }
        runCatching { player.pause() }
        runCatching { player.stop() }
        runCatching { player.clearMediaItems() }
        runCatching { player.clearVideoSurface() }
        // Release native libass resources (renderer, tracks, fonts) before the player.
        runCatching { player.releaseAssHandlerCompat() }
        runCatching { player.release() }
    }
    _exoPlayer = null
    _loadControl = null
    playbackSpeedAwareAudioSink = null
}

/**
 * Starts the current stream again, as a retry or a rebuild of the same playback, in the engine it
 * plays in: an engine chosen in the player, by hand or by a startup failover, holds until the
 * stream changes. Without it, the restart would fall back to the settings' engine.
 */
internal fun PlayerRuntimeController.reinitializeCurrentStream(startPaused: Boolean = false) {
    initializePlayer(
        url = currentStreamUrl,
        headers = currentHeaders,
        overrideInternalPlayerEngine = runtimeInternalPlayerEngineOverride,
        startPaused = startPaused
    )
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun PlayerRuntimeController.initializePlayer(
    url: String,
    headers: Map<String, String>,
    overrideInternalPlayerEngine: InternalPlayerEngine? = null,
    allowEngineFailover: Boolean = true,
    startPaused: Boolean = false
) {
    if (url.isEmpty()) {
        _uiState.update { it.copy(error = context.getString(R.string.player_error_no_stream_url), showLoadingOverlay = false) }
        return
    }
    mpvMediaLoadPrepared = false
    styledSubtitles.clear()
    val afrPreflightToken = afrPreflightGate.token()
    val requestedUrl = url
    val requestedHeaders = headers
    val isStalker = requestedUrl.startsWith("stalker:", ignoreCase = true)
    movieStartupAttempt?.retire()
    val startupTrace = if (!isStalker && !LivePlaybackUiPolicy.isLiveContentType(contentType) &&
        overrideInternalPlayerEngine != InternalPlayerEngine.MVP_PLAYER
    ) MovieStartupTrace.begin() else null
    movieStartupAttempt = startupTrace

    scope.launch {
        val prepared = try {
            if (isStalker) {
                val locator = StalkerPlaybackLocator.decode(requestedUrl)
                    ?: throw IllegalArgumentException("The Stalker playback reference is invalid. Refresh the source.")
                EntryPointAccessors.fromApplication(context.applicationContext, StalkerPlayerEntryPoint::class.java)
                    .stalkerGateway().prepare(locator.sourceId, locator.stream)
            } else null
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (!afrPreflightGate.isCurrent(afrPreflightToken)) return@launch
            _uiState.update { it.copy(error = if (failure is com.nuvio.stalker.StalkerException) StalkerGateway.failureMessageRes(failure).resolve(context) else
                context.getString(R.string.iptv_stalker_err_prepare_failed), showLoadingOverlay = false) }
            return@launch
        }
        if (!afrPreflightGate.isCurrent(afrPreflightToken)) return@launch
        val url = prepared?.url ?: requestedUrl
        val headers = prepared?.headers ?: requestedHeaders
        // A saved download: played as its movie/episode (to save its place) or, if that's unknown, as a download.
        val savedDownload = contentType == com.nuvio.tv.ui.navigation.Screen.PlaylistDownloads.CONTENT_TYPE ||
            com.nuvio.tv.livetv.ondemand.VodDownloadPlayback.isSaved(url)
        val documentDownload = savedDownload && url.startsWith("content://", ignoreCase = true)
        val localDownload = savedDownload && (documentDownload || url.startsWith("file://", ignoreCase = true) ||
            com.nuvio.tv.livetv.ondemand.VodNetworkPlayback.owns(url))
        val diagnosticHost = if (isStalker) "stalker" else url.safeHost()
        if (prepared != null) {
            currentStreamMimeType = prepared.mimeType ?: PlayerMediaSourceFactory.inferMimeType(
                url = url, filename = currentFilename, responseHeaders = currentStreamResponseHeaders
            )
        }
        try {
            val proxy = if (localDownload) null else {
                com.nuvio.tv.core.vpn.awaitVpnForPlayback(context, url)
                com.nuvio.tv.core.vpn.awaitNativeVpnProxy(context)
            }
            if (!afrPreflightGate.isCurrent(afrPreflightToken)) { proxy?.close(); return@launch }
            nativeVpnProxy?.close()
            nativeVpnProxy = proxy
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (!afrPreflightGate.isCurrent(afrPreflightToken)) return@launch
            startupTrace?.mark(MovieStartupStep.ERROR)
            _uiState.update {
                it.copy(error = if (isStalker) "VPN protection could not be verified for this Stalker stream."
                    else com.nuvio.tv.core.util.plainMessage(context, failure.message, "VPN connection could not be verified."), showLoadingOverlay = false)
            }
            return@launch
        }
        if (!afrPreflightGate.isCurrent(afrPreflightToken)) return@launch
        try {
            if (allowEngineFailover) {
                startupEngineFailoverTriggered = false
            }
            autoSubtitleSelected = false
            hasScannedTextTracksOnce = false
            lastPlaybackDiagnosticsForReport = LastPlaybackDiagnostics.EMPTY
            currentVideoDecoderName = null
            lastPlaybackIssueError = null
            playbackIssueReportRequestVersion.incrementAndGet()
            playbackAnalyticsDiagnostics.reset()
            rebufferCount = 0
            rebufferTotalMs = 0L
            rebufferStartedAtMs = 0L
            _uiState.update {
                it.copy(
                    playbackIssueReportStatus = PlaybackIssueReportStatus.Idle,
                    playbackIssueReportId = null,
                    playbackIssueReportError = null
                )
            }
            resetLoadingOverlayForNewStream()
            _uiState.update { it.copy(canPlayWithoutAudio = false) }
            if (startPaused) {
                userPausedManually = true
                shouldEnforceAutoplayOnFirstReady = false
            }
            val applyPcmFallbackOnStartup = pendingAudioPcmFallbackRebuild
            val applyDv7FallbackOnStartup = forceDv7ToHevc
            if (!applyPcmFallbackOnStartup) {
                hasTriedAudioPcmFallback = false
            }
            if (!applyDv7FallbackOnStartup) {
                hasTriedDv7HevcFallback = false
            }
            forceDv7ToHevc = false
            mpvDelayStartAfterAfrSwitch = false
            playerInitializationStartedAtMs = System.currentTimeMillis()
            // Reset per playback; only the ExoPlayer custom-buffer path sets a real value.
            effectiveBackBufferDurationMs = 0
            currentBitrateAwareLoadControl = null
            configuredBackBufferMs = 0

            val playerSettings = playerSettingsDataStore.playerSettings.first()
            startupTrace?.requestedVideoOptions(
                removeHdr10Plus = playerSettings.stripHdr10PlusSei,
                tunneling = playerSettings.tunnelingEnabled
            )
            currentPlayerSettingsForReport = playerSettings
            rememberAudioDelayPerDeviceEnabled = playerSettings.rememberAudioDelayPerDevice
            rememberVideoZoomEnabled = playerSettings.rememberVideoZoom
            // Always watch output-device changes so Bluetooth connect/disconnect can switch
            // PCM/passthrough policy in place (Media3 1.8.0 BT semantics; do not rebuild).
            registerAudioDelayRouteCallback()
            currentAudioOutputRoute = AudioOutputRouteDetector.detect(context)
            tunnelingBlockedByUsbAudio = playerSettings.effectiveTunnelingEnabled &&
                AudioOutputRouteDetector.isUsbMediaOutput(context, currentAudioOutputRoute)
            if (tunnelingBlockedByUsbAudio) {
                Log.i(
                    PlayerRuntimeController.TAG,
                    "Tunneled playback skipped: media audio goes to USB (route=${currentAudioOutputRoute?.key})"
                )
            }
            // Software decoders can't tunnel: a stream rebuilt on one plays untunneled.
            val tunnelingActive = playerSettings.effectiveTunnelingEnabled && !tunnelingBlockedByUsbAudio &&
                forceSoftwareVideoForStreamUrl != currentStreamUrl
            if (rememberAudioDelayPerDeviceEnabled) {
                applyStoredAudioDelayForCurrentRouteIfEnabled()
            }
            // Re-apply on every (re)initialization without dropping the user's tweak on the current stream.
            applyEffectiveAudioDelay()
            cachedDecoderPriority = playerSettings.decoderPriority
            val preferredAudioLanguages = resolvePlaybackAudioLanguages(playerSettings)
            mpvPreferredAudioLanguages = preferredAudioLanguages
            mpvHi10pGnextSoftwareFallbackEnabledSetting =
                playerSettings.mpvHi10pGnextSoftwareFallbackEnabled
            mpvHardwareDecodeModeSetting = playerSettings.mpvHardwareDecodeMode
            // Media3 opens document-provider URIs through Android's persisted grant.
            var effectiveInternalPlayerEngine = if (documentDownload || url.startsWith("content://")) InternalPlayerEngine.EXOPLAYER
                else overrideInternalPlayerEngine ?: playerSettings.internalPlayerEngine
            // nuTube: YouTube VODs need ExoPlayer (the generated DASH manifest). YouTube live stays on the chosen engine.
            val youtubeVod = contentType == "youtube" && !navigationArgs.youtubeLive
            if (youtubeVod) effectiveInternalPlayerEngine = InternalPlayerEngine.EXOPLAYER
            if (clearKeysNeedExoPlayer) effectiveInternalPlayerEngine = InternalPlayerEngine.EXOPLAYER
            if (effectiveInternalPlayerEngine == InternalPlayerEngine.AUTO) {
                effectiveInternalPlayerEngine = if (isStalker) InternalPlayerEngine.EXOPLAYER else resolveAutoInternalPlayerEngine()
            }
            require(!isStalker || effectiveInternalPlayerEngine == InternalPlayerEngine.EXOPLAYER) {
                "Stalker playback requires the internal ExoPlayer. Select ExoPlayer in player settings."
            }
            runtimeInternalPlayerEngineOverride =
                if (youtubeVod) InternalPlayerEngine.EXOPLAYER else overrideInternalPlayerEngine
            if (overrideInternalPlayerEngine == null && playerSettings.internalPlayerEngine == InternalPlayerEngine.AUTO && !youtubeVod) {
                resolvedAutoPlayerEngine = effectiveInternalPlayerEngine
            } else if (overrideInternalPlayerEngine != null || youtubeVod) {
                resolvedAutoPlayerEngine = null
            }
            currentInternalPlayerEngine = effectiveInternalPlayerEngine
            if (effectiveInternalPlayerEngine == InternalPlayerEngine.MVP_PLAYER) startupTrace?.retire()
            playbackAnalyticsDiagnostics.setTraceContext(
                host = diagnosticHost,
                engine = effectiveInternalPlayerEngine.name
            )
            playbackAnalyticsDiagnostics.setStartupContext(
                launchStartedAtElapsedMs = launchStartedAtElapsedMs,
                initializationStartedAtWallTimeMs = playerInitializationStartedAtMs,
                startPositionMs = null
            )
            flushPendingPlaybackRawEventLines()
            val deviceAspectMode = deviceLocalPlayerPreferences.aspectMode.first()
            val tunneledSurfaceFill = deviceLocalPlayerPreferences.tunneledSurfaceFill.first()
            _uiState.update {
                it.copy(
                    internalPlayerEngine = effectiveInternalPlayerEngine,
                    frameRateMatchingMode = playerSettings.frameRateMatchingMode,
                    resizeMode = playerSettings.resizeMode,
                    aspectMode = deviceAspectMode,
                    tunneledSurfaceFill = tunneledSurfaceFill,
                    playbackIssueReportsEnabled = playerSettings.playbackIssueReportsEnabled && com.nuvio.tv.data.repository.playbackReportsAvailable,
                    tunnelingEnabled = tunnelingActive &&
                            effectiveInternalPlayerEngine != InternalPlayerEngine.MVP_PLAYER
                )
            }


            setLoadingStatus(
                phase = "detecting_format",
                message = context.getString(R.string.player_loading_detecting_format)
            )

            startupTrace?.mark(MovieStartupStep.SOURCE_PROBE)
            resolveCurrentStreamMimeType(
                url = url,
                headers = headers
            )
            resolveClipPlaylist(url = url, headers = headers, engine = effectiveInternalPlayerEngine)

            val afrJob = async {
                // Native preflight readers cannot enforce the provider's per-hop credentials.
                // ExoPlayer still reports decoded video timing during normal playback.
                if (!isStalker) runAfrPreflightIfEnabled(
                    url = url,
                    headers = headers,
                    frameRateMatchingMode = playerSettings.frameRateMatchingMode,
                    resolutionMatchingEnabled = playerSettings.resolutionMatchingEnabled,
                    mimeType = currentStreamMimeType,
                    preflightToken = afrPreflightToken
                )
            }
            if (effectiveInternalPlayerEngine == InternalPlayerEngine.MVP_PLAYER) {
                mpvInitializationInProgress = true
                try {
                    val awaitedAfr = withTimeoutOrNull(AFR_PREFLIGHT_TOTAL_TIMEOUT_MS) {
                        afrJob.await()
                    }
                    if (awaitedAfr == null) {
                        Log.w(PlayerRuntimeController.TAG, "AFR preflight await timed out in MPV branch; cancelling afrJob")
                        afrJob.cancel()
                    }
                    // A switch or release during the preflight replaced this start-up.
                    if (!afrPreflightGate.isCurrent(afrPreflightToken)) return@launch
                    if (mpvDelayStartAfterAfrSwitch) {
                        Log.d(PlayerRuntimeController.TAG, "AFR display mode switched; delaying MPV start by ${MPV_AFR_SETTLE_DELAY_MS}ms")
                        delay(MPV_AFR_SETTLE_DELAY_MS)
                    }
                    setLoadingStatus(
                        phase = "mpv_buffering",
                        message = context.getString(R.string.player_loading_buffering)
                    )
                    if (!afrPreflightGate.isCurrent(afrPreflightToken)) return@launch
                    initializeMpvPlayer(url = url, headers = headers, allowEngineFailover = allowEngineFailover)
                    mediaSourceFactory.stalkerMediaPolicy = null
                    fetchAddonSubtitles()
                } finally {
                    mpvInitializationInProgress = false
                }
                return@launch
            }
            mpvInitializationInProgress = false

            // ── ExoPlayer Dolby Vision Logic (mode-driven via Dv7HandlingMode) ──
            DoviBridge.resetRuntimeCounters()
            val dvStatsGeneration = DolbyVisionConversionStats.reset()

            // Resolve effective DV7 mode — AUTO consults the display-capability policy.
            // The persisted enum stays as-is; only the runtime behavior is derived per playback.
            var effectiveDv7Mode: Dv7HandlingMode
            val dv7AutoResult: DolbyVisionBaseLayerPolicy.Result?
            when (playerSettings.dv7HandlingMode) {
                Dv7HandlingMode.AUTO -> {
                    val result = DolbyVisionBaseLayerPolicy.resolve(
                        context = context,
                        bridgeReady = DoviBridge.isLibraryLoaded
                    )
                    dv7AutoResult = result
                    effectiveDv7Mode = when (result.decision) {
                        DolbyVisionBaseLayerPolicy.Decision.NATIVE_DV7 -> Dv7HandlingMode.OFF
                        DolbyVisionBaseLayerPolicy.Decision.CONVERT_TO_DV81 -> Dv7HandlingMode.DV81_LIBDOVI
                        else -> Dv7HandlingMode.HDR10_BASE_LAYER
                    }
                    Log.i(
                        PlayerRuntimeController.TAG,
                        "DV7_AUTO: decision=${result.decision} " +
                                "effectiveMode=$effectiveDv7Mode " +
                                "hdrCapsKnown=${result.hdrCapsKnown} " +
                                "displayDv=${result.displayDv} " +
                                "displayHdr10=${result.displayHdr10} " +
                                "displayHdr10Plus=${result.displayHdr10Plus} " +
                                "codecDvheDtb=${result.codecSupportsDvheDtb} " +
                                "bridgeReady=${result.bridgeReady} " +
                                "api=${result.apiLevel} " +
                                "host=${diagnosticHost}"
                    )
                }
                else -> {
                    dv7AutoResult = null
                    effectiveDv7Mode = playerSettings.dv7HandlingMode
                }
            }

            // Experimental: explicit libdovi conversion-mode override. Only applies
            // when DV7 handling is Convert to DV8.1 (the modes are libdovi conversion
            // modes, so they're only meaningful while conversion is active). Picks
            // which conversion mode runs; -1 (None) uses the auto-selected mode.
            val libdoviModeOverride = playerSettings.dv7LibdoviModeOverride
            val libdoviModeOverrideActive = libdoviModeOverride in 0..4 &&
                    playerSettings.dv7HandlingMode == Dv7HandlingMode.DV81_LIBDOVI &&
                    effectiveDv7Mode == Dv7HandlingMode.DV81_LIBDOVI
            if (libdoviModeOverrideActive) {
                Log.i(
                    PlayerRuntimeController.TAG,
                    "DV7_LIBDOVI_OVERRIDE: forcing conversion mode=$libdoviModeOverride"
                )
            }

            // DV7 to DV8.1 libdovi probe — only runs when the effective mode requests it.
            val dv7ToDv81SettingActive = effectiveDv7Mode == Dv7HandlingMode.DV81_LIBDOVI
            val dv7ToDv81Probe = if (dv7ToDv81SettingActive && !isStalker) {
                DoviBridge.probeRealtimeConversionSupport(url)
            } else {
                val reason = if (isStalker) "provider-scoped-transport" else when (effectiveDv7Mode) {
                    Dv7HandlingMode.HDR10_BASE_LAYER -> "hdr10-base-layer-mode"
                    Dv7HandlingMode.STRIP_DV -> "strip-dv-mode"
                    Dv7HandlingMode.OFF -> "dv7-mode-off"
                    Dv7HandlingMode.AUTO -> "auto-mode-no-dv81"  // unreachable; AUTO is collapsed above
                    Dv7HandlingMode.DV81_LIBDOVI -> "setting-disabled"  // unreachable
                }
                DoviBridge.RealtimeConversionProbe(
                    supported = false,
                    reason = reason,
                    bridgeVersion = DoviBridge.getBridgeVersionOrNull(),
                    extractorHookReady = DoviBridge.isExtractorHookReadyInBuild,
                    selfTest = DoviBridge.SelfTestResult(false, "not-run", 0, 0)
                )
            }
            // A stream that previously failed with conversion armed is forced to the HEVC
            // base layer via dv7ToHevcForcedStreamUrls; that override must also disarm the
            // conversion/extractor path, otherwise the retry rebuilds the exact same broken
            // pipeline (stock extractor + no vendored MKV path) and fails identically.
            val dv7ConversionDisarmedForUrl = dv7ToHevcForcedStreamUrls.contains(requestedUrl)
            isExperimentalDv7ToDv81ActiveForCurrentPlayback =
                dv7ToDv81SettingActive && dv7ToDv81Probe.supported && !dv7ConversionDisarmedForUrl
            // AUTO fallback: if AUTO chose DV81 but the probe failed for this stream,
            // downgrade to HDR10_BASE_LAYER so the user still gets a picture.
            if (playerSettings.dv7HandlingMode == Dv7HandlingMode.AUTO &&
                effectiveDv7Mode == Dv7HandlingMode.DV81_LIBDOVI &&
                !dv7ToDv81Probe.supported
            ) {
                effectiveDv7Mode = Dv7HandlingMode.HDR10_BASE_LAYER
                Log.i(
                    PlayerRuntimeController.TAG,
                    "DV7_AUTO_FALLBACK: dv81-probe-failed reason=${dv7ToDv81Probe.reason} " +
                            "fallback=HDR10_BASE_LAYER host=${diagnosticHost}"
                )
            }
            hasAttemptedDv7ToDv81ForCurrentPlayback = false
            dv7ToDv81BridgeVersionForCurrentPlayback = dv7ToDv81Probe.bridgeVersion
            dv7ToDv81LastProbeReasonForCurrentPlayback = dv7ToDv81Probe.reason
            Log.i(
                PlayerRuntimeController.TAG,
                "DV7_DOVI: mode=${playerSettings.dv7HandlingMode} " +
                        "effectiveMode=$effectiveDv7Mode " +
                        "dv81Active=$dv7ToDv81SettingActive " +
                        "dv5Compat=${playerSettings.dv5ToDv81Enabled} " +
                        "preserveMapping=${playerSettings.dv7ToDv81PreserveMappingEnabled} " +
                        "buildNative=${DoviBridge.isNativeEnabledInBuild} " +
                        "libraryLoaded=${DoviBridge.isLibraryLoaded} " +
                        "extractorHookReady=${dv7ToDv81Probe.extractorHookReady} " +
                        "active=${isExperimentalDv7ToDv81ActiveForCurrentPlayback} " +
                        "reason=${dv7ToDv81Probe.reason} " +
                        "selfTest=${dv7ToDv81Probe.selfTest.reason} " +
                        "bridge=${dv7ToDv81Probe.bridgeVersion ?: "n/a"} " +
                        "host=${diagnosticHost}"
            )

            // ── Diagnostics builder ──
            // Built incrementally during init; written to DataStore on terminal events
            // (first frame rendered = "Played", or final error display = "Error: ...").
            var currentDiagnostics = LastPlaybackDiagnostics(
                timestampMs = System.currentTimeMillis(),
                host = diagnosticHost,
                streamUrl = if (isStalker) "" else url,
                headersJson = if (isStalker) "{}" else org.json.JSONObject(headers).toString(),
                hdrCapsKnown = dv7AutoResult?.hdrCapsKnown ?: false,
                displayDv = dv7AutoResult?.displayDv ?: false,
                displayHdr10 = dv7AutoResult?.displayHdr10 ?: false,
                displayHdr10Plus = dv7AutoResult?.displayHdr10Plus ?: false,
                codecDv7Supported = dv7AutoResult?.codecSupportsDvheDtb ?: false,
                dv81DecoderName = null,
                bridgeReady = DoviBridge.isLibraryLoaded,
                bridgeVersion = dv7ToDv81Probe.bridgeVersion,
                bridgeReason = dv7ToDv81Probe.reason,
                dv7ModeRequested = playerSettings.dv7HandlingMode.name,
                dv7ModeEffective = effectiveDv7Mode.name,
                dv7AutoDecision = dv7AutoResult?.decision?.name,
                dvSourceProfile = null,
                dv7DoviCalls = 0,
                dv7DoviSuccess = 0,
                dv7DoviSignalRewrites = 0,
                bufferEngineEnabled = false,
                parallelNetworkEnabled = false,
                firstFrameMs = -1L,
                result = "Pending"
            )

            // ── Buffer & Network ──
            // Master toggles off => stock Media3 (DefaultLoadControl, single connection,
            // no cache). DV7 to DV8.1 conversion runs libdovi off-heap, outside the heap
            // budget; a large heap buffer on top of that is what pushed the Fire TV into the
            // lowmemorykiller spiral, so for confirmed DV7 on low-RAM we drop the back buffer
            // and shrink the budget at first frame (below).
            val libdoviConversionActive = effectiveDv7Mode == Dv7HandlingMode.DV81_LIBDOVI
            NuvioExoPlayerPerformanceHelper.updateSettings(playerSettings, context)
            NuvioExoPlayerPerformanceHelper.enabled = playerSettings.nuvioPerformanceModeEnabled
            val streamMime = currentStreamMimeType
            val isHls = streamMime != null && (
                streamMime.equals(MimeTypes.APPLICATION_M3U8, ignoreCase = true) ||
                streamMime.lowercase().contains("mpegurl") ||
                streamMime.lowercase().contains("m3u8")
            )
            val rawBandwidthMeter = if (NuvioExoPlayerPerformanceHelper.enabled) {
                NuvioExoPlayerPerformanceHelper.buildBandwidthMeter(context)
            } else {
                DefaultBandwidthMeter.Builder(context)
                    .setInitialBitrateEstimate(ADAPTIVE_INITIAL_BITRATE_ESTIMATE_BPS)
                    .build()
            }
            throughputMeter = rawBandwidthMeter
            val bandwidthMeter = SafeBandwidthMeter(rawBandwidthMeter, isHls)

            val resolvedStreamMime = currentStreamMimeType ?: PlayerMediaSourceFactory.inferMimeType(
                url = url,
                filename = currentFilename,
                responseHeaders = currentStreamResponseHeaders
            )
            val isHlsStream = isHls || resolvedStreamMime == MimeTypes.APPLICATION_M3U8
            val isDashStream = resolvedStreamMime == MimeTypes.APPLICATION_MPD
            val parallelActive = !isStalker && playerSettings.parallelNetworkEnabled && playerSettings.useParallelConnections
            val useChunkSessionSource = parallelActive && !isHlsStream && !isDashStream

            val parallelOverheadMb = if (useChunkSessionSource) {
                val chunkMb = Math.ceil(playerSettings.parallelChunkSizeKb / 1024.0)
                    .toInt()
                    .coerceAtMost(MemoryBudget.tierMaxChunkMb)
                MemoryBudget.parallelOverheadMb(playerSettings.parallelConnectionCount, chunkMb)
            } else {
                0
            }
            currentParallelChunkOverheadMb = parallelOverheadMb

            val adaptiveBufferLimit = if (
                playerSettings.adaptiveVodBufferEnabled &&
                !LivePlaybackUiPolicy.isLiveContentType(contentType) &&
                !RecordingResume.isRecording(contentType)
            ) {
                AdaptiveVodBufferLimit(context, scope, nativeAllocator = playerSettings.nuvioPerformanceModeEnabled)
            } else {
                null
            }
            val loadControl = if (playerSettings.nuvioPerformanceModeEnabled) {
                effectiveBackBufferDurationMs = NuvioExoPlayerPerformanceHelper.backBufferMs
                currentBitrateAwareLoadControl = null
                Log.i(
                    PlayerRuntimeController.TAG,
                    "BUFFER_GATE: engine=exo-native-perf master=on parallelOverheadMb=$parallelOverheadMb; NuvioExoPlayerPerformanceHelper.buildLoadControl host=${diagnosticHost}"
                )
                NuvioExoPlayerPerformanceHelper.buildLoadControl(parallelOverheadMb, adaptiveBufferLimit)
            } else if (playerSettings.bufferEngineEnabled) {
                val bufferSettings = playerSettings.bufferSettings
                // Managed (default) caps the buffer at the device budget; off uses Target Buffer Size.
                // Stay full here even on a DV display; first frame tightens only for confirmed DV7.
                val budgetManaged = playerSettings.bufferBudgetManaged
                val budgetMbEffective = if (budgetManaged) {
                    (MemoryBudget.budgetMb - parallelOverheadMb).coerceAtLeast(MemoryBudget.MIN_BUFFER_MB)
                } else {
                    (MemoryBudget.effectiveBufferMb(bufferSettings.targetBufferSizeMb) - parallelOverheadMb)
                        .coerceAtLeast(MemoryBudget.MIN_BUFFER_MB)
                }
                val budgetBytes = budgetMbEffective.toLong() * 1024L * 1024L
                // Build with the user's back buffer so seek-back works immediately. First frame
                // lowers it to 0 only for confirmed DV7 on low-RAM; everything else keeps it.
                configuredBackBufferMs = bufferSettings.backBufferDurationMs
                val backBufferMsAtBuild = configuredBackBufferMs
                Log.i(
                    PlayerRuntimeController.TAG,
                    "BUFFER_GATE: engine=exo-custom master=on " +
                            "lowRam=${MemoryBudget.isLowRamTier} " +
                            "allowLarge=${playerSettings.allowLargeTargetBuffer} " +
                            "dv7conv=$libdoviConversionActive " +
                            "managed=$budgetManaged " +
                            "parallelOverheadMb=$parallelOverheadMb " +
                            "backBufferMsAtBuild=$backBufferMsAtBuild (set=$configuredBackBufferMs, lowered to 0 only for real DV7) " +
                            "budgetMb=$budgetMbEffective host=${diagnosticHost}"
                )
                effectiveBackBufferDurationMs = backBufferMsAtBuild
                val allocator = androidx.media3.exoplayer.upstream.DefaultAllocator(
                    true,
                    C.DEFAULT_BUFFER_SEGMENT_SIZE,
                    64,
                    playerSettings.nuvioPerformanceModeEnabled
                )
                BitrateAwareLoadControl(
                    minBufferMs = bufferSettings.minBufferMs,
                    maxBufferMs = bufferSettings.maxBufferMs,
                    bufferForPlaybackMs = bufferSettings.bufferForPlaybackMs,
                    bufferForPlaybackAfterRebufferMs = bufferSettings.bufferForPlaybackAfterRebufferMs,
                    backBufferDurationMs = backBufferMsAtBuild,
                    retainBackBufferFromKeyframe = true,
                    budgetBytes = budgetBytes,
                    allocator = allocator,
                    adaptiveBufferLimit = adaptiveBufferLimit
                ).also { currentBitrateAwareLoadControl = it }
            } else {
                // Stock LoadControl: DefaultLoadControl configured with 1.5s back buffer so 1s rewind doesn't clear buffer.
                effectiveBackBufferDurationMs = 1_500
                currentBitrateAwareLoadControl = null
                Log.i(
                    PlayerRuntimeController.TAG,
                    "BUFFER_GATE: engine=exo-stock master=off; DefaultLoadControl " +
                            "(1.5s back buffer, no VOD cache) host=${diagnosticHost}"
                )
                if (adaptiveBufferLimit != null) {
                    BitrateAwareLoadControl(
                        minBufferMs = DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,
                        maxBufferMs = DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
                        bufferForPlaybackMs = DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
                        bufferForPlaybackAfterRebufferMs = DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
                        backBufferDurationMs = effectiveBackBufferDurationMs,
                        retainBackBufferFromKeyframe = true,
                        budgetBytes = null,
                        allocator = androidx.media3.exoplayer.upstream.DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
                        adaptiveBufferLimit = adaptiveBufferLimit
                    )
                } else {
                    DefaultLoadControl.Builder()
                        .setBackBuffer(effectiveBackBufferDurationMs, /* retainBackBufferFromKeyframe = */ true)
                        .build()
                }
            }

            // The cache wraps whichever upstream data source it is given, so it does not depend on
            // either buffer engine. The low-RAM plus confirmed DV7 case is handled dynamically at
            // first frame, since the stream content is not known here.
            mediaSourceFactory.bufferEngineEnabled = playerSettings.bufferEngineEnabled
            mediaSourceFactory.bufferBudgetManaged = playerSettings.bufferBudgetManaged
            mediaSourceFactory.vodCacheEnabled = playerSettings.vodCacheEnabled
            mediaSourceFactory.vodCacheSizeMode = playerSettings.vodCacheSizeMode
            mediaSourceFactory.vodCacheSizeMb = playerSettings.vodCacheSizeMb
            mediaSourceFactory.nativeEngineEnabled = playerSettings.nuvioPerformanceModeEnabled

            mediaSourceFactory.nuvioPerformanceModeEnabled = playerSettings.nuvioPerformanceModeEnabled
            if (!isStalker && playerSettings.parallelNetworkEnabled && !isTorrentStream) {
                mediaSourceFactory.useParallelConnections = playerSettings.useParallelConnections
                mediaSourceFactory.parallelConnectionCount = playerSettings.parallelConnectionCount
                mediaSourceFactory.parallelChunkSizeKb = playerSettings.parallelChunkSizeKb
            } else {
                // Reset each playback so the factory doesn't keep last stream's state.
                mediaSourceFactory.useParallelConnections = false
            }

            // Log the effective state (post-gating), not the raw settings.
            val engineNative = androidx.media3.common.NuvioEngineConfig.get().isNativeAllocationEnabled()
            val effectiveNative = mediaSourceFactory.nuvioPerformanceModeEnabled || engineNative
            Log.i(
                PlayerRuntimeController.TAG,
                "BUFFER_NETWORK: bufferEngine=${playerSettings.bufferEngineEnabled} " +
                        "adaptiveVodBuffer=${adaptiveBufferLimit != null} " +
                        "parallelNetwork=${playerSettings.parallelNetworkEnabled} " +
                        "useParallel=${mediaSourceFactory.useParallelConnections} " +
                        "nuvioPerf=${mediaSourceFactory.nuvioPerformanceModeEnabled} " +
                        "engineNative=$engineNative useNativeEffective=$effectiveNative " +
                        "vodCache=${mediaSourceFactory.vodCacheEnabled} " +
                        "host=${diagnosticHost}"
            )

            currentDiagnostics = currentDiagnostics.copy(
                bufferEngineEnabled = playerSettings.bufferEngineEnabled,
                parallelNetworkEnabled = playerSettings.parallelNetworkEnabled
            )

            val safeAudioModeEnabled = safeAudioForcedStreamUrls.contains(requestedUrl)
            val audioDisabledForStream = audioDisabledForcedStreamUrls.contains(requestedUrl)
            val vc1TrackSelectionBypassActive = vc1TrackSelectionBypassStreamUrls.contains(requestedUrl)
            isSafeAudioModeActiveForCurrentPlayback = safeAudioModeEnabled
            isAudioDisabledForCurrentPlayback = audioDisabledForStream
            isVc1TrackSelectionBypassActiveForCurrentPlayback = vc1TrackSelectionBypassActive

            startupTrace?.mark(MovieStartupStep.SUBTITLES_AND_DISPLAY)
            val startupSubtitlePreparation = prepareStreamStartSubtitles(playerSettings)
            val awaitedAfr = withTimeoutOrNull(AFR_PREFLIGHT_TOTAL_TIMEOUT_MS) {
                afrJob.await()
            }
            if (awaitedAfr == null) {
                Log.w(PlayerRuntimeController.TAG, "AFR preflight await timed out in ExoPlayer branch; cancelling afrJob")
                afrJob.cancel()
            }

            if (!afrPreflightGate.isCurrent(afrPreflightToken)) return@launch

            // ── Libass Setup (From 0.5.7-beta/Left) ──
            requestedUseLibassByUser = playerSettings.useLibass
            val useLibass = when {
                !requestedUseLibassByUser -> false
                libassPipelineOverrideForCurrentStream != null -> libassPipelineOverrideForCurrentStream == true
                else -> true
            }
            // The new libass module always uses the SurfaceView overlay pipeline.
            // The old AssRenderType conversion is no longer needed.
            _uiState.update {
                it.copy(
                    useLibass = useLibass,
                    libassRenderType = playerSettings.libassRenderType,
                    libassRenderMode = playerSettings.effectiveLibassRenderMode
                )
            }
            // ── Track Selector Setup ──
            val adaptiveTrackSelectionFactory = AdaptiveTrackSelection.Factory(
                ADAPTIVE_QUALITY_INCREASE_MIN_DURATION_MS,
                AdaptiveTrackSelection.DEFAULT_MAX_DURATION_FOR_QUALITY_DECREASE_MS,
                AdaptiveTrackSelection.DEFAULT_MIN_DURATION_TO_RETAIN_AFTER_DISCARD_MS,
                AdaptiveTrackSelection.DEFAULT_BANDWIDTH_FRACTION
            )
            trackSelector = object : DefaultTrackSelector(context, adaptiveTrackSelectionFactory) {
                override fun selectAllTracks(
                    mappedTrackInfo: MappedTrackInfo,
                    rendererFormatSupports: Array<out Array<out IntArray>>,
                    rendererMixedMimeTypeAdaptationSupports: IntArray,
                    params: Parameters
                ): Array<ExoTrackSelection.Definition?> {
                    val streamMime = currentStreamMimeType
                    val isHls = streamMime != null && (
                        streamMime.equals(MimeTypes.APPLICATION_M3U8, ignoreCase = true) ||
                        streamMime.lowercase().contains("mpegurl") ||
                        streamMime.lowercase().contains("m3u8")
                    )
                    Log.d("NuvioTrackSelector", "selectAllTracks run: streamMime=$streamMime, isHls=$isHls")
                    if (isHls) {
                        for (rendererIndex in 0 until mappedTrackInfo.rendererCount) {
                            if (mappedTrackInfo.getRendererType(rendererIndex) == C.TRACK_TYPE_VIDEO) {
                                val trackGroups = mappedTrackInfo.getTrackGroups(rendererIndex)
                                for (groupIndex in 0 until trackGroups.length) {
                                    val group = trackGroups[groupIndex]
                                    for (trackIndex in 0 until group.length) {
                                        val format = group.getFormat(trackIndex)
                                        val support = rendererFormatSupports[rendererIndex][groupIndex][trackIndex]
                                        val formatSupport = RendererCapabilities.getFormatSupport(support)
                                        Log.d("NuvioTrackSelector", "Evaluating track: id=${format.id}, res=${format.width}x${format.height}, mime=${format.sampleMimeType}, codecs=${format.codecs}, support=${formatSupport}")
                                        if (formatSupport == C.FORMAT_EXCEEDS_CAPABILITIES) {
                                            val mime = format.sampleMimeType
                                            val isAvcOrHevc = mime == MimeTypes.VIDEO_H264 || mime == MimeTypes.VIDEO_H265
                                            val isAtMost1080p = format.width <= 1920 && format.height <= 1080
                                            val codecs = format.codecs?.lowercase() ?: ""
                                            val is10Bit = codecs.contains("main10") || codecs.contains("hevc.2") || codecs.contains("hev2")
                                            val isHdr = format.colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084
                                            val isStandard8Bit = !is10Bit && !isHdr

                                            Log.d("NuvioTrackSelector", "Conditions for id=${format.id}: isAvcOrHevc=$isAvcOrHevc, isAtMost1080p=$isAtMost1080p, isStandard8Bit=$isStandard8Bit")
                                            if (isAvcOrHevc && isAtMost1080p && isStandard8Bit) {
                                                Log.i("NuvioTrackSelector", "Upgraded track support to FORMAT_HANDLED for id=${format.id}")
                                                rendererFormatSupports[rendererIndex][groupIndex][trackIndex] =
                                                    RendererCapabilities.create(
                                                        C.FORMAT_HANDLED,
                                                        RendererCapabilities.ADAPTIVE_SEAMLESS,
                                                        RendererCapabilities.getTunnelingSupport(support),
                                                        RendererCapabilities.getHardwareAccelerationSupport(support),
                                                        RendererCapabilities.getDecoderSupport(support)
                                                    )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    var forceVc1VideoSelection = false
                    for (rendererIndex in 0 until mappedTrackInfo.rendererCount) {
                        if (mappedTrackInfo.getRendererType(rendererIndex) == C.TRACK_TYPE_VIDEO) {
                            val trackGroups = mappedTrackInfo.getTrackGroups(rendererIndex)
                            for (groupIndex in 0 until trackGroups.length) {
                                val group = trackGroups[groupIndex]
                                for (trackIndex in 0 until group.length) {
                                    val format = group.getFormat(trackIndex)
                                    val support = rendererFormatSupports[rendererIndex][groupIndex][trackIndex]
                                    val formatSupport = RendererCapabilities.getFormatSupport(support)
                                    if (Vc1VideoFormatHeuristics.isLikelyVc1(format.sampleMimeType, format.codecs, format.label) &&
                                        formatSupport != C.FORMAT_HANDLED &&
                                        formatSupport != C.FORMAT_UNSUPPORTED_DRM
                                    ) {
                                        forceVc1VideoSelection = true
                                        Log.i("NuvioTrackSelector", "Upgraded VC-1 track support to FORMAT_HANDLED so ExoPlayer attempts decoding: id=${format.id}")
                                        rendererFormatSupports[rendererIndex][groupIndex][trackIndex] =
                                            RendererCapabilities.create(
                                                C.FORMAT_HANDLED,
                                                RendererCapabilities.ADAPTIVE_SEAMLESS,
                                                RendererCapabilities.getTunnelingSupport(support),
                                                RendererCapabilities.getHardwareAccelerationSupport(support),
                                                RendererCapabilities.getDecoderSupport(support)
                                            )
                                    }
                                }
                            }
                        }
                    }
                    val selectionParams = if (forceVc1VideoSelection) {
                        params.buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
                            .setExceedVideoConstraintsIfNecessary(true)
                            .setExceedRendererCapabilitiesIfNecessary(true)
                            .setTunnelingEnabled(false)
                            .build()
                    } else {
                        params
                    }
                    return super.selectAllTracks(
                        mappedTrackInfo,
                        rendererFormatSupports,
                        rendererMixedMimeTypeAdaptationSupports,
                        selectionParams
                    )
                }
            }.apply {
                setParameters(buildUponParameters().setAllowInvalidateSelectionsOnRendererCapabilitiesChange(true))
                if (tunnelingActive && !safeAudioModeEnabled) {
                    setParameters(buildUponParameters().setTunnelingEnabled(true))
                } else if (safeAudioModeEnabled) {
                    setParameters(buildUponParameters().setTunnelingEnabled(false).setConstrainAudioChannelCountToDeviceCapabilities(true))
                }
                if (audioDisabledForStream) {
                    setParameters(buildUponParameters().setDisabledTrackTypes(setOf(C.TRACK_TYPE_AUDIO)))
                }
                if (vc1TrackSelectionBypassActive ||
                    Vc1VideoFormatHeuristics.isLikelyVc1Stream(
                        _uiState.value.currentStreamName,
                        streamName,
                        currentFilename,
                        currentStreamDescription,
                        url
                    )
                ) {
                    setParameters(
                        buildUponParameters()
                            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
                            .setExceedVideoConstraintsIfNecessary(true)
                            .setExceedRendererCapabilitiesIfNecessary(true)
                            .setForceHighestSupportedBitrate(true)
                    )
                }

                if (preferredAudioLanguages.isNotEmpty()) {
                    setParameters(buildUponParameters().setPreferredAudioLanguages(*preferredAudioLanguages.toTypedArray()))
                }

                val captioningManager = context?.getSystemService(Context.CAPTIONING_SERVICE) as? CaptioningManager
                if (captioningManager != null) {
                    if (!captioningManager.isEnabled) {
                        setParameters(buildUponParameters().setIgnoredTextSelectionFlags(C.SELECTION_FLAG_DEFAULT))
                    }
                    captioningManager.locale?.let { locale ->
                        setParameters(buildUponParameters().setPreferredTextLanguage(locale.isO3Language))
                    }
                }
                // Forced mode: disable ExoPlayer auto text selection; our logic handles it.
                if (playerSettings.subtitleStyle.useForcedSubtitles) {
                    setParameters(buildUponParameters().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true))
                }
                // When forced subtitles are disabled, tell ExoPlayer to ignore
                // SELECTION_FLAG_FORCED so it won't auto-select forced tracks.
                if (!playerSettings.subtitleStyle.useForcedSubtitles) {
                    val currentFlags = parameters.ignoredTextSelectionFlags
                    setParameters(
                        buildUponParameters().setIgnoredTextSelectionFlags(
                            currentFlags or C.SELECTION_FLAG_FORCED
                        )
                    )
                }
            }

            // ── Extractors & DV Hook ──
            val extractorsFactory = DefaultExtractorsFactory()
                .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ENABLE_HDMV_DTS_AUDIO_STREAMS)
                .setTsExtractorTimestampSearchBytes(1500 * TsExtractor.TS_PACKET_SIZE)

            // Manual Convert-to-DV8.1 uses mode 2; if a prior attempt at this stream
            // failed to play, force mode 1 this time (before the HDR10 fallback).
            val dv7Mode1Forced = dv7Mode1ForcedStreamUrls.contains(requestedUrl)
            val manualDv81Selected = playerSettings.dv7HandlingMode == Dv7HandlingMode.DV81_LIBDOVI
            isManualDv81Mode2ActiveForCurrentPlayback =
                manualDv81Selected &&
                effectiveDv7Mode == Dv7HandlingMode.DV81_LIBDOVI &&
                !libdoviModeOverrideActive &&
                !dv7Mode1Forced
            // DV7 conversion is handled app-side by DolbyVisionExtractorsFactory and the
            // vendored Matroska extractor (wired into effectiveExtractorsFactory below).
            if (!isStalker && isExperimentalDv7ToDv81ActiveForCurrentPlayback &&
                dv7ToDv81LastProbeReasonForCurrentPlayback != "ready") {
                dv7ToDv81LastProbeReasonForCurrentPlayback = "app-extractor-factory"
            }

            audioDelayUs.set(_uiState.value.audioDelayMs.toLong() * 1000L)
            subtitleDelayUs.set(_uiState.value.subtitleDelayMs.toLong() * 1000L)

            // ── Fallback Codec Setup ──
            // mapDv7ToHevc is now driven by effective mode (HDR10_BASE_LAYER strips DV7),
            // OR the error handler's per-stream override (preserved for retry-after-failure).
            val mapDv7ToHevcEnabled = effectiveDv7Mode == Dv7HandlingMode.HDR10_BASE_LAYER ||
                    dv7ToHevcForcedStreamUrls.contains(requestedUrl)
            val isHdr10BaseLayerModeActive = when (playerSettings.dv7HandlingMode) {
                Dv7HandlingMode.AUTO -> dv7AutoResult?.displayDv != true
                else -> effectiveDv7Mode == Dv7HandlingMode.HDR10_BASE_LAYER ||
                        effectiveDv7Mode == Dv7HandlingMode.STRIP_DV
            }
            com.nuvio.tv.core.player.dvmkv.DolbyVisionCompatibility.setHdr10BaseLayerModeActive(isHdr10BaseLayerModeActive)
            isMapDv7ToHevcActiveForCurrentPlayback = mapDv7ToHevcEnabled
            // Follows the conversion actually on for this playback, not only Auto's decision:
            // choosing "Convert to DV8.1" by hand left the decoder fallback off, so a box whose
            // Dolby Vision decoder doesn't list Profile 8 played the HDR10 base layer instead.
            val convertToDv81Active = !mapDv7ToHevcEnabled &&
                    isExperimentalDv7ToDv81ActiveForCurrentPlayback
            val forceSoftwareVideo = forceSoftwareVideoForStreamUrl == currentStreamUrl
            if (forceSoftwareVideo) Log.i(PlayerRuntimeController.TAG, "VIDEO_DECODER: this stream uses a software decoder after a hardware failure")
            val codecSelector = if (forceSoftwareVideo) {
                softwareVideoCodecSelector(createDolbyVisionFallbackCodecSelector(convertToDv81Active = convertToDv81Active))
            } else {
                createDolbyVisionFallbackCodecSelector(convertToDv81Active = convertToDv81Active)
            }
            scope.launch(kotlinx.coroutines.Dispatchers.Default) { softwareOnlyDecoderNames }
            // Bluetooth media sink (A2DP / LE Audio): Media3 only advertises PCM. Do not attempt
            // optical/HDMI passthrough — decode to PCM and let the BT stack encode SBC/AAC/aptX/LDAC.
            val isBluetoothAudioOutput = currentAudioOutputRoute?.isBluetooth == true ||
                AudioOutputRouteDetector.isBluetoothMediaOutput(context)
            // Force-optical must never win over Bluetooth: AC3/DTS AudioTrack to A2DP fails hard.
            val isForcePassthroughActive = !isBluetoothAudioOutput &&
                playerSettings.forceOpticalPassthrough &&
                playerSettings.decoderPriority != 0
            // Prefer FFmpeg/extension audio decoder on BT so multi-channel TrueHD/DTS always
            // decode to stereo PCM even when the platform MediaCodec path is flaky.
            val effectiveDecoderPriority = if (
                hasTriedAudioPcmFallback ||
                isForcePassthroughActive ||
                isBluetoothAudioOutput
            ) {
                DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
            } else {
                playerSettings.decoderPriority
            }
            // A2DP is stereo; force a clean 2.0 downmix so surround content is audible and balanced.
            val bluetoothStereoDownmix = isBluetoothAudioOutput
            val effectiveDownmixEnabled = playerSettings.effectiveDownmixEnabled || bluetoothStereoDownmix
            val effectiveAudioOutputChannels = if (bluetoothStereoDownmix) {
                com.nuvio.tv.data.local.AudioOutputChannels.CHANNELS_2_0
            } else {
                playerSettings.audioOutputChannels
            }
            nightModeAudioProcessor.setMode(playerSettings.nightMode)
            if (isBluetoothAudioOutput) {
                Log.i(
                    PlayerRuntimeController.TAG,
                    "Bluetooth media output active (route=${currentAudioOutputRoute?.key}): " +
                        "PCM-only sink, stereo downmix, no optical passthrough"
                )
            }

            // ── Renderers Factory (Combining Libass offsets + Audio Gain + Video Fallback) ──
            val renderersFactory = SubtitleOffsetRenderersFactory(
                context = context,
                startupTrace = startupTrace,
                subtitleDelayUsProvider = { subtitleDelayUs.get() + streamSubtitleDelayUs.get() },
                audioDelayUsProvider = audioDelayUs::get,
                shouldNormalizeCuePositionProvider = { true },
                shouldStripSdhProvider = {
                    currentPlayerSettingsForReport.subtitleStyle.stripSdh
                },
                isBuiltInSubtitleProvider = {
                    _uiState.value.selectedAddonSubtitle == null
                },
                subtitleTrackKeyProvider = {
                    val state = _uiState.value
                    val addonUrl = state.selectedAddonSubtitle?.url
                    if (addonUrl != null) {
                        "addon:$addonUrl"
                    } else {
                        val track = state.subtitleTracks.getOrNull(state.selectedSubtitleTrackIndex)
                        "internal:${state.currentStreamUrl.orEmpty()}:${state.selectedSubtitleTrackIndex}:${track?.trackId.orEmpty()}:${track?.language.orEmpty()}:${track?.name.orEmpty()}"
                    }
                },
                isSidecarAddonSubtitleActiveProvider = {
                    isSidecarAddonSubtitleActive()
                },
                videoBoundsFractionProvider = {
                    val pv = exoPlayerView
                    if (pv != null) pv.videoBoundsFraction(videoAspectRatio) else null
                },
                gainAudioProcessor = gainAudioProcessor,
                nightModeAudioProcessor = nightModeAudioProcessor,
                downmixEnabled = effectiveDownmixEnabled,
                audioOutputChannels = effectiveAudioOutputChannels,
                downmixNormalizationEnabled = !playerSettings.maintainOriginalAudioOnDownmix,
                downmixLfeLevel = playerSettings.downmixLfeLevel.level,
                forceOpticalPassthrough = isForcePassthroughActive,
                bluetoothForcePcm = isBluetoothAudioOutput,
                playbackSpeedProvider = { _uiState.value.playbackSpeed },
                initialForcePcm = hasTriedAudioPcmFallback || isBluetoothAudioOutput,
                preferSoftwareAudioOnly = isBluetoothAudioOutput,
                mapDv7ToHevc = mapDv7ToHevcEnabled,
                isInBackgroundProvider = { isInBackground },
                onPlaybackSpeedAwareAudioSinkCreated = { playbackSpeedAwareAudioSink = it },
                onFfmpegAudioRendererChanged = { renderer ->
                    ffmpegAudioRenderer = renderer
                    renderer?.applyDownmixSettings(
                        downmixEnabled = effectiveDownmixEnabled,
                        audioOutputChannels = effectiveAudioOutputChannels,
                        downmixNormalizationEnabled = !playerSettings.maintainOriginalAudioOnDownmix,
                        lfeMixLevel = playerSettings.downmixLfeLevel.level,
                        forceOpticalPassthrough = isForcePassthroughActive
                    )
                    applyCenterMixLevel(_uiState.value.centerMixLevelDb)
                    updateAudioControlAvailability()
                },
                onCuesShown = subtitleCueTracker::update,
                presentCues = { cues -> presentExoCues(cues) }
            ).setExtensionRendererMode(effectiveDecoderPriority)
                .setEnableDecoderFallback(true)
                .setMediaCodecSelector(codecSelector)
                .applyMapDv7ToHevcIfSupported(mapDv7ToHevcEnabled)

            // The app-level factory performs DV7 conversion for the in-band-RPU containers
            // (MP4/fMP4/TS); MKV goes through the vendored extractor. Pass-through for non-DV.
            val stripDvRpuEnabled = playerSettings.dv7HandlingMode == Dv7HandlingMode.STRIP_DV ||
                    effectiveDv7Mode == Dv7HandlingMode.HDR10_BASE_LAYER
            if (stripDvRpuEnabled) {
                Log.i(PlayerRuntimeController.TAG, "DV_RPU_STRIP: enabled — will remove DV RPU NALs")
            }
            val stripHdr10PlusSei = playerSettings.stripHdr10PlusSei
            if (stripHdr10PlusSei) {
                Log.i(PlayerRuntimeController.TAG, "HDR10PLUS_STRIP: enabled — will remove HDR10+ SEI NALs")
            }
            val zeroDoviLevel5 = deviceLocalPlayerPreferences.zeroDoviLevel5.first() && DoviBridge.isAvailable()
            if (zeroDoviLevel5) {
                Log.i(PlayerRuntimeController.TAG, "DV_L5_ZERO: enabled — will zero non-zero DV Level 5 offsets")
            }

            // Always use DolbyVisionExtractorsFactory: when no DV feature is active it
            // still swaps stock Matroska for the vendored extractor (DTS-HD MA / DTS:X
            // first-sample sniff). MP4/TS extractors are returned untouched when
            // config is inactive.
            val effectiveExtractorsFactory: ExtractorsFactory =
                    DolbyVisionExtractorsFactory(
                        delegate = extractorsFactory,
                        config = DolbyVisionConversionConfig(
                            active = isExperimentalDv7ToDv81ActiveForCurrentPlayback,
                            forcedMode = when {
                                libdoviModeOverrideActive -> libdoviModeOverride
                                dv7Mode1Forced -> 1
                                else -> -1
                            },
                            preserveMapping = playerSettings.dv7ToDv81PreserveMappingEnabled &&
                                    manualDv81Selected,
                            dv5Enabled = playerSettings.dv5ToDv81Enabled,
                            manualDv81 = manualDv81Selected && !dv7Mode1Forced
                        ),
                        stripDvRpu = stripDvRpuEnabled,
                        stripHdr10PlusSei = stripHdr10PlusSei,
                        zeroDoviLevel5 = zeroDoviLevel5,
                        inspectDolbyVisionRpu = DoviBridge.isInspectionAvailable(),
                        statsGeneration = dvStatsGeneration
                    ).let { if (isStalker) it else autoSyncExtractorsFactory(it, url, headers) } // AutoSync hook
            configureBdavAutoSync() // AutoSync hook for Blu-ray clips

            setLoadingStatus(
                phase = "building_player",
                message = context.getString(R.string.player_loading_building)
            )
            // ── Build ExoPlayer ──
            val buildDefaultPlayer = {
                // The actual MediaSource is built by mediaSourceFactory.createMediaSource()
                // (setMediaSource below), NOT the DefaultMediaSourceFactory on the builder.
                // So the DV7 app-level factory must be wired in here, otherwise
                // createMediaSource falls back to a plain DefaultExtractorsFactory and the
                // conversion never runs. (The libass path wires it via buildWithAssSupportCompat.)
                mediaSourceFactory.configureSubtitleParsing(
                    // Always wire the Matroska factory — DTS-HD sniff must not depend on DV.
                    extractorsFactory = effectiveExtractorsFactory,
                    subtitleParserFactory = null
                )
                val playerDataSourceFactory = prepared?.policy?.let {
                    androidx.media3.datasource.DefaultDataSource.Factory(context, it.httpFactory())
                } ?: PlayerPlaybackNetworking.createDataSourceFactory(context, headers)
                ExoPlayer.Builder(context)
                    .setBandwidthMeter(bandwidthMeter)
                    .setTrackSelector(trackSelector!!)
                    .setMediaSourceFactory(DefaultMediaSourceFactory(playerDataSourceFactory, effectiveExtractorsFactory))
                    .setRenderersFactory(renderersFactory)
                    .setLoadControl(loadControl)
                    .setReleaseTimeoutMs(PLAYER_RELEASE_TIMEOUT_MS)
                    .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
                    .build()
            }

            disposeExoPlayerBeforeRebuild()
            mediaSourceFactory.stalkerMediaPolicy = prepared?.policy
            delay(PLAYER_REBUILD_SETTLE_DELAY_MS)
            if (!afrPreflightGate.isCurrent(afrPreflightToken)) return@launch
            // Sync background state in case the host activity already left RESUMED before
            // PlayerScreen registered its lifecycle observer.
            val hostLifecycleState =
                (currentHostActivity() as? androidx.lifecycle.LifecycleOwner)?.lifecycle?.currentState
            if (hostLifecycleState != null &&
                !hostLifecycleState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
            ) {
                isInBackground = true
            }
            // Left the foreground while preparing: build on return instead of claiming a decoder
            // the foreground app may need. The resume rebuild uses currentStreamUrl.
            if (releaseDecoderOnBackground && isInBackground && requestedUrl == currentStreamUrl) {
                pendingBackgroundCrashRecovery = true
                startupTrace?.retire()
                return@launch
            }

            startupTrace?.mark(MovieStartupStep.ENGINE_BUILD)
            _exoPlayer = if (useLibass) {
                // Set libass render scale before building the player - this controls
                // the rasterization resolution of the atlas pipeline.
                com.nuvio.tv.libass.media.AssHandler.setRenderScale(
                    playerSettings.libassRenderScale.scale
                )
                val playerDataSourceFactory = prepared?.policy?.let {
                    androidx.media3.datasource.DefaultDataSource.Factory(context, it.httpFactory())
                } ?: PlayerPlaybackNetworking.createDataSourceFactory(context, headers)
                ExoPlayer.Builder(context)
                    .setBandwidthMeter(bandwidthMeter)
                    .setLoadControl(loadControl)
                    .setTrackSelector(trackSelector!!)
                    .setMediaSourceFactory(DefaultMediaSourceFactory(playerDataSourceFactory, effectiveExtractorsFactory))
                    .setReleaseTimeoutMs(PLAYER_RELEASE_TIMEOUT_MS)
                    .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
                    .buildWithAssSupportCompat(
                        context = context,
                        playerMediaSourceFactory = mediaSourceFactory,
                        dataSourceFactory = playerDataSourceFactory,
                        extractorsFactory = effectiveExtractorsFactory,
                        renderersFactory = renderersFactory
                    )
            } else {
                buildDefaultPlayer()
            }
            _loadControl = loadControl
            activePlayerUsesLibass = useLibass
            libassPipelineSwitchInFlight = false

            if (useLibass) {
                _exoPlayer?.getAssHandlerCompat()?.let { handler ->
                    handler.applyAssFontScaleCompat(
                        (_uiState.value.effectiveAssSubtitleStyle.size / 100f).coerceIn(0.5f, 3.0f)
                    )
                    // Apply video effects only when an ASS track has been detected for
                    // this stream. On first init, no tracks are known yet so effects are
                    // skipped. When tracks scan finds ASS, the player is rebuilt and this
                    // code runs again with hasDetectedAssSsaTrackForCurrentStream == true.
                    // This avoids DVFP overhead on non-ASS content.
                    val shouldApplyEffects = hasDetectedAssSsaTrackForCurrentStream &&
                        playerSettings.effectiveLibassRenderMode != LibassRenderMode.OVERLAY
                    if (shouldApplyEffects) {
                        val effect = com.nuvio.tv.libass.media.effect.AssVideoEffectAsync(handler)
                        activeAssVideoEffect = effect
                        _exoPlayer?.setVideoEffects(listOf(effect))
                    } else {
                        activeAssVideoEffect = null
                    }
                    // Propagate any saved subtitle delay to libass.
                    handler.subtitleDelayUs = subtitleDelayUs.get() + streamSubtitleDelayUs.get()
                    handler.audioDelayUs = audioDelayUs.get()
                }
            }

            _exoPlayer?.apply {
                val audioAttributes = AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build()
                setAudioAttributes(audioAttributes, true)
                setPlaybackSpeed(_uiState.value.playbackSpeed)
                if (applyPcmFallbackOnStartup) {
                    pendingAudioPcmFallbackRebuild = false
                    hasTriedAudioPcmFallback = true
                }

                if (playerSettings.skipSilence) skipSilenceEnabled = true
                setHandleAudioBecomingNoisy(true)

                // prepare() can notify listeners synchronously. Observe the first transition even
                // when publishing it to the media session delays the regular UI listener.
                if (startupTrace != null) {
                    addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(playbackState: Int) {
                            when (playbackState) {
                                Player.STATE_BUFFERING -> startupTrace.mark(MovieStartupStep.BUFFERING)
                                Player.STATE_READY -> startupTrace.mark(MovieStartupStep.READY)
                            }
                        }
                    })
                }
                startupTrace?.mark(MovieStartupStep.SESSION_ENTER)
                runCatching { installExoMediaSession(this) }
                    .onSuccess { startupTrace?.mark(MovieStartupStep.SESSION_RETURNED) }
                    .onFailure {
                        startupTrace?.mark(MovieStartupStep.SESSION_FAILED)
                        it.printStackTrace()
                    }

                applyAudioAmplification(_uiState.value.audioAmplificationDb)
                applyCenterMixLevel(_uiState.value.centerMixLevelDb)

                notifyAudioSessionUpdate(true)

                val preferred = playerSettings.subtitleStyle.preferredLanguage
                val secondary = playerSettings.subtitleStyle.secondaryPreferredLanguage
                applySubtitlePreferences(preferred, secondary)
                applyStartupSubtitlePreparation(startupSubtitlePreparation)
                val startupSubtitleConfigurations = buildStartupSubtitleConfigurations(startupSubtitlePreparation)
                val initialResumePosition = resolvePendingInitialResumePosition()
                playbackAnalyticsDiagnostics.setStartupStartPosition(initialResumePosition)
                playbackAnalyticsDiagnostics.recordRawEventLine(
                    "PLAYER_INIT: engine=EXOPLAYER host=${diagnosticHost} " +
                        "playbackSpeed=${_uiState.value.playbackSpeed} " +
                        "resumePositionMs=$initialResumePosition mime=${currentStreamMimeType ?: "unknown"} " +
                        "bufferEngine=${playerSettings.bufferEngineEnabled} parallel=${mediaSourceFactory.useParallelConnections} " +
                        "vodCache=${mediaSourceFactory.vodCacheEnabled} tunneling=$tunnelingActive"
                )
                val initialMediaSource = mediaSourceFactory.createMediaSource(
                    context = context,
                    url = url,
                    headers = headers,
                    subtitleConfigurations = startupSubtitleConfigurations,
                    subtitleRoutes = subtitleRoutes(startupSubtitlePreparation.attachedSubtitles),
                    filename = currentFilename,
                    responseHeaders = currentStreamResponseHeaders,
                    mimeTypeOverride = currentStreamMimeType,
                    audioDelayUsProvider = audioDelayUs::get,
                    mediaMetadata = buildMediaSessionMetadata(),
                    cacheKey = currentStreamCacheKey,
                    bluray = currentStreamBluray,
                    startupTrace = startupTrace,
                    clearKeys = currentClearKeys
                )

                if (initialResumePosition > 0L) {
                    setMediaSource(initialMediaSource, initialResumePosition)
                    updatePlaybackTimeline(currentPosition = initialResumePosition)
                } else {
                    setMediaSource(initialMediaSource)
                }

                setLoadingStatus(
                    phase = "starting_stream",
                    message = context.getString(R.string.player_loading_starting)
                )
                val isTunneledPlayback = tunnelingActive
                // Hold playWhenReady=false through prepare() so audio does not race ahead
                // while the video decoder is still opening. The first STATE_READY primes the
                // pipeline (ColdStartPrime); synchronized play() begins in onRenderedFirstFrame().
                //
                // Exception: tunneled playback bypasses the normal video rendering pipeline
                // so onRenderedFirstFrame() never fires — TunneledFirstReady starts on READY.
                playWhenReady = false
                com.nuvio.tv.core.usenet.UsenetStartupDiagnostics.attach(this, context)
                com.nuvio.tv.core.usenet.UsenetStartupDiagnostics.mark(currentStreamUrl, "prepare")
                startupTrace?.mark(MovieStartupStep.PREPARE_ENTER)
                prepare()
                startupTrace?.mark(MovieStartupStep.PREPARE_RETURNED)

                addListener(object : Player.Listener {
                    override fun onPositionDiscontinuity(
                        oldPosition: Player.PositionInfo,
                        newPosition: Player.PositionInfo,
                        reason: Int
                    ) {
                        if (isReleasingPlayer || reason != Player.DISCONTINUITY_REASON_SEEK) return
                        // Holding the seek button emits a discontinuity per step, and reading the
                        // span set on each one is real work on a cache holding thousands of spans.
                        val seekedToMs = newPosition.positionMs
                        seekSourceLogJob?.cancel()
                        seekSourceLogJob = scope.launch {
                            delay(SEEK_SOURCE_SETTLE_MS)
                            val heldForTitle = mediaSourceFactory.vodCacheBytesForKey(
                                currentStreamCacheKey,
                                currentStreamUrl
                            )
                            Log.i(
                                PlayerRuntimeController.TAG,
                                "SEEK_SOURCE: toMs=$seekedToMs " +
                                    "durationMs=${_exoPlayer?.duration ?: -1L} " +
                                    "titleCachedMb=${if (heldForTitle < 0L) -1L else heldForTitle / (1024L * 1024L)}"
                            )
                        }
                    }

                    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                        if (isReleasingPlayer) return
                        if (pendingResumeProgress?.isPercentOnlyResume() == true && duration > 0L) {
                            tryApplyPendingResumeProgress(this@apply)
                        }
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (isReleasingPlayer) return
                        logScrobbleDiagnostic(
                            "exo_playback_state",
                            "playbackState=$playbackState playWhenReady=$playWhenReady isPlaying=$isPlaying " +
                                "userPaused=$userPausedManually"
                        )
                        if (playbackState == Player.STATE_READY) {
                            mediaSourceFactory.unlockStartupPrefetch()
                        }
                        val playerDuration = duration
                        if (playerDuration > lastKnownDuration) { lastKnownDuration = playerDuration }
                        val isBuffering = playbackState == Player.STATE_BUFFERING
                        updatePlaybackTimeline(duration = playerDuration.coerceAtLeast(0L))
                        // Only mark playbackEnded for real finishes so PlayerScreen does not
                        // dispatch next-episode navigation for short debrid/error placeholders.
                        val naturalEnded = playbackState == Player.STATE_ENDED &&
                            !isPlayingDiscExtra() &&
                            shouldTreatAsNaturalPlaybackCompletion(
                                hasRenderedFirstFrame = hasRenderedFirstFrame,
                                hasFatalError = !_uiState.value.error.isNullOrBlank(),
                                durationMs = playerDuration.coerceAtLeast(0L).let { d ->
                                    maxOf(d, lastKnownDuration)
                                }
                            )
                        _uiState.update {
                            it.copy(
                                isBuffering = if (NuvioExoPlayerPerformanceHelper.shouldSuppressBufferingUi(
                                    suppressBufferingUiForSeek, seekBufferingUiDeferred, isBuffering
                                )) false else isBuffering,
                                playbackEnded = naturalEnded
                            )
                        }
                        updateAudioControlAvailability()

                        // Rebuffer telemetry: a rebuffer is STATE_BUFFERING entered
                        // AFTER the first frame (initial startup buffering is excluded).
                        // Accumulate time spent rebuffering; closed out on any non-buffering state.
                        if (playbackState == Player.STATE_BUFFERING) {
                            if (hasRenderedFirstFrame && rebufferStartedAtMs == 0L) {
                                rebufferCount += 1
                                rebufferStartedAtMs = SystemClock.elapsedRealtime()
                                playbackAnalyticsDiagnostics.onRebufferStarted(this@apply, rebufferCount)
                                Log.i(
                                    PlayerRuntimeController.TAG,
                                    "REBUFFER: count=$rebufferCount totalRebufferMs=$rebufferTotalMs " +
                                        "bufferEngine=${currentDiagnostics.bufferEngineEnabled} " +
                                        "dv7dovi=${isExperimentalDv7ToDv81ActiveForCurrentPlayback} " +
                                        "host=${currentStreamUrl.safeHost()}"
                                )
                            }
                        } else if (rebufferStartedAtMs != 0L) {
                            val lastRebufferMs = (SystemClock.elapsedRealtime() - rebufferStartedAtMs).coerceAtLeast(0L)
                            rebufferTotalMs += lastRebufferMs
                            rebufferStartedAtMs = 0L
                            playbackAnalyticsDiagnostics.onRebufferEnded(this@apply, rebufferTotalMs, lastRebufferMs)
                        }

                        if (isScrubbingModeActive) {
                            isScrubbingModeActive = false
                            _exoPlayer?.setScrubbingModeParameters(
                                ScrubbingModeParameters.Builder().build()
                            )
                        }

                        if (playbackState == Player.STATE_BUFFERING && !hasRenderedFirstFrame) {
                            _uiState.update { state ->
                                if (state.loadingOverlayEnabled && !state.showLoadingOverlay) {
                                    recordLoadingDiagnosticEvent(
                                        phase = "buffering_before_first_frame",
                                        message = context.getString(R.string.player_loading_buffering),
                                        detail = "overlay_reopened"
                                    )
                                    state.copy(showLoadingOverlay = true, showControls = false, loadingMessage = context.getString(R.string.player_loading_buffering))
                                } else {
                                    recordLoadingDiagnosticEvent(
                                        phase = "buffering_before_first_frame",
                                        message = context.getString(R.string.player_loading_buffering)
                                    )
                                    state.copy(loadingMessage = context.getString(R.string.player_loading_buffering))
                                }
                            }
                        }

                        // Arm stall watchdog while buffering.
                        if (playbackState == Player.STATE_BUFFERING) {
                            maybeScheduleStallWatchdog()
                        } else {
                            cancelStallWatchdog()
                        }

                        if (playbackState == Player.STATE_BUFFERING && pendingSeekTelemetryAwaitingFirstFrame && pendingSeekTelemetryReadyAssumed) {
                            pendingSeekTelemetryReadyAtMs = 0L
                            pendingSeekTelemetryReadyLatencyMs = -1L
                            pendingSeekTelemetryReadyAssumed = false
                        }

                        if (playbackState == Player.STATE_READY) {
                            if (pendingSeekTelemetryRequestedAtMs > 0L && pendingSeekTelemetryReadyAtMs <= 0L) {
                                val latencyMs = (System.currentTimeMillis() - pendingSeekTelemetryRequestedAtMs).coerceAtLeast(0L)
                                pendingSeekTelemetryReadyAtMs = System.currentTimeMillis()
                                pendingSeekTelemetryReadyLatencyMs = latencyMs
                            }
                            // Don't auto-play on the initial STATE_READY — wait
                            // for onRenderedFirstFrame() to ensure A/V sync.
                            // Exception: tunneled playback never fires
                            // onRenderedFirstFrame(), so we must start here.
                            val readyTransition = PlayerStartupPlaybackPolicy.onStateReady(
                                PlayerStartupPlaybackPolicy.ReadyState(
                                    shouldEnforceAutoplayOnFirstReady = shouldEnforceAutoplayOnFirstReady,
                                    hasRenderedFirstFrame = hasRenderedFirstFrame,
                                    userPausedManually = userPausedManually,
                                    startPaused = startPaused,
                                    isTunneledPlayback = isTunneledPlayback,
                                )
                            )
                            shouldEnforceAutoplayOnFirstReady =
                                readyTransition.nextState.shouldEnforceAutoplayOnFirstReady
                            val firstFrameAlreadyRendered = hasRenderedFirstFrame
                            if (readyTransition.nextState.hasRenderedFirstFrame && isTunneledPlayback) {
                                if (!hasRenderedFirstFrame) recordPlayedRelease()
                                tunneledFirstFrameAssumed = !hasRenderedFirstFrame
                                hasRenderedFirstFrame = true
                            }
                            when (val action = readyTransition.action) {
                                is PlayerStartupPlaybackPolicy.ReadyAction.TunneledFirstReady -> {
                                    startupTrace?.mark(MovieStartupStep.TUNNELED_READY)
                                    mediaSourceFactory.unlockStartupPrefetch()
                                    playbackAnalyticsDiagnostics.onSyntheticFirstFrame(this@apply)
                                    if (_uiState.value.postPlayDismissedForCurrentEpisode) {
                                        _uiState.update { it.copy(postPlayDismissedForCurrentEpisode = false) }
                                    }
                                    if (action.setPlayWhenReady) {
                                        playWhenReady = true
                                    }
                                    if (action.callPlay) {
                                        play()
                                    }
                                    finishLoadingDiagnostics("first_frame_ready")
                                    currentDiagnostics = recordFirstFrameDiagnostics(this@apply, currentDiagnostics, playerSettings)
                                    _uiState.update {
                                        it.copy(
                                            showLoadingOverlay = false,
                                            loadingMessage = null,
                                            loadingProgress = if (it.loadingProgress != null) 1f else null,
                                            showPlayerEngineSwitchInfo = false
                                        )
                                    }
                                    // Read here unless onRenderedFirstFrame() already did:
                                    // marking the frame rendered keeps it from reading later.
                                    if (!firstFrameAlreadyRendered) loadExoChapters()
                                }
                                is PlayerStartupPlaybackPolicy.ReadyAction.ColdStartPrime -> {
                                    if (action.setPlayWhenReady) {
                                        playWhenReady = true
                                    }
                                    if (action.callPlay) {
                                        play()
                                    }
                                }
                                is PlayerStartupPlaybackPolicy.ReadyAction.PreFirstFrameResume -> {
                                    if (action.setPlayWhenReady) {
                                        playWhenReady = true
                                    }
                                    if (action.callPlay) {
                                        play()
                                    }
                                }
                                is PlayerStartupPlaybackPolicy.ReadyAction.PostFirstFrameResume -> {
                                    if (action.callPlay) {
                                        play()
                                    }
                                }
                                PlayerStartupPlaybackPolicy.ReadyAction.None -> Unit
                            }
                            tryApplyPendingResumeProgress(this@apply)
                            _uiState.value.pendingSeekPosition?.let { position ->
                                seekTo(position)
                                if (NuvioExoPlayerPerformanceHelper.enabled) {
                                    seekBufferingUiDeferred = true
                                    seekBufferingUiJob?.cancel()
                                    seekBufferingUiJob = scope.launch {
                                        delay(seekBufferingUiDelayMs)
                                        seekBufferingUiDeferred = false
                                        if (pendingSeekFlush) {
                                            _uiState.update { it.copy(isBuffering = true) }
                                        }
                                    }
                                }
                                _uiState.update { it.copy(pendingSeekPosition = null) }
                            }
                            tryAutoSelectPreferredSubtitleFromAvailableTracks()
                            if (!NuvioExoPlayerPerformanceHelper.shouldGuardTrackRebuild() || !hasRenderedFirstFrame) {
                                trackSelectionParameters = trackSelectionParameters.buildUpon().build()
                            }
                            maybeScheduleFirstFrameWatchdog()
                        } else if (playbackState == Player.STATE_ENDED || playbackState == Player.STATE_IDLE) {
                            cancelFirstFrameWatchdog()
                        }

                        if (playbackState == Player.STATE_ENDED) {
                            // Re-persist diagnostics with the final rebuffer totals (the
                            // first-frame snapshot captured 0, since rebuffers accrue after).
                            Log.i(
                                PlayerRuntimeController.TAG,
                                "BUFFER_SUMMARY: rebuffers=$rebufferCount rebufferTotalMs=$rebufferTotalMs " +
                                    "bufferEngine=${currentDiagnostics.bufferEngineEnabled} host=${currentStreamUrl.safeHost()}"
                            )
                            if (currentDiagnostics.result == "Played") {
                                currentDiagnostics = currentDiagnostics.copy(
                                    rebufferCount = rebufferCount,
                                    rebufferTotalMs = rebufferTotalMs,
                                    vodCacheStats = mediaSourceFactory.vodCacheStatsLabel(context)
                                )
                                val endDiagnostics = currentDiagnostics
                                lastPlaybackDiagnosticsForReport = endDiagnostics
                                scope.launch {
                                    runCatching { playerSettingsDataStore.setLastPlaybackDiagnostics(endDiagnostics) }
                                }
                            }
                            // Marks watched + auto-play next only for real episode finishes;
                            // short debrid/error placeholders are ignored (see #2819).
                            handleNaturalPlaybackEnded()
                        }

                        refreshStableProgressResetGate()
                    }

                    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                        if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST &&
                            playbackState != Player.STATE_ENDED && playbackState != Player.STATE_IDLE
                        ) webhookSession.events.pause()
                    }

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        logScrobbleDiagnostic(
                            "exo_is_playing_changed",
                            "isPlaying=$isPlaying playbackState=$playbackState playWhenReady=$playWhenReady " +
                                "userPaused=$userPausedManually"
                        )
                        _uiState.update { it.copy(isPlaying = isPlaying) }
                        if (isPlaying) {
                            userPausedManually = false
                            cancelPauseOverlay()
                            startProgressUpdates()
                            startWatchProgressSaving()
                            scheduleHideControls()
                            tryShowParentalGuide()
                            emitScrobbleStart()
                        } else {
                            if (userPausedManually) schedulePauseOverlay() else cancelPauseOverlay()
                            if (playbackState == Player.STATE_ENDED || playbackState == Player.STATE_IDLE) {
                                stopProgressUpdates()
                            }
                            stopWatchProgressSaving()
                            if (playbackState == Player.STATE_BUFFERING) {
                                saveWatchProgressIfNeeded()
                            } else {
                                when (trackingActionForNonPlayingState(playbackState)) {
                                    TrackingScrobbleAction.PAUSE -> emitPauseScrobbleForCurrentProgress()
                                    TrackingScrobbleAction.STOP -> emitStopScrobbleForCurrentProgress()
                                    TrackingScrobbleAction.START, null -> Unit
                                }
                                saveWatchProgress()
                            }
                        }
                        refreshStableProgressResetGate()
                    }

                    override fun onEvents(player: Player, events: Player.Events) {
                        if (watchStatsRepository.trackingEnabled.value && events.containsAny(
                                Player.EVENT_IS_PLAYING_CHANGED,
                                Player.EVENT_TIMELINE_CHANGED
                            )
                        ) {
                            updateExoWatchStats(player)
                        }
                        if (player !== _exoPlayer || isReleasingPlayer) return
                        if (events.containsAny(Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED)) {
                            val bufferingWithPlayIntent = player.isBufferingWithPlayIntent()
                            _uiState.update { it.copy(isExoBufferingWithPlayIntent = bufferingWithPlayIntent) }
                        }
                    }

                    override fun onTracksChanged(tracks: Tracks) {
                        updateAvailableTracks(tracks)
                    }

                    override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                        if (videoSize.width > 0 && videoSize.height > 0) {
                            currentVideoWidth = videoSize.width
                            currentVideoHeight = videoSize.height
                            Log.d(PlayerRuntimeController.TAG, "onVideoSizeChanged: updated resolution to ${videoSize.width}x${videoSize.height}")
                        }
                    }

                    override fun onRenderedFirstFrame() {
                        startupTrace?.mark(MovieStartupStep.FIRST_FRAME)
                        val isFirstFrame = !hasRenderedFirstFrame  // capture BEFORE flipping
                        hasRenderedFirstFrame = true
                        if (isFirstFrame) recordPlayedRelease()
                        tunneledFirstFrameAssumed = false
                        mediaSourceFactory.unlockStartupPrefetch()
                        if (isFirstFrame && _uiState.value.postPlayDismissedForCurrentEpisode) {
                            _uiState.update { it.copy(postPlayDismissedForCurrentEpisode = false) }
                        }
                        updateAudioControlAvailability()
                        val revealFirstFrame = {
                            // Start playback now that the first video frame is
                            // visible: audio and video begin in sync.
                            if (!startPaused && !userPausedManually) {
                                playWhenReady = true
                                play()
                            }
                            _uiState.update {
                                it.copy(
                                    showLoadingOverlay = false,
                                    loadingMessage = null,
                                    loadingProgress = if (it.loadingProgress != null) 1f else null,
                                    loadingIssueReportVisible = false,
                                    loadingIssueElapsedMs = 0L,
                                    showPlayerEngineSwitchInfo = false
                                )
                            }
                        }
                        if (pendingResumeProgress?.isPercentOnlyResume() == true) {
                            heldPercentResumeFrameRelease = revealFirstFrame
                        } else {
                            heldPercentResumeFrameRelease = null
                            revealFirstFrame()
                        }
                        refreshStableProgressResetGate()
                        cancelFirstFrameWatchdog()
                        finishLoadingDiagnostics("first_frame_rendered")

                        if (isFirstFrame) {
                            currentDiagnostics = recordFirstFrameDiagnostics(this@apply, currentDiagnostics, playerSettings)
                            loadExoChapters()
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        startupTrace?.mark(MovieStartupStep.ERROR, error.errorCode)
                        if (!afrPreflightGate.isCurrent(afrPreflightToken)) return
                        if (streamFallbackSession != null &&
                            (_exoPlayer !== this@apply || streamFallbackJob?.isActive == true)) return
                        if (isReleasingPlayer && error.errorCode == PlaybackException.ERROR_CODE_TIMEOUT) return
                        cancelFirstFrameWatchdog()
                        val detailedError = if (isStalker) "Stalker playback failed (${error.errorCodeName}). Retry playback to refresh the stream link."
                            else error.toDisplayMessage(context)
                        val userFacingError = error.toUserFacingMessage(context, detailedError)
                        val audioDrmFailure = error.isAudioDrmFailure() &&
                            !isAudioDisabledForCurrentPlayback
                        if (returnToFeatureAfterExtraFailure(detailedError)) return
                        val usenetResponse = error.findInvalidResponseCodeException()
                        val permanentUsenetFailure = com.nuvio.tv.core.player.isPermanentUsenetHttpFailure(
                            com.nuvio.tv.core.usenet.UsenetSidecar.isSessionUrl(currentStreamUrl),
                            usenetResponse?.responseCode,
                            usenetResponse?.headerFields.orEmpty()
                        )
                        cancelStableProgressReset()
                        if (permanentUsenetFailure) {
                            val kind = usenetResponse?.headerFields.orEmpty().entries
                                .firstOrNull { it.key.equals("X-Usenet-Failure", ignoreCase = true) }?.value?.firstOrNull()
                            streamFallbackSession?.current?.let {
                                com.nuvio.tv.core.usenet.UnplayableReleases.get(context).record(it, kind)
                                if (kind in com.nuvio.tv.core.usenet.UnplayableReleases.KINDS) {
                                    com.nuvio.tv.core.usenet.UsenetSourceStats.get(context).unavailable(it.nzbUrl)
                                }
                            }
                        }
                        if (permanentUsenetFailure && tryNextStream(detailedError)) return

                        if (Vc1VideoFormatHeuristics.isVc1PlaybackFailure(
                                error = error,
                                currentVideoTrackIsLikelyVc1 = currentVideoTrackIsLikelyVc1,
                                currentStreamName = _uiState.value.currentStreamName ?: streamName ?: currentFilename
                            )
                        ) {
                            handleVc1PlaybackFailure(errorMessage = detailedError)
                            return
                        }

                        // If the codec crashed while the app is in the background (e.g. another
                        // app reclaimed the hardware decoder), don't run the retry chain. Each
                        // retry just re-acquires a decoder the foreground app immediately reclaims
                        // again, burning the retry budget and landing on an unrecoverable
                        // ERROR_CODE_DECODING_FAILED by the time the user returns. Save the
                        // position, free the decoder, and rebuild paused on resume instead.
                        if (isInBackground && isRetryablePlaybackError(error)) {
                            backgroundCrashSavedPositionMs = currentPosition.takeIf { it > 0L } ?: 0L
                            pendingBackgroundCrashRecovery = true
                            errorRetryJob?.cancel()
                            errorRetryJob = scope.launch {
                                releasePlayer(flushPlaybackState = false)
                            }
                            return
                        }

                        // Error handlers: DV codec failures, audio decoder issues, codec state errors.
                        if (error.isDolbyVisionDecoderFailure() && !isMapDv7ToHevcActiveForCurrentPlayback) {
                            // Manual Convert-to-DV8.1 mode 2 failed to decode: try
                            // libdovi mode 1 once before falling back to HDR10.
                            if (isManualDv81Mode2ActiveForCurrentPlayback &&
                                !dv7Mode1ForcedStreamUrls.contains(currentStreamUrl)
                            ) {
                                dv7Mode1ForcedStreamUrls.add(currentStreamUrl)
                                Log.i(
                                    PlayerRuntimeController.TAG,
                                    "DV7_MODE2_PLAYBACK_FALLBACK: mode 2 decode failed; " +
                                            "retrying stream at mode 1 host=${currentStreamUrl.safeHost()}"
                                )
                                retryCurrentStreamWithDv7Mode1Fallback(currentPosition)
                                return
                            }
                            if (!isStalker && isExperimentalDv7ToDv81ActiveForCurrentPlayback && !hasAttemptedDv7ToDv81ForCurrentPlayback) {
                                hasAttemptedDv7ToDv81ForCurrentPlayback = true
                                val probe = DoviBridge.probeRealtimeConversionSupport(currentStreamUrl)
                                dv7ToDv81LastProbeReasonForCurrentPlayback = probe.reason
                                dv7ToDv81BridgeVersionForCurrentPlayback = probe.bridgeVersion
                            }
                            dv7ToHevcForcedStreamUrls.add(currentStreamUrl)
                            retryCurrentStreamWithDolbyVisionFallback(currentPosition)
                            return
                        }

                        // DV conversion armed for this stream but the player hit a
                        // FAILED_RUNTIME_CHECK (8000): the converted bitstream trips a
                        // renderer/extractor assertion before the codec ever reports a
                        // decoding failure. That is a video-path failure, so take the same
                        // fallback ladder as a DV decoder failure instead of burning the
                        // audio fallbacks (safe-audio/audio-disabled) on it — they rebuild
                        // the player with the same broken conversion and fail identically.
                        if (error.errorCode == PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK &&
                            (isExperimentalDv7ToDv81ActiveForCurrentPlayback ||
                                isManualDv81Mode2ActiveForCurrentPlayback) &&
                            !isMapDv7ToHevcActiveForCurrentPlayback
                        ) {
                            if (isManualDv81Mode2ActiveForCurrentPlayback &&
                                !dv7Mode1ForcedStreamUrls.contains(currentStreamUrl)
                            ) {
                                dv7Mode1ForcedStreamUrls.add(currentStreamUrl)
                                Log.i(
                                    PlayerRuntimeController.TAG,
                                    "DV7_MODE2_RUNTIME_CHECK_FALLBACK: mode 2 hit FAILED_RUNTIME_CHECK; " +
                                            "retrying stream at mode 1 host=${currentStreamUrl.safeHost()}"
                                )
                                retryCurrentStreamWithDv7Mode1Fallback(currentPosition)
                                return
                            }
                            if (!isStalker && isExperimentalDv7ToDv81ActiveForCurrentPlayback &&
                                !hasAttemptedDv7ToDv81ForCurrentPlayback
                            ) {
                                hasAttemptedDv7ToDv81ForCurrentPlayback = true
                                val probe = DoviBridge.probeRealtimeConversionSupport(currentStreamUrl)
                                dv7ToDv81LastProbeReasonForCurrentPlayback = probe.reason
                                dv7ToDv81BridgeVersionForCurrentPlayback = probe.bridgeVersion
                            }
                            Log.i(
                                PlayerRuntimeController.TAG,
                                "DV_RUNTIME_CHECK_FALLBACK: FAILED_RUNTIME_CHECK with DV conversion active; " +
                                        "forcing HDR10 base layer for host=${currentStreamUrl.safeHost()}"
                            )
                            dv7ToHevcForcedStreamUrls.add(currentStreamUrl)
                            retryCurrentStreamWithDolbyVisionFallback(currentPosition)
                            return
                        }

                        if ((error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                             error.errorCode == PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK) &&
                            !autoSwitchInternalPlayerOnErrorEnabled) {
                            // Video decoder failures used to consume the safe-audio budget.
                            // Only run this ladder when the failing renderer looks like audio.
                            val failingMime = (error as? androidx.media3.exoplayer.ExoPlaybackException)
                                ?.rendererFormat?.sampleMimeType
                            val audioRendererFailed = failingMime == null ||
                                MimeTypes.isAudio(failingMime)
                            if (audioRendererFailed) {
                                if (tryNextAudioFallbackStep(currentPosition)) return
                            }
                        }

                        // AudioTrack init (5001) / write (5002): try a light PCM rebuild first,
                        // then the heavier safe-audio / disable-audio path below.
                        if (tryAudioTrackPcmFallback(error)) {
                            return
                        }

                        if (error.isAudioTrackFailure()) {
                            if (tryNextAudioFallbackStep(currentPosition)) return
                        }

                        if (error.isStuckPlayingNoProgress()) {
                            if (tryNextAudioFallbackStep(currentPosition)) return
                        }

                        val timeoutError = error.findCause<SocketTimeoutException>()
                        if (timeoutError != null && timeoutRecoveryAttempts < PlayerRuntimeController.MAX_TIMEOUT_RECOVERY_ATTEMPTS) {
                            retryCurrentStreamAfterTimeout(currentPosition)
                            return
                        }

                        if (error.isUnexpectedLoaderNullPointer() && !hasRetriedCurrentStreamAfterUnexpectedNpe) {
                            hasRetriedCurrentStreamAfterUnexpectedNpe = true
                            retryCurrentStreamAfterUnexpectedNpe(currentPosition)
                            return
                        }

                        if (error.isMediaPeriodHolderStateCrash() && !hasRetriedCurrentStreamAfterMediaPeriodHolderCrash) {
                            hasRetriedCurrentStreamAfterMediaPeriodHolderCrash = true
                            retryCurrentStreamAfterMediaPeriodHolderCrash(currentPosition)
                            return
                        }

                        val responseCode = (error.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode
                        if (responseCode == 416 && !hasRetriedCurrentStreamAfter416) {
                            retryCurrentStreamFromStartAfter416()
                            return
                        }

                        if (tryParsingErrorProbeFallback(
                            error = error,
                            detailedError = detailedError,
                            allowEngineFailover = allowEngineFailover,
                            savedPosition = currentPosition,
                            paused = userPausedManually
                        )) {
                            return
                        }

                        // A nuTube link YouTube refused, or a link that has likely expired, is fetched again first.
                        if (tryNuTubeStreamRefresh(error, userFacingError) || tryRefreshExpiredLinkAfterError(detailedError)) {
                            return
                        }
                        if (tryFallbackToNextSourceAfterError(detailedError)) {
                            return
                        }

                        // A failed hardware video decoder gets one software-decoder rebuild first.
                        if (trySoftwareVideoDecoderFallback(error)) {
                            return
                        }

                        // ── Main Engine Failover ──
                        if (!documentDownload && !isStalker && !audioDrmFailure && !permanentUsenetFailure && maybeAutoSwitchInternalPlayerOnStartupError(detailedError = detailedError, allowEngineFailover = allowEngineFailover)) {
                            return
                        }
                        if (attemptAutoRetry(error, detailedError)) {
                            return
                        }
                        if (tryServerFallback()) {
                            return
                        }
                        if (!audioDrmFailure && tryNextStream(detailedError)) return

                        if (rebufferStartedAtMs != 0L) {
                            val lastRebufferMs = (SystemClock.elapsedRealtime() - rebufferStartedAtMs).coerceAtLeast(0L)
                            rebufferTotalMs += lastRebufferMs
                            rebufferStartedAtMs = 0L
                            playbackAnalyticsDiagnostics.onRebufferEnded(this@apply, rebufferTotalMs, lastRebufferMs)
                        }

                        val errorDiagnostics = currentDiagnostics.copy(
                            rebufferCount = rebufferCount,
                            rebufferTotalMs = rebufferTotalMs,
                            result = "Error: $detailedError"
                        )
                        lastPlaybackDiagnosticsForReport = errorDiagnostics
                        lastPlaybackIssueError = PlaybackIssueErrorInput(
                            displayMessage = detailedError,
                            errorCode = error.errorCode,
                            errorCodeName = error.errorCodeName,
                            exceptionClass = error.javaClass.name,
                            causeClass = error.cause?.javaClass?.name,
                            causeMessage = if (isStalker) null else error.cause?.message,
                            httpStatus = error.findInvalidResponseCodeException()?.responseCode
                        )
                        scope.launch {
                            runCatching {
                                playerSettingsDataStore.setLastPlaybackDiagnostics(errorDiagnostics)
                            }
                        }

                        // Fatal error: stop any next-episode auto-play that may have been
                        // armed by a short placeholder ENDED or residual post-play state.
                        cancelNextEpisodeAutoPlayOnFatalError()
                        val canSwitchToMpvOnFatal = !isStalker && !clearKeysNeedExoPlayer &&
                            currentInternalPlayerEngine != InternalPlayerEngine.MVP_PLAYER &&
                            (error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                             error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                             error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
                             error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ||
                             error.errorCode == PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED ||
                             error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                             error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED)
                        val audioHint = context.getString(R.string.player_audio_unavailable_hint)
                        _uiState.update {
                            it.copy(
                                error = nuTubeErrorMessage(if (audioDrmFailure) "$userFacingError\n\n$audioHint" else userFacingError),
                                canPlayWithoutAudio = audioDrmFailure,
                                showSwitchToMpvErrorAction = canSwitchToMpvOnFatal,
                                showLoadingOverlay = false,
                                showPauseOverlay = false,
                                loadingIssueReportVisible = false,
                                loadingIssueElapsedMs = 0L,
                                playbackEnded = false,
                                postPlayMode = null
                            )
                        }
                    }
                })

                addAnalyticsListener(object : AnalyticsListener {
                    override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
                        playbackAnalyticsDiagnostics.onPlaybackStateChanged(eventTime, state)
                    }

                    override fun onPlayWhenReadyChanged(
                        eventTime: AnalyticsListener.EventTime,
                        playWhenReady: Boolean,
                        reason: Int
                    ) {
                        playbackAnalyticsDiagnostics.onPlayWhenReadyChanged(eventTime, playWhenReady, reason)
                    }

                    override fun onIsPlayingChanged(eventTime: AnalyticsListener.EventTime, isPlaying: Boolean) {
                        playbackAnalyticsDiagnostics.onIsPlayingChanged(eventTime, isPlaying)
                    }

                    override fun onIsLoadingChanged(eventTime: AnalyticsListener.EventTime, isLoading: Boolean) {
                        playbackAnalyticsDiagnostics.onIsLoadingChanged(eventTime, isLoading)
                    }

                    override fun onPlaybackParametersChanged(
                        eventTime: AnalyticsListener.EventTime,
                        playbackParameters: PlaybackParameters
                    ) {
                        playbackAnalyticsDiagnostics.onPlaybackParametersChanged(eventTime, playbackParameters)
                    }

                    override fun onRenderedFirstFrame(
                        eventTime: AnalyticsListener.EventTime,
                        output: Any,
                        renderTimeMs: Long
                    ) {
                        playbackAnalyticsDiagnostics.onRenderedFirstFrame(eventTime)
                    }

                    override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: PlaybackException) {
                        playbackAnalyticsDiagnostics.onPlayerError(eventTime, error)
                    }

                    override fun onVideoDecoderInitialized(
                        eventTime: AnalyticsListener.EventTime,
                        decoderName: String,
                        initializedTimestampMs: Long,
                        initializationDurationMs: Long
                    ) {
                        startupTrace?.mark(MovieStartupStep.DECODER_READY)
                        currentVideoDecoderName = decoderName
                        currentDiagnostics = currentDiagnostics.copy(dv81DecoderName = decoderName)
                        playbackAnalyticsDiagnostics.onVideoDecoderInitialized(
                            eventTime = eventTime,
                            decoderName = decoderName,
                            initializationDurationMs = initializationDurationMs
                        )
                        Log.i(
                            PlayerRuntimeController.TAG,
                            "VIDEO_DECODER: name=$decoderName " +
                                "software=${isSoftwareVideoDecoderName(decoderName, softwareOnlyDecoderNames)} " +
                                "initMs=$initializationDurationMs host=${currentStreamUrl.safeHost()}"
                        )
                    }

                    override fun onVideoDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) {
                        if (currentVideoDecoderName == decoderName) {
                            currentVideoDecoderName = null
                        }
                        playbackAnalyticsDiagnostics.onVideoDecoderReleased(eventTime, decoderName)
                    }

                    override fun onVideoInputFormatChanged(
                        eventTime: AnalyticsListener.EventTime,
                        format: Format,
                        decoderReuseEvaluation: DecoderReuseEvaluation?
                    ) {
                        startupTrace?.mark(MovieStartupStep.VIDEO_FORMAT)
                        playbackAnalyticsDiagnostics.onVideoInputFormatChanged(
                            eventTime = eventTime,
                            format = format,
                            reuseEvaluation = decoderReuseEvaluation
                        )
                        onVideoInputFormatForHdr(format)
                    }

                    override fun onVideoSizeChanged(eventTime: AnalyticsListener.EventTime, videoSize: androidx.media3.common.VideoSize) {
                        playbackAnalyticsDiagnostics.onVideoSizeChanged(eventTime, videoSize)
                    }

                    override fun onDroppedVideoFrames(
                        eventTime: AnalyticsListener.EventTime,
                        droppedFrames: Int,
                        elapsedMs: Long
                    ) {
                        playbackAnalyticsDiagnostics.onDroppedVideoFrames(eventTime, droppedFrames, elapsedMs)
                    }

                    override fun onVideoFrameProcessingOffset(
                        eventTime: AnalyticsListener.EventTime,
                        totalProcessingOffsetUs: Long,
                        frameCount: Int
                    ) {
                        playbackAnalyticsDiagnostics.onVideoFrameProcessingOffset(
                            eventTime = eventTime,
                            totalProcessingOffsetUs = totalProcessingOffsetUs,
                            frameCount = frameCount
                        )
                    }

                    override fun onVideoDisabled(eventTime: AnalyticsListener.EventTime, decoderCounters: DecoderCounters) {
                        playbackAnalyticsDiagnostics.onVideoDisabled(eventTime, decoderCounters)
                    }

                    override fun onAudioDecoderInitialized(
                        eventTime: AnalyticsListener.EventTime,
                        decoderName: String,
                        initializedTimestampMs: Long,
                        initializationDurationMs: Long
                    ) {
                        playbackAnalyticsDiagnostics.onAudioDecoderInitialized(
                            eventTime = eventTime,
                            decoderName = decoderName,
                            initializationDurationMs = initializationDurationMs
                        )
                    }

                    override fun onAudioDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) {
                        playbackAnalyticsDiagnostics.onAudioDecoderReleased(eventTime, decoderName)
                    }

                    override fun onAudioInputFormatChanged(
                        eventTime: AnalyticsListener.EventTime,
                        format: Format,
                        decoderReuseEvaluation: DecoderReuseEvaluation?
                    ) {
                        playbackAnalyticsDiagnostics.onAudioInputFormatChanged(
                            eventTime = eventTime,
                            format = format,
                            reuseEvaluation = decoderReuseEvaluation
                        )
                    }

                    override fun onAudioUnderrun(
                        eventTime: AnalyticsListener.EventTime,
                        bufferSize: Int,
                        bufferSizeMs: Long,
                        elapsedSinceLastFeedMs: Long
                    ) {
                        playbackAnalyticsDiagnostics.onAudioUnderrun(
                            eventTime = eventTime,
                            bufferSize = bufferSize,
                            bufferSizeMs = bufferSizeMs,
                            elapsedSinceLastFeedMs = elapsedSinceLastFeedMs
                        )
                    }

                    override fun onBandwidthEstimate(
                        eventTime: AnalyticsListener.EventTime,
                        totalLoadTimeMs: Int,
                        totalBytesLoaded: Long,
                        bitrateEstimate: Long
                    ) {
                        playbackAnalyticsDiagnostics.onBandwidthEstimate(
                            eventTime = eventTime,
                            totalLoadTimeMs = totalLoadTimeMs,
                            totalBytesLoaded = totalBytesLoaded,
                            bitrateEstimate = bitrateEstimate
                        )
                    }

                    override fun onLoadStarted(
                        eventTime: AnalyticsListener.EventTime,
                        loadEventInfo: LoadEventInfo,
                        mediaLoadData: MediaLoadData
                    ) {
                        if (mediaLoadData.isStartupMediaLoad()) {
                            startupTrace?.mark(MovieStartupStep.LOAD_STARTED)
                        }
                        playbackAnalyticsDiagnostics.onLoadStarted(eventTime, loadEventInfo, mediaLoadData)
                    }

                    override fun onLoadCompleted(
                        eventTime: AnalyticsListener.EventTime,
                        loadEventInfo: LoadEventInfo,
                        mediaLoadData: MediaLoadData
                    ) {
                        if (mediaLoadData.isStartupMediaLoad()) {
                            startupTrace?.mark(MovieStartupStep.LOAD_COMPLETED)
                        }
                        playbackAnalyticsDiagnostics.onLoadCompleted(eventTime, loadEventInfo, mediaLoadData)
                    }

                    override fun onLoadCanceled(
                        eventTime: AnalyticsListener.EventTime,
                        loadEventInfo: LoadEventInfo,
                        mediaLoadData: MediaLoadData
                    ) {
                        playbackAnalyticsDiagnostics.onLoadCanceled(eventTime, loadEventInfo, mediaLoadData)
                    }

                    override fun onLoadError(
                        eventTime: AnalyticsListener.EventTime,
                        loadEventInfo: LoadEventInfo,
                        mediaLoadData: MediaLoadData,
                        error: java.io.IOException,
                        wasCanceled: Boolean
                    ) {
                        if (mediaLoadData.isStartupMediaLoad()) {
                            startupTrace?.mark(MovieStartupStep.LOAD_ERROR, error.findHttpStatus())
                        }
                        playbackAnalyticsDiagnostics.onLoadError(
                            eventTime = eventTime,
                            loadEventInfo = loadEventInfo,
                            mediaLoadData = mediaLoadData,
                            error = error,
                            wasCanceled = wasCanceled
                        )
                    }
                })
            }
            if (!startupSubtitlePreparation.fetchCompleted) {
                fetchAddonSubtitles()
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            if (!afrPreflightGate.isCurrent(afrPreflightToken)) return@launch
            startupTrace?.mark(MovieStartupStep.ERROR, (e as? PlaybackException)?.errorCode)
            if (returnToFeatureAfterExtraFailure(e.message ?: e.javaClass.simpleName)) {
                return@launch
            }
            if (
                !isStalker && maybeAutoSwitchInternalPlayerOnStartupError(
                    detailedError = e.message ?: context.getString(com.nuvio.tv.R.string.player_error_initialize_failed),
                    allowEngineFailover = allowEngineFailover
                )
            ) {
                return@launch
            }
            val displayError = if (isStalker) "Stalker playback could not start. Use the internal ExoPlayer and check the source and VPN settings."
                else e.toDisplayMessage(context, context.getString(com.nuvio.tv.R.string.player_error_initialize_failed))
            if (tryNextStream(displayError)) return@launch
            val diagnostics = LastPlaybackDiagnostics(
                timestampMs = System.currentTimeMillis(),
                host = currentStreamUrl.safeHost(),
                result = "Error: $displayError"
            )
            lastPlaybackDiagnosticsForReport = diagnostics
            lastPlaybackIssueError = PlaybackIssueErrorInput(
                displayMessage = displayError,
                errorCode = null,
                errorCodeName = null,
                exceptionClass = e.javaClass.name,
                causeClass = e.cause?.javaClass?.name,
                causeMessage = if (isStalker) null else e.cause?.message ?: e.message,
                httpStatus = null
            )
            scope.launch {
                runCatching { playerSettingsDataStore.setLastPlaybackDiagnostics(diagnostics) }
            }
            _uiState.update {
                it.copy(
                    error = displayError,
                    showLoadingOverlay = false,
                    loadingIssueReportVisible = false,
                    loadingIssueElapsedMs = 0L
                )
            }
        }
    }.invokeOnCompletion { failure ->
        if (movieStartupAttempt === startupTrace &&
            (failure != null || !afrPreflightGate.isCurrent(afrPreflightToken))
        ) startupTrace?.retire()
    }
}

internal suspend fun PlayerRuntimeController.resolveAutoInternalPlayerEngine(): InternalPlayerEngine {
    val streamMetadataText = buildString {
        currentFilename?.let { appendLine(it) }
        streamName?.let { appendLine(it) }
        currentStreamDescription?.let { appendLine(it) }
        append(title)
    }
    val isHdrOrDv = Regex("""(?i)\b(hdr|hdr10\+?|dv|dolby\s*vision)\b""").containsMatchIn(streamMetadataText)

    return if (isHdrOrDv) {
        InternalPlayerEngine.EXOPLAYER
    } else {
        val hasAnimeId = currentVideoId?.startsWith("kitsu:") == true ||
                currentVideoId?.startsWith("mal:") == true ||
                currentVideoId?.startsWith("anilist:") == true

        if (hasAnimeId) return InternalPlayerEngine.MVP_PLAYER

        metaFetchJob?.let { job ->
            withTimeoutOrNull(3000L) { job.join() }
        }

        val hasAnimeGenre = metaGenres.any { it.equals("anime", ignoreCase = true) }
        val isAnimationFromJapan = (metaGenres.any { it.equals("animation", ignoreCase = true) } &&
                metaCountry?.contains("Japan", ignoreCase = true) == true)

        val isAnime = hasAnimeGenre || isAnimationFromJapan

        if (isAnime) InternalPlayerEngine.MVP_PLAYER else InternalPlayerEngine.EXOPLAYER
    }
}

internal fun PlayerRuntimeController.resolvePlaybackAudioLanguages(settings: PlayerSettings): List<String> =
    resolvePreferredAudioLanguages(
        preferredAudioLanguage = settings.preferredAudioLanguage,
        secondaryPreferredAudioLanguage = settings.secondaryPreferredAudioLanguage,
        deviceLanguages = resolveDeviceAudioLanguages(),
        contentOriginalLanguage = contentLanguage,
        autoPlayAudioLanguage = autoPlayAudioLanguage
    )

private const val SEEK_SOURCE_SETTLE_MS = 800L

private fun PlaybackException.isAudioTrackFailure(): Boolean {
    val details = buildString {
        append(message ?: "")
        append(' ')
        append(cause?.message ?: "")
        append(' ')
        append(cause?.cause?.message ?: "")
    }
    return isAudioTrackFailure(errorCode, details)
}

private fun PlaybackException.isAudioDrmFailure(): Boolean {
    val failingMime = (this as? androidx.media3.exoplayer.ExoPlaybackException)
        ?.rendererFormat?.sampleMimeType
    val details = buildString {
        append(message ?: "")
        append(' ')
        append(cause?.message ?: "")
        append(' ')
        append(cause?.cause?.message ?: "")
    }
    return isAudioDrmFailure(errorCode, failingMime, details)
}
