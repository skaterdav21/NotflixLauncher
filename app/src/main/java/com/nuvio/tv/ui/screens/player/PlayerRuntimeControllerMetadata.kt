package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.R
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.data.local.AutoSkipSegmentType
import com.nuvio.tv.data.repository.SkipInterval
import com.nuvio.tv.data.repository.segmentCategory
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.resolveContentLanguage
import com.nuvio.tv.domain.model.normalizeLanguageCode
import com.nuvio.tv.data.local.AudioLanguageOption
import com.nuvio.tv.livetv.ondemand.VodHomeIds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.nuvio.tv.core.tmdb.fetchEpisodeEnrichment

internal fun PlayerRuntimeController.fetchMetaDetails(id: String?, type: String?) {
    if (id.isNullOrBlank() || type.isNullOrBlank()) return

    metaFetchJob = scope.launch {
        when (
            val result = metaRepository.getMetaFromAllAddons(type = type, id = id)
                .first { it !is NetworkResult.Loading }
        ) {
            is NetworkResult.Success -> {
                applyMetaDetails(result.data)
            }
            is NetworkResult.Error -> {
            }
            NetworkResult.Loading -> {
            }
        }
    }

    scope.launch {
        enrichDescriptionFromTmdb(id, type)
    }
}

internal fun PlayerRuntimeController.initializeCloudPlaybackSequence() {
    val playbackContext = cloudPlaybackContext ?: return
    metaVideos = playbackContext.asVideos()
    val currentFile = playbackContext.currentFile ?: return
    currentVideoId = playbackContext.videoId(currentFile)
    currentSeason = 1
    currentEpisode = playbackContext.currentIndex + 1
    currentEpisodeTitle = currentFile.name
    _uiState.update {
        it.copy(
            currentVideoId = currentVideoId,
            currentSeason = currentSeason,
            currentEpisode = currentEpisode,
            currentEpisodeTitle = currentEpisodeTitle
        )
    }
    recomputeNextEpisode(resetVisibility = false)
}

internal fun PlayerRuntimeController.applyMetaDetails(meta: Meta) {
    metaVideos = meta.videos
    metaGenres = meta.genres
    watchStatsActivity?.let { activity ->
        if (activity.genres != meta.genres) watchStatsActivity = activity.copy(genres = meta.genres)
    }
    metaCountry = meta.country
    // Fill in content language from meta if not provided via navigation args.
    if (contentLanguage == null) {
        contentLanguage = meta.resolveContentLanguage()
    }
    val description = resolveDescription(meta)

    recomputeNextEpisode(resetVisibility = false)
    _uiState.update { state ->
        state.copy(
            description = description ?: state.description,
            castMembers = if (meta.castMembers.isNotEmpty()) meta.castMembers else state.castMembers,
            isNextEpisodeMetadataResolved = true
        )
    }
}

internal fun PlayerRuntimeController.resolveDescription(meta: Meta): String? {
    val type = contentType
    if (type in listOf("series", "tv") && currentSeason != null && currentEpisode != null) {
        val episodeOverview = meta.videos.firstOrNull { video ->
            video.season == currentSeason && video.episode == currentEpisode
        }?.overview
        if (!episodeOverview.isNullOrBlank()) return episodeOverview
    }

    return meta.description
}

internal fun PlayerRuntimeController.updateEpisodeDescription() {
    val overview = metaVideos.firstOrNull { video ->
        video.season == currentSeason && video.episode == currentEpisode
    }?.overview

    // Always update description when switching episodes - clear stale description
    _uiState.update { it.copy(description = overview) }

    // Push episode metadata to the MediaSession so Google Home shows the new episode.
    updateMediaSessionMetadata()

    // Cloud library IDs belong to the provider, not TMDB.
    if (!contentType.equals("cloud", ignoreCase = true)) {
        scope.launch {
            enrichDescriptionFromTmdb(contentId, contentType)
        }
    }
}

private suspend fun PlayerRuntimeController.enrichDescriptionFromTmdb(id: String?, type: String?) {
    if (id.isNullOrBlank() || type.isNullOrBlank()) return
    val settings = tmdbSettingsDataStore.settings.first()
    if (!settings.enabled || !settings.useBasicInfo) return

    val tmdbId = runCatching { tmdbService.ensureTmdbId(id, type) }.getOrNull() ?: return
    val contentType = when (type.lowercase()) {
        "series", "tv" -> ContentType.SERIES
        else -> ContentType.MOVIE
    }
    val enrichment = runCatching {
        tmdbMetadataService.fetchEnrichment(
            tmdbId = tmdbId,
            contentType = contentType,
            language = settings.language
        )
    }.getOrNull() ?: return

    val isSeries = type.lowercase() in listOf("series", "tv")
    val season = currentSeason
    val episode = currentEpisode

    // For series, try to get episode-level overview and title from TMDB.
    val episodeEnrichment = if (isSeries && season != null && episode != null) {
        runCatching {
            tmdbMetadataService.fetchEpisodeEnrichment(
                tmdbId = tmdbId,
                seasonNumbers = listOf(season),
                language = settings.language
            )[season to episode]
        }.getOrNull()
    } else null

    val tmdbDescription = episodeEnrichment?.overview ?: enrichment.description
    if (settings.useBasicInfo && !tmdbDescription.isNullOrBlank()) {
        _uiState.update { it.copy(description = tmdbDescription) }
    }

    // Enrich title from TMDB (localized).
    if (settings.useBasicInfo) {
        val tmdbTitle = enrichment.localizedTitle
        if (!tmdbTitle.isNullOrBlank()) {
            _uiState.update { it.copy(title = tmdbTitle) }
        }
    }

    // Enrich logo from TMDB if artwork is enabled.
    if (settings.useArtwork) {
        val tmdbLogo = enrichment.logo
        if (!tmdbLogo.isNullOrBlank()) {
            _uiState.update { it.copy(logo = tmdbLogo) }
        }
    }

    // Also enrich episode title from TMDB if available.
    if (settings.useBasicInfo) {
        val tmdbEpisodeTitle = episodeEnrichment?.title
        if (!tmdbEpisodeTitle.isNullOrBlank()) {
            _uiState.update { it.copy(currentEpisodeTitle = tmdbEpisodeTitle) }
        }
    }

    // Enrich cast from TMDB if addon didn't provide any.
    if (settings.useBasicInfo && enrichment.castMembers.isNotEmpty()) {
        _uiState.update { state ->
            if (state.castMembers.isEmpty()) state.copy(castMembers = enrichment.castMembers)
            else state
        }
    }

    // Fill in content language from TMDB if still unknown, so "original
    // audio" can resolve correctly even when the addon meta lacks it.
    if (contentLanguage == null) {
        val tmdbLang = normalizeLanguageCode(enrichment.language)
        if (tmdbLang != null) {
            contentLanguage = tmdbLang
            val hasUserAudioSelection = persistedTrackPreference?.audio != null
            if (!hasUserAudioSelection) {
                val playerSettings = playerSettingsDataStore.playerSettings.first()
                if (autoPlayAudioLanguage == null &&
                    playerSettings.preferredAudioLanguage == AudioLanguageOption.ORIGINAL) {
                    val resolved = resolvePreferredAudioLanguages(
                        preferredAudioLanguage = playerSettings.preferredAudioLanguage,
                        secondaryPreferredAudioLanguage = playerSettings.secondaryPreferredAudioLanguage,
                        deviceLanguages = resolveDeviceAudioLanguages(),
                        contentOriginalLanguage = tmdbLang
                    )
                    if (resolved.isNotEmpty()) {
                        _exoPlayer?.let { player ->
                            player.trackSelectionParameters = player.trackSelectionParameters
                                .buildUpon()
                                .setPreferredAudioLanguages(*resolved.toTypedArray())
                                .build()
                        }
                        if (isUsingMpvEngine()) {
                            mpvPreferredAudioLanguages = resolved
                            mpvView?.applyAudioLanguagePreferences(resolved)
                        }
                    }
                }
            }
        }
    }

    // Refresh MediaSession metadata with TMDB-enriched title / artwork.
    updateMediaSessionMetadata()
}

internal fun PlayerRuntimeController.recomputeNextEpisode(resetVisibility: Boolean) {
    if (isInMix()) {
        recomputeMixNextEpisode(resetVisibility)
        return
    }
    val normalizedType = contentType?.lowercase()
    if (normalizedType !in listOf("series", "tv", "other", "cloud")) {
        nextEpisodeVideo = null
        clearNextEpisodeAndCancelPostPlay()
        return
    }

    if (normalizedType == "other" || normalizedType == "cloud") {
        val currentId = currentVideoId
        val idx = if (currentId != null) metaVideos.indexOfFirst { it.id == currentId } else -1
        val resolvedNext = if (idx >= 0 && idx < metaVideos.size - 1) metaVideos[idx + 1] else null
        nextEpisodeVideo = resolvedNext
        if (resolvedNext == null) {
            clearNextEpisodeAndCancelPostPlay()
            return
        }
        val nextInfo = NextEpisodeInfo(
            videoId = resolvedNext.id,
            season = resolvedNext.season ?: 1,
            episode = resolvedNext.episode ?: (idx + 2),
            title = resolvedNext.title,
            thumbnail = resolvedNext.thumbnail,
            overview = resolvedNext.overview,
            released = resolvedNext.released,
            hasAired = true,
            unairedMessage = null,
            isOtherType = normalizedType == "other" || normalizedType == "cloud"
        )
        applyRecomputedNextEpisode(nextInfo, resetVisibility)
        return
    }

    val season = currentSeason
    val episode = currentEpisode
    if (season == null || episode == null) {
        nextEpisodeVideo = null
        clearNextEpisodeAndCancelPostPlay()
        return
    }

    val shuffleState = playbackShuffleState ?: run {
        clearNextEpisodeAndCancelPostPlay()
        return
    }
    val resolvedNext = episodeShufflePlayback.nextEpisode(
        profileId, contentId.orEmpty(), metaVideos, season, episode, shuffleState
    )

    nextEpisodeVideo = resolvedNext
    if (resolvedNext == null) {
        clearNextEpisodeAndCancelPostPlay()
        return
    }

    val hasAired = PlayerNextEpisodeRules.hasEpisodeAired(resolvedNext.released)
    val nextInfo = NextEpisodeInfo(
        videoId = resolvedNext.id,
        season = resolvedNext.season ?: return,
        episode = resolvedNext.episode ?: return,
        title = resolvedNext.title,
        thumbnail = resolvedNext.thumbnail,
        overview = resolvedNext.overview,
        released = resolvedNext.released,
        hasAired = hasAired,
        available = resolvedNext.available,
        unairedMessage = if (hasAired) {
            null
        } else {
            context.getString(com.nuvio.tv.R.string.next_episode_not_aired_yet)
        }
    )
    applyRecomputedNextEpisode(nextInfo, resetVisibility)
}

internal fun PlayerRuntimeController.clearNextEpisodeAndCancelPostPlay() {
    val mode = _uiState.value.postPlayMode
    if (mode != null) {
        resetPostPlayOverlayState(clearEpisode = true)
        return
    }
    _uiState.update {
        it.copy(
            nextEpisode = null,
            postPlayDismissedForCurrentEpisode = false,
        )
    }
}

internal fun PlayerRuntimeController.applyRecomputedNextEpisode(
    nextInfo: NextEpisodeInfo,
    resetVisibility: Boolean,
) {
    val previousState = _uiState.value
    val previousNextEpisode = previousState.nextEpisode
    val previousMode = previousState.postPlayMode
    if (previousMode is PostPlayMode.StillWatching &&
        previousNextEpisode != null &&
        previousNextEpisode.videoId != nextInfo.videoId
    ) {
        resetPostPlayOverlayState(clearEpisode = true)
        return
    }
    _uiState.update { state ->
        val sameEpisode = state.nextEpisode?.videoId == nextInfo.videoId
        val shouldResetVisibility = resetVisibility || !sameEpisode
        val updatedMode = if (shouldResetVisibility) {
            null
        } else {
            state.postPlayMode?.copyWithNextEpisode(nextInfo)
        }
        state.copy(
            nextEpisode = nextInfo,
            postPlayMode = updatedMode,
            postPlayDismissedForCurrentEpisode =
                if (shouldResetVisibility && !state.postPlayDismissedForCurrentEpisode) false
                else state.postPlayDismissedForCurrentEpisode,
        )
    }
}

internal fun PlayerRuntimeController.resetPostPlayOverlayState(clearEpisode: Boolean = false) {
    nextEpisodeAutoPlayJob?.cancel()
    nextEpisodeAutoPlayJob = null
    stillWatchingPromptJob?.cancel()
    stillWatchingPromptJob = null
    _uiState.update { state ->
        state.copy(
            nextEpisode = if (clearEpisode) null else state.nextEpisode,
            postPlayMode = null,
            postPlayDismissedForCurrentEpisode = false,
        )
    }
    if (clearEpisode) {
        nextEpisodeVideo = null
    }
}

private const val THROUGHPUT_SAMPLE_INTERVAL_MS = 10_000L
private var lastThroughputSampleMs = 0L

/** Records how fast this source is delivering data, while the picture is playing and not waiting on the network. */
private fun PlayerRuntimeController.sampleThroughput() {
    val meter = throughputMeter ?: return
    val state = _uiState.value
    if (!state.isPlaying || state.isBuffering) return
    val now = android.os.SystemClock.elapsedRealtime()
    if (now - lastThroughputSampleMs < THROUGHPUT_SAMPLE_INTERVAL_MS) return
    lastThroughputSampleMs = now
    val bps = meter.bitrateEstimate
    if (bps <= 0L) return
    com.nuvio.tv.core.player.StreamThroughputStore.record(currentAddonName, bps / 1_000_000.0)
}

internal fun PlayerRuntimeController.evaluatePostPlayOverlayVisibility(positionMs: Long, durationMs: Long) {
    if (_playbackTimeline.value.isLive) return
    // A link far shorter than its title is a placeholder: it's marked so Best quality skips it next time,
    // and the card offers the next best source. A nuTube video is as long as it is.
    if (nuTubeVideoId() == null && com.nuvio.tv.core.player.PlaybackLinkCheck.onDuration(durationMs)) showDeadLinkCard()
    sampleThroughput()
    if (!hasRenderedFirstFrame) return
    // Short debrid/error clips must never arm next-episode auto-play (see #2819).
    // Prefer the largest known duration; the per-poll value can drop transiently.
    val effectiveDurationEarly = maxOf(durationMs, lastKnownDuration)
    if (isShortPlaceholderDuration(effectiveDurationEarly)) return
    // Credits from IntroDB / AniSkip, else chapters (named or trailing generic), else subtitle dialogue tail.
    val chapterIntervals = PlayerChapters.withChapterCredits(skipIntervals, _uiState.value.chapters, effectiveDurationEarly)
    if (chapterIntervals.none { it.type in PlayerNextEpisodeRules.OUTRO_SEGMENT_TYPES }) {
        val activeSubUrl = _uiState.value.selectedAddonSubtitle?.url?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }
        if (activeSubUrl != null && activeSubUrl != subtitleCreditsCheckedUrl) {
            subtitleCreditsCheckedUrl = activeSubUrl
            subtitleCreditsLastDialogueEndMs = null
            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                val endMs = runCatching {
                    val conn = (java.net.URL(activeSubUrl).openConnection() as java.net.HttpURLConnection).apply {
                        connectTimeout = 4_000
                        readTimeout = 4_000
                        setRequestProperty("Accept", "text/plain, text/vtt, */*")
                    }
                    try {
                        if (conn.responseCode in 200..299) {
                            val bytes = conn.inputStream.use { input ->
                                val buf = java.io.ByteArrayOutputStream()
                                val chunk = ByteArray(8192)
                                var total = 0
                                while (total < 512 * 1024) {
                                    val n = input.read(chunk)
                                    if (n <= 0) break
                                    buf.write(chunk, 0, n)
                                    total += n
                                }
                                buf.toByteArray()
                            }
                            NotflixCreditsDetector.extractLastDialogueEndMs(String(bytes, Charsets.UTF_8))
                        } else null
                    } finally {
                        conn.disconnect()
                    }
                }.getOrNull()
                if (subtitleCreditsCheckedUrl == activeSubUrl) {
                    subtitleCreditsLastDialogueEndMs = endMs
                }
            }
        }
    }
    val nextEpisodeIntervals = NotflixCreditsDetector.withSubtitleCredits(
        intervals = chapterIntervals,
        lastDialogueEndMs = subtitleCreditsLastDialogueEndMs,
        durationMs = effectiveDurationEarly
    )
    // Act only after this stream has reported a position away from its end.
    if (!endDetectionArmed) {
        if (!PlayerNextEpisodeRules.isAwayFromEnd(
                positionMs = positionMs,
                durationMs = effectiveDurationEarly,
                skipIntervals = nextEpisodeIntervals,
                thresholdMode = nextEpisodeThresholdModeSetting,
                thresholdPercent = nextEpisodeThresholdPercentSetting,
                thresholdMinutesBeforeEnd = nextEpisodeThresholdMinutesBeforeEndSetting
            )
        ) return
        endDetectionArmed = true
    }
    if (!_uiState.value.error.isNullOrBlank()) return
    // The end of a disc extra is not the episode's.
    if (isPlayingDiscExtra()) return
    if (isInMix()) {
        evaluateMixNextCard(positionMs, effectiveDurationEarly)
        return
    }

    val state = _uiState.value
    if (state.nextEpisode == null || nextEpisodeVideo == null) {
        if (state.postPlayMode != null) {
            _uiState.update { it.copy(postPlayMode = null) }
        }
        return
    }
    if (state.postPlayMode != null || state.postPlayDismissedForCurrentEpisode) return

    val effectiveDuration = effectiveDurationEarly

    // Preload: start fetching sources for next episode before the button appears.
    if (preloadNextEpisodeSourcesSetting && !nextEpisodePreloadTriggered && state.nextEpisode != null) {
        // Two minutes ahead, so slow add-ons have answered and the Next button plays at once (promoter, 28-11).
        val preloadLeadMs = NEXT_EPISODE_PRELOAD_LEAD_MS
        val shouldPreloadByCard = PlayerNextEpisodeRules.shouldShowNextEpisodeCard(
            positionMs = positionMs + preloadLeadMs,
            durationMs = effectiveDuration,
            skipIntervals = nextEpisodeIntervals,
            thresholdMode = nextEpisodeThresholdModeSetting,
            thresholdPercent = nextEpisodeThresholdPercentSetting,
            thresholdMinutesBeforeEnd = nextEpisodeThresholdMinutesBeforeEndSetting
        )
        val shouldPreloadByEnd = effectiveDuration > 0L &&
            (effectiveDuration - positionMs) <= preloadLeadMs
        val postCreditsSkipStartMs = PlayerNextEpisodeRules.postCreditsSkipStartMs(
            skipIntervals = skipIntervals,
            durationMs = effectiveDuration
        )
        val shouldPreloadByPostCreditsSkip = postCreditsSkipStartMs != null &&
            positionMs + preloadLeadMs >= postCreditsSkipStartMs
        if (shouldPreloadByCard || shouldPreloadByEnd || shouldPreloadByPostCreditsSkip) {
            preloadNextEpisodeSources()
        }
    }

    val shouldShow = PlayerNextEpisodeRules.shouldShowNextEpisodeCard(
        positionMs = positionMs,
        durationMs = effectiveDuration,
        skipIntervals = nextEpisodeIntervals,
        thresholdMode = nextEpisodeThresholdModeSetting,
        thresholdPercent = nextEpisodeThresholdPercentSetting,
        thresholdMinutesBeforeEnd = nextEpisodeThresholdMinutesBeforeEndSetting
    )

    if (!shouldShow) return

    if (_uiState.value.postPlayDismissedForCurrentEpisode) return

    val shouldEnterStillWatching = shouldEnterStillWatchingPrompt(
        stillWatchingEnabled = stillWatchingEnabledSetting,
        autoPlayNextEpisodeEnabled = streamAutoPlayNextEpisodeEnabledSetting,
        nextEpisodeHasAired = state.nextEpisode.hasAired,
        consecutiveAutoPlayCount = consecutiveAutoPlayCount,
        threshold = stillWatchingEpisodeThresholdSetting,
    )

    if (shouldEnterStillWatching) {
        enterStillWatchingPromptMode()
    } else {
        val ne = state.nextEpisode
        val isUnplayable = !ne.hasAired ||
            (ne.released.isNullOrBlank() && ne.available == false)
        if (isUnplayable || state.sleepTimerEndOfEpisode) return

        _uiState.update {
            it.copy(postPlayMode = PostPlayMode.AutoPlay(nextEpisode = state.nextEpisode))
        }
        if (streamAutoPlayNextEpisodeEnabledSetting) {
            playNextEpisode()
        }
    }
}

internal fun PlayerRuntimeController.showStreamSourceIndicator(stream: Stream) {
    val chosenSource = (stream.name?.takeIf { it.isNotBlank() } ?: stream.addonName).trim()
    if (chosenSource.isBlank()) return

    hideStreamSourceIndicatorJob?.cancel()
    _uiState.update {
        it.copy(
            showStreamSourceIndicator = true,
            streamSourceIndicatorText = "Source: $chosenSource"
        )
    }
    hideStreamSourceIndicatorJob = scope.launch {
        delay(2200)
        _uiState.update { it.copy(showStreamSourceIndicator = false) }
    }
}

internal fun PlayerRuntimeController.updateActiveSkipInterval(positionMs: Long) {
    if (skipIntervals.isEmpty()) {
        if (_uiState.value.activeSkipInterval != null) {
            _uiState.update { it.copy(activeSkipInterval = null, skipIntervalDismissed = false) }
        }
        return
    }

    // Don't evaluate skip intervals until player settings are loaded from DataStore.
    // Without this, autoSkipSegmentTypes is empty on first iterations, causing the
    // skip button to appear instead of auto-skipping.
    if (!playerSettingsInitialized) return

    val active = nextActiveSkipInterval(skipIntervals, positionMs)
    val currentActive = _uiState.value.activeSkipInterval

    if (active != null) {
        val targetsPostCredits = active.followingPostCreditsScene(skipIntervals, currentPlaybackDurationMs()) != null
        if (currentActive != active || targetsPostCredits != _uiState.value.activeSkipTargetsPostCredits) {
            val keepDismissed = currentActive != null &&
                segmentCategory(currentActive.type) == segmentCategory(active.type)
            lastActiveSkipType = active.type
            _uiState.update { it.copy(
                activeSkipInterval = active,
                activeSkipTargetsPostCredits = targetsPostCredits,
                skipIntervalDismissed = if (keepDismissed) it.skipIntervalDismissed else false
            ) }
        }
        val segmentType = AutoSkipSegmentType.fromSkipIntervalType(active.type)
        val activeKey = active.autoSkipKey()
        if (
            segmentType != null &&
            segmentType in autoSkipSegmentTypes &&
            activeKey !in autoSkippedIntervalKeys &&
            !isPartyControlLocked
        ) {
            autoSkippedIntervalKeys.add(activeKey)
            skipInterval(active)
        }
    } else if (currentActive != null) {
        // When the same segment type exists just ahead (within 2s), swap to keep the button
        // visible during the brief gap when chapters replace an API interval with a slightly
        // later start time. The 2s tolerance covers the typical 1s "Scene 1" -> "Recap" gap.
        val positionSec = positionMs / 1000.0
        val replacement = skipIntervals.firstOrNull {
            segmentCategory(it.type) == segmentCategory(currentActive.type) &&
                positionSec < it.startTime &&
                it.startTime - positionSec <= 2.0
        }
        if (replacement != null) {
            val targetsPostCredits = replacement.followingPostCreditsScene(skipIntervals, currentPlaybackDurationMs()) != null
            _uiState.update { it.copy(
                activeSkipInterval = replacement,
                activeSkipTargetsPostCredits = targetsPostCredits
            ) }
        } else {
            _uiState.update { it.copy(activeSkipInterval = null, skipIntervalDismissed = false) }
        }
    }
}

private fun SkipInterval.autoSkipKey(): String =
    "$provider:$type:$startTime:$endTime"

private const val NEXT_EPISODE_PRELOAD_LEAD_MS = 120_000L

internal fun PlayerRuntimeController.tryShowParentalGuide() {
    val state = _uiState.value
    if (!state.isPlaying || state.playbackEnded) return
    if (isUsingMpvEngine() && (!hasRenderedFirstFrame || state.isBuffering)) return
    if (!state.parentalGuideHasShown && state.parentalWarnings.isNotEmpty() && !playbackStartedForParentalGuide) {
        playbackStartedForParentalGuide = true
        _uiState.update { it.copy(showParentalGuide = true, parentalGuideHasShown = true) }
    }
}

internal fun PlayerRuntimeController.fetchParentalGuide(id: String?, type: String?, season: Int?, episode: Int?) {
    if (!parentalGuideEnabled) return
    if (id.isNullOrBlank()) return

    val knownImdbId = id.split(":").firstOrNull()?.takeIf { it.startsWith("tt") }
        ?: type?.let { metaRepository.getCachedMeta(it, id)?.imdbId }?.takeIf { it.startsWith("tt") }
    // Title the age rating belongs to: the series, not the episode.
    val parts = id.split(":")
    val baseId = if (parts.firstOrNull() == "tmdb" && parts.size > 1) "tmdb:${parts[1]}" else parts.first()
    val isSeries = type.equals("series", ignoreCase = true) || type.equals("tv", ignoreCase = true)

    scope.launch {
        // Titles that only carry a TMDB id still get IMDb's guide through TMDB's id mapping.
        val imdbId = knownImdbId ?: parts.getOrNull(1)?.toIntOrNull()?.takeIf { parts.first() == "tmdb" }?.let { tmdbId ->
            runCatching { tmdbService.tmdbToImdb(tmdbId, if (isSeries) "tv" else "movie") }
                .onFailure { if (it is CancellationException) throw it }.getOrNull()
        }?.takeIf { it.startsWith("tt") }
        val guide = imdbId?.let { parentalGuideRepository.getParentalGuide(it) }
            ?.takeIf { listOfNotNull(it.nudity, it.violence, it.profanity, it.alcohol, it.frightening).isNotEmpty() }
        if (guide == null) {
            // No IMDb guide: show the age rating instead, so there is almost always something.
            val level = parentalGuideRepository.ageLevel(if (isSeries) "series" else "movie", baseId) ?: return@launch
            val levelLabel = context.getString(when (level) {
                com.nuvio.tv.core.profile.AgeLevel.TP -> R.string.profile_age_limit_tp
                com.nuvio.tv.core.profile.AgeLevel.A7 -> R.string.profile_age_limit_7
                com.nuvio.tv.core.profile.AgeLevel.A12 -> R.string.profile_age_limit_12
                com.nuvio.tv.core.profile.AgeLevel.A16 -> R.string.profile_age_limit_16
                com.nuvio.tv.core.profile.AgeLevel.A18 -> R.string.profile_age_limit_18
                com.nuvio.tv.core.profile.AgeLevel.X -> R.string.profile_age_limit_x
            })
            _uiState.update {
                it.copy(
                    parentalWarnings = listOf(ParentalWarning(context.getString(R.string.parental_age_rating), levelLabel)),
                    showParentalGuide = false,
                    parentalGuideHasShown = false
                )
            }
            if (_uiState.value.isPlaying) tryShowParentalGuide()
            return@launch
        }

        val labels = mapOf(
            "nudity" to context.getString(R.string.parental_nudity),
            "violence" to context.getString(R.string.parental_violence),
            "profanity" to context.getString(R.string.parental_profanity),
            "alcohol" to context.getString(R.string.parental_alcohol),
            "frightening" to context.getString(R.string.parental_frightening)
        )
        val severityOrder = mapOf(
            "severe" to 0, "moderate" to 1, "mild" to 2
        )

        val entries = listOfNotNull(
            guide.nudity?.let { "nudity" to it },
            guide.violence?.let { "violence" to it },
            guide.profanity?.let { "profanity" to it },
            guide.alcohol?.let { "alcohol" to it },
            guide.frightening?.let { "frightening" to it }
        )

        val warnings = entries
            .sortedBy { severityOrder[it.second.lowercase()] ?: 3 }
            .map {
                val localizedSeverity = when (it.second.lowercase()) {
                    "severe" -> context.getString(R.string.parental_severity_severe)
                    "moderate" -> context.getString(R.string.parental_severity_moderate)
                    "mild" -> context.getString(R.string.parental_severity_mild)
                    else -> it.second
                }
                ParentalWarning(label = labels[it.first] ?: it.first, severity = localizedSeverity)
            }
            .take(5)

        _uiState.update {
            it.copy(
                parentalWarnings = warnings,
                showParentalGuide = false,
                parentalGuideHasShown = false
            )
        }

        if (_uiState.value.isPlaying) {
            tryShowParentalGuide()
        }
    }
}
