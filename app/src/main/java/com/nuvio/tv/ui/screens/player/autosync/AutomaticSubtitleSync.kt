package com.nuvio.tv.ui.screens.player.autosync

import android.os.SystemClock
import androidx.media3.common.C
import com.nuvio.tv.ui.screens.player.BdavAutoSyncSources
import com.nuvio.tv.core.player.SubtitleEpisode
import com.nuvio.tv.ui.screens.player.SubtitleSyncCue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Android-only AutoSync V2.
 *
 * V2 first performs a cheap fixed-scale delay-only check. If one constant offset
 * is strong and stable across the movie, it validates that hypothesis structurally
 * and applies one uniform shift. Otherwise it discovers the whole-film affine
 * transform and runs cue/group DP retiming.
 */
internal object AutomaticSubtitleSync {
    internal val autoSyncDispatcher = Dispatchers.Default.limitedParallelism(2)

    internal const val MIN_SELECTED_CUES = 1
    private const val MAX_PARALLEL_ALTERNATIVE_DOWNLOADS = 6
    private const val MAX_PARALLEL_ALTERNATIVE_PARSES = 2
    private const val MAX_PARALLEL_ALTERNATIVE_MATCHES = 2
    internal const val EXCEPTIONAL_MATCH_QUALITY = 0.95
    internal const val EXCEPTIONAL_MATCH_TARGET_COVERAGE = 0.99
    internal const val EXCEPTIONAL_MATCH_REFERENCE_COVERAGE = 0.97
    internal const val EXCEPTIONAL_MATCH_SIMPLE_RATIO = 0.98
    private const val REFERENCE_SEARCH_CHECKPOINT = 2
    internal const val STRONG_CHECKPOINT_QUALITY = 0.92
    internal const val STRONG_CHECKPOINT_TARGET_COVERAGE = 0.98
    internal const val STRONG_CHECKPOINT_REFERENCE_COVERAGE = 0.90
    internal const val PASSIVE_CHECKPOINT_QUALITY = 0.88
    internal const val PASSIVE_CHECKPOINT_TARGET_COVERAGE = 0.96
    internal const val PASSIVE_CHECKPOINT_REFERENCE_COVERAGE = 0.85
    internal const val ASYMMETRIC_CHECKPOINT_QUALITY = 0.94
    internal const val ASYMMETRIC_CHECKPOINT_TARGET_COVERAGE = 0.995
    internal const val ASYMMETRIC_CHECKPOINT_REFERENCE_COVERAGE = 0.84
    internal const val ASYMMETRIC_CHECKPOINT_SIMPLE_RATIO = 0.97
    internal const val ASYMMETRIC_CHECKPOINT_MAX_GROUP_COST = 0.20
    internal const val ASYMMETRIC_CHECKPOINT_MIN_REFERENCE_RATIO = 1.15
    internal const val ASYMMETRIC_CHECKPOINT_MAX_TARGET_SKIP_RUN = 2

    // Scheduling-only reference pre-ranker. It never accepts/rejects a match.
    internal const val CHEAP_REFERENCE_SAMPLE_CUES = 24
    internal const val CHEAP_TARGET_SAMPLE_CUES = 32
    internal const val CHEAP_REFERENCE_OFFSET_CANDIDATES = 4
    internal const val CHEAP_REFERENCE_MATCH_TOLERANCE_MS = 1_800L
    private const val MAX_UNMATCHED_PREFLIGHT_REFERENCES = 4
    internal val cueWhitespaceRegex = Regex("\\s+")

    private const val FALLBACK_CANDIDATE_POLL_MS = 250L
    private const val FALLBACK_CANDIDATE_WAIT_MS = 10_000L

    internal const val MIN_FULL_DIALOGUE_CUES = 8
    internal const val MIN_FULL_DIALOGUE_CLASSIFICATION_SPAN_MS = 30_000L
    internal const val MIN_FULL_DIALOGUE_DENSITY_PER_MINUTE = 2.0
    internal const val MIN_LOW_DENSITY_DIALOGUE_CUES = 20
    internal const val MIN_LOW_DENSITY_DENSITY_PER_MINUTE = 0.4
    internal const val MIN_FULL_DIALOGUE_TEXT_RATIO = 0.45
    internal const val MIN_INDEXED_REFERENCE_SPAN_MS = 45_000L

    internal const val LIVE_REFERENCE_WAIT_MS = 12_000L
    private const val SPARSE_LIVE_REFERENCE_WAIT_MS = 60_000L
    internal const val MIN_SPARSE_LIVE_REFERENCE_CUES = 8
    internal const val MIN_SPARSE_LIVE_REFERENCE_SPAN_MS = 30_000L
    internal const val LIVE_REFERENCE_POLL_MS = 500L
    internal const val MIN_LIVE_REFERENCE_CUES = 20
    internal const val MIN_LIVE_REFERENCE_SPAN_RATIO = 0.80

    internal const val HTTP_429_RETRY_DELAY_MS = 900L
    internal const val SUBTITLE_DOWNLOAD_TIMEOUT_MS = 15_000L
    internal const val MAX_SUBTITLE_RESPONSE_BYTES = 4 * 1024 * 1024
    private const val MAX_RESOLVED_CACHE_ENTRIES = 4
    private const val MAX_PARSED_SUBTITLE_CACHE_ENTRIES = 8

    internal val parsedSubtitleCacheLock = Any()
    internal val parsedSubtitleCache =
        object : LinkedHashMap<ParsedSubtitleCacheKey, CachedParsedSubtitle>(
            MAX_PARSED_SUBTITLE_CACHE_ENTRIES,
            0.75f,
            true,
        ) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<ParsedSubtitleCacheKey, CachedParsedSubtitle>?,
            ): Boolean = size > MAX_PARSED_SUBTITLE_CACHE_ENTRIES
        }

    /**
     * The last results AutoSync applied, by stream and subtitle. Checking only the selected
     * subtitle again on the same stream (the player rebuilt after the app was in the background,
     * or the viewer switched back to it) reuses the result instead of analysing again.
     */
    internal val resolvedCacheLock = Any()
    internal val resolvedCache =
        object : LinkedHashMap<ResolvedCacheKey, AutoSyncResolvedTimeline>(
            MAX_RESOLVED_CACHE_ENTRIES,
            0.75f,
            true,
        ) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<ResolvedCacheKey, AutoSyncResolvedTimeline>?,
            ): Boolean = size > MAX_RESOLVED_CACHE_ENTRIES
        }

    internal val preparedIndexedRefLock = Any()
    internal val preparedIndexedRefCache = ArrayList<PreparedIndexedRefEntry>(2)
    internal val preparedIndexedRefInFlight =
        ArrayList<Pair<IndexedEmbeddedTimeline, kotlinx.coroutines.CompletableDeferred<PreparedIndexedReferences>>>(2)

    internal class PreparedIndexedRefEntry(
        val timeline: IndexedEmbeddedTimeline,
        val prepared: PreparedIndexedReferences,
    )

    internal data class PreparedIndexedReferences(
        val referenceTracks: List<ReferenceTrack>,
        val forcedFallbackTracks: List<ReferenceTrack>,
        val activityCache: MutableMap<String, AutoSyncTimelineRetimer.PreparedActivity?>,
    )

    internal suspend fun warmIndexedReferences(indexedTimeline: IndexedEmbeddedTimeline) {
        if (indexedTimeline.tracks.isEmpty()) return
        prepareIndexedReferences(indexedTimeline)
    }

    suspend fun findTimelineRetime(
        sourceKey: String,
        selectedSubtitleUrl: String,
        selectedSubtitleHeaders: Map<String, String>,
        selectedSubtitleBodyDeferred: Deferred<String?>? = null,
        preferredLanguage: String?,
        alternativeSubtitles: List<AutoSyncSubtitleCandidate> = emptyList(),
        alternativeSubtitlesProvider: (() -> List<AutoSyncSubtitleCandidate>)? = null,
        onReferenceReady: () -> Unit = {},
        onNoSubtitleTracks: () -> Unit = {},
        onAnalysisOutcome: ((AutoSyncAnalysisOutcome) -> Unit)? = null,
        sourceHeaders: Map<String, String> = emptyMap(),
        episode: SubtitleEpisode? = null,
        /** False when the player does not feed [EmbeddedSubtitleCueStore] (mpv): indexed references only. */
        allowLiveReference: Boolean = true,
        alternativesLoading: () -> Boolean = { false },
        runId: Long = 0L,
        onProposal: ((AutoSyncProgressiveProposal) -> Unit)? = null,
        cacheOnReturn: Boolean = onProposal == null,
        clockMs: () -> Long = { SystemClock.elapsedRealtime() },
        sharedCandidateDeadlineMs: Long? = null,
        onDiagnostics: ((AutoSyncSearchDiagnostics) -> Unit)? = null,
    ): AutoSyncResolvedTimeline? {
        val selectedKey = AutoSyncSubtitleKey.of(selectedSubtitleUrl, selectedSubtitleHeaders)
        val singleSelectedMode = alternativeSubtitles.isEmpty() && alternativeSubtitlesProvider == null
        var nextProposalRevision = 0L

        val result = supervisorScope {
            val selectedSubtitleDeferred = async {
                val sharedBody = if (selectedSubtitleBodyDeferred != null) {
                    try {
                        selectedSubtitleBodyDeferred.await()
                    } catch (cancel: CancellationException) {
                        // If only the shared acquisition was cancelled, treat it as unavailable.
                        // If this matcher coroutine itself is cancelled, keep cancellation prompt.
                        currentCoroutineContext().ensureActive()
                        null
                    }
                } else {
                    null
                }

                if (selectedSubtitleBodyDeferred != null) {
                    sharedBody?.let { body ->
                        loadSelectedSubtitle(
                            url = selectedSubtitleUrl,
                            headers = selectedSubtitleHeaders,
                            rawBodyOverride = body,
                            episode = episode,
                        )
                    }
                } else {
                    loadSelectedSubtitle(
                        url = selectedSubtitleUrl,
                        headers = selectedSubtitleHeaders,
                        languageHint = preferredLanguage,
                        bypassParsedCache = singleSelectedMode,
                        episode = episode,
                    )
                }
            }

            // For single-selection checks, establish fresh content identity before consulting
            // the resolved cache so a mutated payload at the same URL never reuses stale timing.
            var preloadedSelected: LoadedSubtitle? = null
            var preloadedSelectedResolved = false
            if (singleSelectedMode) {
                val loadedSelected = selectedSubtitleDeferred.await()
                preloadedSelected = loadedSelected
                preloadedSelectedResolved = true
                if (loadedSelected != null) {
                    val digest = AutoSyncContentDigest.of(loadedSelected.rawBody, loadedSelected.cues)
                    val cacheKey = ResolvedCacheKey(sourceKey, selectedKey, digest)
                    val cached = synchronized(resolvedCacheLock) { resolvedCache[cacheKey] }
                    if (cached != null) {
                        val reusedResolved = cached.copy(
                            subtitleHeaders = selectedSubtitleHeaders,
                            subtitleBody = loadedSelected.rawBody ?: cached.subtitleBody,
                            reused = true,
                        )
                        onProposal?.invoke(
                            AutoSyncProgressiveProposal(
                                runId = runId,
                                revision = ++nextProposalRevision,
                                candidateKey = selectedKey,
                                subtitleUrl = reusedResolved.subtitleUrl,
                                subtitleHeaders = reusedResolved.subtitleHeaders,
                                subtitleLanguage = preferredLanguage.orEmpty(),
                                subtitleName = "Selected",
                                subtitleBody = reusedResolved.subtitleBody,
                                bodyDigest = digest,
                                timeline = reusedResolved.timeline,
                                sampledReference = reusedResolved.sampledReference,
                                partial = reusedResolved.partial,
                                spanRatio = reusedResolved.spanRatio,
                                qualityScore = reusedResolved.qualityScore,
                                medianResidualMs = reusedResolved.timeline.medianGroupResidualMs,
                                targetCoverage = reusedResolved.timeline.targetCoverage,
                                referenceCoverage = reusedResolved.timeline.referenceCoverage,
                                reused = true,
                            ),
                        )
                        return@supervisorScope reusedResolved
                    }
                }
            }

            val indexedTimelineDeferred = async {
                EmbeddedSubtitleTimelineLoader.load(
                    sourceUrl = sourceKey,
                    sourceHeaders = sourceHeaders,
                )
            }

            fun candidateKey(candidate: AutoSyncSubtitleCandidate): AutoSyncSubtitleKey =
                AutoSyncSubtitleKey.of(candidate.url, candidate.headers)

            // Overlap same-language candidate downloads with embedded timeline indexing.
            // Scoring remains entirely V2.
            val alternativeDownloadSemaphore = Semaphore(MAX_PARALLEL_ALTERNATIVE_DOWNLOADS)
            val alternativeParseSemaphore = Semaphore(MAX_PARALLEL_ALTERNATIVE_PARSES)
            val prefetchedAlternativeLoads =
                linkedMapOf<AutoSyncSubtitleKey, Deferred<LoadedSubtitle?>>()

            fun currentPrefetchCandidates(): List<AutoSyncSubtitleCandidate> {
                val snapshot =
                    (alternativeSubtitlesProvider?.invoke() ?: alternativeSubtitles)
                        .distinctBy(::candidateKey)
                val language =
                    snapshot.firstOrNull { candidateKey(it) == selectedKey }
                        ?.language
                        ?.takeIf { it.isNotBlank() }
                        ?: snapshot.firstOrNull { it.url == selectedSubtitleUrl }
                            ?.language
                            ?.takeIf { it.isNotBlank() }
                        ?: preferredLanguage?.takeIf { it.isNotBlank() }

                return snapshot
                    .asSequence()
                    .filter { it.url.isNotBlank() && candidateKey(it) != selectedKey }
                    .filter { candidate ->
                        language.isNullOrBlank() ||
                            SubtitleLanguageMatching.matchesLanguageCode(
                                candidate.language,
                                language,
                            )
                    }
                    .distinctBy(::candidateKey)
                    .toList()
            }

            fun loadAlternative(candidate: AutoSyncSubtitleCandidate) = async {
                loadSelectedSubtitle(
                    url = candidate.url,
                    headers = candidate.headers,
                    languageHint = candidate.language,
                    downloadSemaphore = alternativeDownloadSemaphore,
                    parseSemaphore = alternativeParseSemaphore,
                    episode = episode,
                )
            }

            // Bound speculative memory as well as network concurrency. Completed
            // prefetches keep the entire parsed file alive until indexing finishes.
            while (!indexedTimelineDeferred.isCompleted) {
                for (candidate in currentPrefetchCandidates()) {
                    if (indexedTimelineDeferred.isCompleted ||
                        prefetchedAlternativeLoads.size >= MAX_PARALLEL_ALTERNATIVE_DOWNLOADS
                    ) break
                    val key = candidateKey(candidate)
                    prefetchedAlternativeLoads.getOrPut(key) { loadAlternative(candidate) }
                }
                if (!alternativesLoading() ||
                    prefetchedAlternativeLoads.size >= MAX_PARALLEL_ALTERNATIVE_DOWNLOADS
                ) break
                withTimeoutOrNull(FALLBACK_CANDIDATE_POLL_MS) { indexedTimelineDeferred.await() }
            }
            val indexedTimeline = indexedTimelineDeferred.await()
            var selectedResolved = preloadedSelectedResolved || selectedSubtitleDeferred.isCompleted
            var selected =
                when {
                    preloadedSelectedResolved -> preloadedSelected
                    selectedResolved -> selectedSubtitleDeferred.await()
                    else -> null
                }
            suspend fun consumeSelectedIfCompleted(): Boolean {
                if (selectedResolved) {
                    return true
                }
                if (!selectedSubtitleDeferred.isCompleted) return false

                selected = selectedSubtitleDeferred.await()
                selectedResolved = true
                return true
            }

            fun currentExternalCandidates(): List<AutoSyncSubtitleCandidate> =
                (alternativeSubtitlesProvider?.invoke() ?: alternativeSubtitles)
                    .distinctBy(::candidateKey)

            fun selectedLanguage(
                candidates: List<AutoSyncSubtitleCandidate>,
            ): String? =
                candidates.firstOrNull { candidateKey(it) == selectedKey }
                    ?.language
                    ?.takeIf { it.isNotBlank() }
                    ?: candidates.firstOrNull { it.url == selectedSubtitleUrl }
                        ?.language
                        ?.takeIf { it.isNotBlank() }
                    ?: preferredLanguage?.takeIf { it.isNotBlank() }

            fun sameLanguageAlternatives(
                candidates: List<AutoSyncSubtitleCandidate>,
                language: String?,
            ): List<AutoSyncSubtitleCandidate> =
                candidates
                    .asSequence()
                    .filter { it.url.isNotBlank() && candidateKey(it) != selectedKey }
                    .filter { candidate ->
                        language.isNullOrBlank() ||
                            SubtitleLanguageMatching.matchesLanguageCode(
                                candidate.language,
                                language,
                            )
                    }
                    .distinctBy(::candidateKey)
                    .toList()

            var availableCandidates = currentExternalCandidates()
            var language = selectedLanguage(availableCandidates)
            var alternatives = sameLanguageAlternatives(availableCandidates, language)
            // Providers emit incrementally. Reuse one shared grace budget across retries/formats
            // while a fetch is actually in progress; never add a fixed wait after completion.
            val candidateDeadline = sharedCandidateDeadlineMs ?: (clockMs() + FALLBACK_CANDIDATE_WAIT_MS)
            fun remainingCandidateWait(): Long =
                if (alternativeSubtitlesProvider != null && alternativesLoading()) {
                    (candidateDeadline - clockMs()).coerceAtLeast(0L)
                } else {
                    0L
                }

            suspend fun awaitSameLanguageAlternatives() {
                if (
                    alternativeSubtitlesProvider == null ||
                    alternatives.isNotEmpty() ||
                    selected != null
                ) {
                    return
                }

                while (alternatives.isEmpty() && selected == null) {
                    availableCandidates = currentExternalCandidates()
                    language = selectedLanguage(availableCandidates)
                    alternatives = sameLanguageAlternatives(availableCandidates, language)
                    if (alternatives.isNotEmpty()) break
                    if (consumeSelectedIfCompleted() && selected != null) break

                    val remainingMs = remainingCandidateWait()
                    if (remainingMs <= 0L) break
                    val waitSliceMs = minOf(FALLBACK_CANDIDATE_POLL_MS, remainingMs)

                    if (!selectedResolved) {
                        // Polling the provider must not hide a selected request that becomes
                        // usable in the meantime. Timeout only cancels this waiter, not the
                        // selected deferred itself.
                        withTimeoutOrNull(waitSliceMs) {
                            selectedSubtitleDeferred.await()
                        }
                        consumeSelectedIfCompleted()
                    } else {
                        delay(waitSliceMs)
                    }
                }
            }

            if (selected == null) {
                awaitSameLanguageAlternatives()
            }

            var seedTarget = selected?.cues

            if (seedTarget.isNullOrEmpty()) {
                val pendingSeedLoads = linkedMapOf<AutoSyncSubtitleKey, Deferred<LoadedSubtitle?>>()

                if (!selectedResolved) {
                    pendingSeedLoads[selectedKey] = selectedSubtitleDeferred
                }
                alternatives.forEach { candidate ->
                    val key = candidateKey(candidate)
                    prefetchedAlternativeLoads[key]?.let { job ->
                        pendingSeedLoads.putIfAbsent(key, job)
                    }
                }

                // A fast index can finish before any prefetch. Keep filling failed slots
                // until a usable timeline arrives or every known alternative has failed.
                var remaining = alternatives.filterNot { candidateKey(it) in prefetchedAlternativeLoads }.iterator()
                while (seedTarget.isNullOrEmpty()) {
                    while (pendingSeedLoads.size < MAX_PARALLEL_ALTERNATIVE_DOWNLOADS && remaining.hasNext()) {
                        val candidate = remaining.next()
                        val key = candidateKey(candidate)
                        val job = loadAlternative(candidate)
                        prefetchedAlternativeLoads[key] = job
                        pendingSeedLoads[key] = job
                    }
                    if (pendingSeedLoads.isEmpty()) {
                        val waitMs = remainingCandidateWait()
                        availableCandidates = currentExternalCandidates()
                        alternatives = sameLanguageAlternatives(availableCandidates, language)
                        remaining = alternatives.filterNot { candidateKey(it) in prefetchedAlternativeLoads }.iterator()
                        if (!remaining.hasNext()) {
                            if (waitMs == 0L) break
                            delay(minOf(waitMs, FALLBACK_CANDIDATE_POLL_MS))
                        }
                        continue
                    }
                    val completed = select<Pair<AutoSyncSubtitleKey, LoadedSubtitle?>> {
                        pendingSeedLoads.forEach { (key, job) ->
                            job.onAwait { key to it }
                        }
                    }
                    pendingSeedLoads.remove(completed.first)

                    if (completed.first == selectedKey) {
                        selectedResolved = true
                        selected = completed.second
                    }

                    completed.second?.let { loaded ->
                        seedTarget = loaded.cues
                    }
                }
            }

            // Preserve the original selected-subtitle fallback when every speculative seed
            // failed, but always consume an already-completed result instead of skipping it.
            if (seedTarget.isNullOrEmpty() && !selectedResolved) {
                selected = selectedSubtitleDeferred.await()
                selectedResolved = true
                seedTarget = selected?.cues
            }

            if (seedTarget.isNullOrEmpty()) {
                prefetchedAlternativeLoads.values.forEach { it.cancel() }
                selectedSubtitleDeferred.cancel()
                onAnalysisOutcome?.invoke(AutoSyncAnalysisOutcome.SUBTITLE_UNAVAILABLE)
                return@supervisorScope null
            }

            var referenceTracks: List<ReferenceTrack> = emptyList()
            var forcedFallbackTracks: List<ReferenceTrack> = emptyList()
            var referenceActivityCache =
                mutableMapOf<String, AutoSyncTimelineRetimer.PreparedActivity?>()
            var usedIndexedReferences = false

            if (indexedTimeline != null && indexedTimeline.tracks.isNotEmpty()) {
                val preparedIndexed = prepareIndexedReferences(indexedTimeline)
                if (preparedIndexed.referenceTracks.isNotEmpty()) {
                    referenceTracks = preparedIndexed.referenceTracks
                    forcedFallbackTracks = preparedIndexed.forcedFallbackTracks
                    referenceActivityCache = preparedIndexed.activityCache
                    usedIndexedReferences = true
                }
            }

            if (referenceTracks.isEmpty() && allowLiveReference) {
                val useSparseLiveReference =
                    indexedTimeline?.source == "matroska-cues-no-subtitle-entries"
                val liveSelection = awaitNearCompleteLiveReferences(
                    sourceKey = sourceKey,
                    preferredLanguage = preferredLanguage,
                    target = seedTarget,
                    waitMs = when {
                        useSparseLiveReference -> SPARSE_LIVE_REFERENCE_WAIT_MS
                        indexedTimeline?.skipLiveFallbackWait == true -> 0L
                        // A Blu-ray clip has no subtitle index: its embedded lines never make a
                        // near-complete reference, so the audio fallback starts at once.
                        BdavAutoSyncSources.contains(sourceKey) -> 0L
                        else -> LIVE_REFERENCE_WAIT_MS
                    },
                    allowSparseLiveReference = useSparseLiveReference,
                )
                referenceTracks = liveSelection.primary
                forcedFallbackTracks = liveSelection.forcedFallback
            }

            if (referenceTracks.isEmpty()) {
                val noSubtitleTracks = indexedTimeline?.noSubtitleTracks == true
                if (noSubtitleTracks) {
                    onNoSubtitleTracks()
                    onAnalysisOutcome?.invoke(AutoSyncAnalysisOutcome.NO_SUBTITLE_TRACKS)
                } else {
                    onAnalysisOutcome?.invoke(AutoSyncAnalysisOutcome.NO_USABLE_REFERENCE)
                }
                prefetchedAlternativeLoads.values.forEach { it.cancel() }
                selectedSubtitleDeferred.cancel()
                return@supervisorScope null
            }

            onReferenceReady()
            if (!usedIndexedReferences) {
                val filtered = filterOutliersAndDeduplicate(
                    referenceTracks = referenceTracks,
                    forcedFallbackTracks = forcedFallbackTracks,
                    activityCache = referenceActivityCache,
                )
                referenceTracks = filtered.first
                forcedFallbackTracks = filtered.second
            }

            // The Nuvio-selected subtitle is usually automatic, so treat it as one timing
            // candidate rather than giving it expensive V2 priority. Consume any completion
            // that occurred while reference preparation was running before refreshing providers.
            consumeSelectedIfCompleted()
            awaitSameLanguageAlternatives()

            val selectedCandidateMetadata =
                availableCandidates.firstOrNull { candidateKey(it) == selectedKey }
                    ?: AutoSyncSubtitleCandidate(
                        url = selectedSubtitleUrl,
                        language = language ?: preferredLanguage.orEmpty(),
                        name = "Selected",
                        headers = selectedSubtitleHeaders,
                    )

            // Put the selected subtitle into the same pool. It remains eligible, but is no
            // longer privileged merely because Nuvio auto-selected it.
            alternatives = (alternatives + selectedCandidateMetadata)
                .distinctBy(::candidateKey)

            val pipelineContext = currentCoroutineContext()

            val candidateByKey = linkedMapOf<AutoSyncSubtitleKey, AutoSyncSubtitleCandidate>()
            val candidateOrder = linkedMapOf<AutoSyncSubtitleKey, Int>()
            var nextCandidateIndex = 0

            fun registerCandidate(candidate: AutoSyncSubtitleCandidate) {
                if (candidate.url.isBlank()) return
                val key = candidateKey(candidate)
                if (key in candidateByKey) return
                candidateByKey[key] = candidate
                candidateOrder[key] = nextCandidateIndex++
            }

            alternatives.forEach(::registerCandidate)

            fun refreshCandidatePool() {
                if (alternativeSubtitlesProvider == null) return
                availableCandidates = currentExternalCandidates()
                language = selectedLanguage(availableCandidates)
                val refreshed =
                    sameLanguageAlternatives(availableCandidates, language) +
                        selectedCandidateMetadata
                refreshed.distinctBy(::candidateKey).forEach(::registerCandidate)
            }

            val admittedKeys = hashSetOf<AutoSyncSubtitleKey>()
            val scheduledKeys = hashSetOf<AutoSyncSubtitleKey>()
            val activeLoads = linkedMapOf<AutoSyncSubtitleKey, Deferred<LoadedSubtitle?>>()

            // Do not starve an already-parsed selected subtitle behind speculative prefetches.
            // This changes only readiness order; matching and scoring remain identical.
            if (selected != null) {
                activeLoads[selectedKey] = selectedSubtitleDeferred
                scheduledKeys += selectedKey
            }

            prefetchedAlternativeLoads.forEach { (key, job) ->
                if (key in candidateByKey) {
                    activeLoads[key] = job
                    scheduledKeys += key
                } else {
                    job.cancel()
                }
            }
            // Drop map references to prefetched deferreds once transferred so completed
            // bodies are not retained past consumption.
            prefetchedAlternativeLoads.clear()

            fun scheduleMoreLoads() {
                refreshCandidatePool()
                val candidatesToSchedule = candidateByKey.entries.filter { (key, _) ->
                    key !in scheduledKeys && key !in admittedKeys
                }

                for ((key, candidate) in candidatesToSchedule) {
                    if (activeLoads.size >= MAX_PARALLEL_ALTERNATIVE_DOWNLOADS) break

                    scheduledKeys += key
                    activeLoads[key] = if (key == selectedKey) {
                        selectedSubtitleDeferred
                    } else {
                        loadAlternative(candidate)
                    }
                }
            }

            val timingFamilies = mutableListOf<CandidateTimingFamilyState>()
            val queuedPairs = mutableListOf<PairHypothesis>()
            val activePairJobs =
                linkedMapOf<Int, Deferred<CompletedPairEvaluation>>()
            val activePairPriorities = mutableMapOf<Int, Double>()
            val activePairFamilies = mutableMapOf<Int, CandidateTimingFamilyState>()
            var nextPairJobId = 0
            var evaluatedPairs = 0
            var peakPairWorkers = 0
            var peakRetainedBytes = 0L
            var peakRetainedBodies = 0
            var bestFamily: CandidateTimingFamilyState? = null
            var bestMatch: TimelineRetimeMatch? = null

            fun estimateFamilyRetainedBytes(family: CandidateTimingFamilyState): Long {
                var bytes = 0L
                for (member in family.members) {
                    bytes += (member.rawBody?.length?.toLong() ?: 0L) * 2L
                    bytes += member.cues.size.toLong() * 48L
                }
                family.targetActivity?.let { activity ->
                    bytes += (activity.coarse.packed.size + activity.fine.packed.size).toLong() * 8L
                    bytes += (activity.coarse.wordPrefix.size + activity.fine.wordPrefix.size).toLong() * 4L
                    bytes += activity.starts.size.toLong() * 8L
                }
                return bytes
            }

            fun recordMemoryWatermark() {
                if (onDiagnostics == null) return
                var totalBytes = 0L
                var bodyCount = 0
                for (family in timingFamilies) {
                    totalBytes += estimateFamilyRetainedBytes(family)
                    bodyCount += family.members.count { it.rawBody != null }
                }
                if (totalBytes > peakRetainedBytes) peakRetainedBytes = totalBytes
                if (bodyCount > peakRetainedBodies) peakRetainedBodies = bodyCount
            }

            fun hasPendingPairsFor(family: CandidateTimingFamilyState): Boolean =
                activePairFamilies.values.any { it === family } ||
                    queuedPairs.any { it.family === family }

            fun releaseFamilyResourcesIfUnused(family: CandidateTimingFamilyState?) {
                if (family == null || family === bestFamily) return
                if (hasPendingPairsFor(family)) return
                val needForForcedFallback =
                    forcedFallbackTracks.isNotEmpty() && bestMatch?.timeline?.confident != true
                family.preflightEvidenceByReferenceKey = emptyMap()
                if (!needForForcedFallback || family.abandoned) {
                    family.targetActivity = null
                    family.members.forEach { member ->
                        member.rawBody = null
                        member.cues = emptyList()
                    }
                }
            }

            fun resolveWinningProposal(
                family: CandidateTimingFamilyState,
                match: TimelineRetimeMatch,
                revision: Long,
            ): AutoSyncProgressiveProposal? {
                if (!match.timeline.confident) return null
                val preferredMember =
                    family.members.minByOrNull { it.index } ?: family.representative
                val resolvedMember: LoadedAlternative
                val resolvedMatch: TimelineRetimeMatch
                if (preferredMember === family.representative) {
                    resolvedMember = preferredMember
                    resolvedMatch = match
                } else {
                    val converted = reuseShiftEquivalentMatch(
                        match = match,
                        representativeTarget = family.representative.cues,
                        target = preferredMember.cues,
                    )
                    if (converted != null) {
                        resolvedMember = preferredMember
                        resolvedMatch = converted
                    } else {
                        // Never pair a representative timeline with a different member if shift
                        // conversion fails: use the representative's own payload or skip.
                        if (family.representative.cues.isEmpty()) return null
                        resolvedMember = family.representative
                        resolvedMatch = match
                    }
                }

                val effectiveHeaders = if (resolvedMember.key == selectedKey) {
                    selectedSubtitleHeaders
                } else {
                    resolvedMember.candidate.headers
                }
                val quality = directTimelineQualityScore(resolvedMatch)
                return AutoSyncProgressiveProposal(
                    runId = runId,
                    revision = revision,
                    candidateKey = resolvedMember.key,
                    subtitleUrl = resolvedMember.candidate.url,
                    subtitleHeaders = effectiveHeaders,
                    subtitleLanguage = resolvedMember.candidate.language,
                    subtitleName = resolvedMember.candidate.name,
                    subtitleBody = resolvedMember.rawBody,
                    bodyDigest = resolvedMember.bodyDigest,
                    timeline = resolvedMatch.timeline,
                    sampledReference = resolvedMatch.track.sampled,
                    partial = resolvedMatch.partial,
                    spanRatio = resolvedMatch.spanRatio,
                    qualityScore = quality,
                    medianResidualMs = resolvedMatch.timeline.medianGroupResidualMs,
                    targetCoverage = resolvedMatch.timeline.targetCoverage,
                    referenceCoverage = resolvedMatch.timeline.referenceCoverage,
                    reused = false,
                )
            }

            val pairComparator =
                compareBy<PairHypothesis> {
                    // A family with exactly one usable attempt needs one more usable reference
                    // before the existing nonexceptional checkpoint can authorize stopping.
                    // Prioritize only that bounded continuation; never drop or cap other work.
                    if (
                        it.family.completedUsableAttempts in
                            1 until REFERENCE_SEARCH_CHECKPOINT
                    ) {
                        1
                    } else {
                        0
                    }
                }
                    .thenBy { it.schedulingScore }
                    .thenBy { it.rankedReference.cheapAffinity }
                    .thenBy { it.rankedReference.suitability }
                    .thenBy { if (it.preflightChampion) 1 else 0 }
                    .thenBy { -it.family.representative.index }
                    .thenBy { it.rankedReference.track.key }

            suspend fun admitLoadedCandidate(
                key: AutoSyncSubtitleKey,
                candidate: AutoSyncSubtitleCandidate,
                loaded: LoadedSubtitle,
            ) {
                admittedKeys += key
                val index = candidateOrder[key] ?: return
                val alternative = LoadedAlternative(
                    index = index,
                    key = key,
                    candidate = candidate,
                    cues = loaded.cues,
                    cueCount = loaded.cues.size,
                    rawBody = loaded.rawBody,
                    bodyDigest = AutoSyncContentDigest.of(loaded.rawBody, loaded.cues),
                )

                val equivalent = timingFamilies.firstOrNull { family ->
                    family.representative.cues.isNotEmpty() &&
                        constantTimelineShiftMs(
                            family.representative.cues,
                            loaded.cues,
                        ) != null
                }
                if (equivalent != null) {
                    val previousPreferredIndex = equivalent.members.minOfOrNull { it.index } ?: Int.MAX_VALUE
                    equivalent.members += alternative
                    if (
                        equivalent === bestFamily &&
                        bestMatch != null &&
                        onProposal != null &&
                        alternative.index < previousPreferredIndex
                    ) {
                        resolveWinningProposal(
                            family = equivalent,
                            match = bestMatch!!,
                            revision = ++nextProposalRevision,
                        )?.let(onProposal)
                    } else if (equivalent !== bestFamily && !hasPendingPairsFor(equivalent)) {
                        releaseFamilyResourcesIfUnused(equivalent)
                    }
                    recordMemoryWatermark()
                    return
                }

                val targetActivity = withContext(autoSyncDispatcher) {
                    AutoSyncTimelineRetimer.prepareUnitActivity(loaded.cues)
                }

                val preflightResult = if (targetActivity != null) {
                    withContext(autoSyncDispatcher) {
                        AutoSyncDelayPreflight.evaluate(
                            referenceTracks = referenceTracks,
                            target = loaded.cues,
                            referenceActivityCache = referenceActivityCache,
                            preparedTargetActivity = targetActivity,
                            cancellationCheck = { pipelineContext.ensureActive() },
                        )
                    }
                } else {
                    AutoSyncDelayPreflight.Result(
                        best = null,
                        evidenceByReferenceKey = emptyMap(),
                    )
                }
                val preflight = preflightResult.best

                val rankedReferences = withContext(autoSyncDispatcher) {
                    rankReferenceCandidates(
                        target = loaded.cues,
                        referenceTracks = referenceTracks,
                        preferredReferenceKey = preflight?.referenceKey,
                    )
                }

                val family = CandidateTimingFamilyState(
                    representative = alternative,
                    members = mutableListOf(alternative),
                    targetActivity = targetActivity,
                    preflight = preflight,
                    preflightEvidenceByReferenceKey =
                        preflightResult.evidenceByReferenceKey,
                    rankedReferences = rankedReferences,
                )
                timingFamilies += family

                rankedReferences.forEach { ranked ->
                    val isPreflightChampion =
                        preflight?.referenceKey == ranked.track.key
                    val evidence =
                        preflightResult.evidenceByReferenceKey[ranked.track.key]
                    val championHint =
                        preflight?.takeIf { isPreflightChampion }
                    queuedPairs += PairHypothesis(
                        family = family,
                        rankedReference = ranked,
                        preflightHint = evidence?.validatedAlignment?.let { alignment ->
                            AutoSyncDelayPreflight.Match(
                                referenceKey = ranked.track.key,
                                alignment = alignment,
                            )
                        },
                        preflightEvidence = evidence?.search,
                        preflightChampion = isPreflightChampion,
                        schedulingScore = maxOf(
                            ranked.cheapAffinity,
                            championHint?.score ?: Double.NEGATIVE_INFINITY,
                        ),
                    )
                }
                recordMemoryWatermark()
            }

            fun startPairJobs() {
                while (
                    activePairJobs.size < MAX_PARALLEL_ALTERNATIVE_MATCHES &&
                    queuedPairs.isNotEmpty()
                ) {
                    val hypothesis = queuedPairs.maxWithOrNull(pairComparator) ?: break
                    queuedPairs.remove(hypothesis)

                    val referenceKey = hypothesis.rankedReference.track.key
                    if (!hypothesis.family.startedReferenceKeys.add(referenceKey)) continue

                    val jobId = nextPairJobId++
                    activePairPriorities[jobId] = hypothesis.schedulingScore
                    activePairFamilies[jobId] = hypothesis.family
                    val cuesSnapshot = hypothesis.family.representative.cues
                    val activitySnapshot = hypothesis.family.targetActivity
                    activePairJobs[jobId] = async(autoSyncDispatcher) {
                        val representative = hypothesis.family.representative
                        val evaluation = evaluatePair(
                            label =
                                "PAIR[${representative.index}/$referenceKey]",
                            url = representative.candidate.url,
                            target = cuesSnapshot,
                            rankedReference = hypothesis.rankedReference,
                            referenceActivityCache = referenceActivityCache,
                            preflightHint = hypothesis.preflightHint,
                            preflightEvidence = hypothesis.preflightEvidence,
                            allowPrecomputedDelayFastPath = hypothesis.preflightChampion,
                            preparedTargetActivity = activitySnapshot,
                        )
                        CompletedPairEvaluation(
                            hypothesis = hypothesis,
                            evaluation = evaluation,
                        )
                    }
                }
                peakPairWorkers = maxOf(peakPairWorkers, activePairJobs.size)
            }

            fun isBetterMatch(
                candidate: TimelineRetimeMatch,
                current: TimelineRetimeMatch?,
                sameTarget: Boolean,
            ): Boolean {
                if (current == null) return true
                if (candidate.timeline.confident != current.timeline.confident) {
                    return candidate.timeline.confident
                }
                if (!sameTarget && candidate.partial != current.partial) return !candidate.partial
                if (sameTarget) {
                    preferTighterFitOnDisagreement(candidate.timeline, current.timeline)
                        ?.let { preferCandidate ->
                            return preferCandidate
                        }
                }
                val candidateQuality = directTimelineQualityScore(candidate)
                val currentQuality = directTimelineQualityScore(current)
                if (candidateQuality != currentQuality) {
                    return candidateQuality > currentQuality
                }
                return candidate.track.key < current.track.key
            }

            suspend fun evaluateForcedReferenceFallback():
                Pair<CandidateTimingFamilyState, TimelineRetimeMatch>? {
                if (forcedFallbackTracks.isEmpty() || timingFamilies.isEmpty()) return null

                var fallbackBestFamily: CandidateTimingFamilyState? = null
                var fallbackBestMatch: TimelineRetimeMatch? = null
                var fallbackPairs = 0

                for (family in timingFamilies) {
                    pipelineContext.ensureActive()
                    val target = family.representative.cues
                    if (target.isEmpty()) continue
                    val preflightResult =
                        if (family.targetActivity != null) {
                            withContext(autoSyncDispatcher) {
                                AutoSyncDelayPreflight.evaluate(
                                    referenceTracks = forcedFallbackTracks,
                                    target = target,
                                    referenceActivityCache = referenceActivityCache,
                                    preparedTargetActivity = family.targetActivity,
                                    cancellationCheck = { pipelineContext.ensureActive() },
                                )
                            }
                        } else {
                            AutoSyncDelayPreflight.Result(
                                best = null,
                                evidenceByReferenceKey = emptyMap(),
                            )
                        }
                    val preflight = preflightResult.best
                    val rankedReferences = withContext(autoSyncDispatcher) {
                        rankReferenceCandidates(
                            target = target,
                            referenceTracks = forcedFallbackTracks,
                            preferredReferenceKey = preflight?.referenceKey,
                        )
                    }

                    for (ranked in rankedReferences) {
                        pipelineContext.ensureActive()
                        val referenceKey = ranked.track.key
                        val evidence = preflightResult.evidenceByReferenceKey[referenceKey]
                        val isPreflightChampion = preflight?.referenceKey == referenceKey
                        val evaluation = evaluatePair(
                            label =
                                "FORCED PAIR[${family.representative.index}/$referenceKey]",
                            url = family.representative.candidate.url,
                            target = target,
                            rankedReference = ranked,
                            referenceActivityCache = referenceActivityCache,
                            preflightHint = evidence?.validatedAlignment?.let { alignment ->
                                AutoSyncDelayPreflight.Match(
                                    referenceKey = referenceKey,
                                    alignment = alignment,
                                )
                            },
                            preflightEvidence = evidence?.search,
                            allowPrecomputedDelayFastPath = isPreflightChampion,
                            preparedTargetActivity = family.targetActivity,
                        )
                        fallbackPairs++

                        val match = evaluation.match
                        if (
                            match != null &&
                            match.timeline.confident &&
                            isBetterMatch(
                                match,
                                fallbackBestMatch,
                                sameTarget = family === fallbackBestFamily,
                            )
                        ) {
                            fallbackBestMatch = match
                            fallbackBestFamily = family
                        }
                    }
                }

                val family = fallbackBestFamily ?: return null
                val match = fallbackBestMatch ?: return null
                return family to match
            }

            // Separate permission to display from permission to stop searching.
            // Ordinary strong matches display immediately via onProposal while the search
            // continues until an exceptional full-length match, exhaustion, or deadline.
            fun canStopForFamily(
                family: CandidateTimingFamilyState,
                match: TimelineRetimeMatch,
            ): Boolean {
                if (match.partial || match.track.sampled) return false
                if (isExceptionalMatch(match)) return true
                // In progressive mode, or while more downloads/candidates are still pending,
                // never settle early on a merely "good" match.
                if (onProposal != null) return false
                if (activeLoads.isNotEmpty() || scheduledKeys.size < candidateByKey.size) return false
                val requiredAttempts =
                    minOf(REFERENCE_SEARCH_CHECKPOINT, family.rankedReferences.size)
                if (family.completedUsableAttempts < requiredAttempts) {
                    return false
                }
                return isStrongCheckpointMatch(match) ||
                    isAsymmetricReferenceCheckpointMatch(
                        match,
                        targetCueCount = family.representative.cueCount,
                    )
            }

            fun hasEqualOrHigherPriorityOutstanding(
                family: CandidateTimingFamilyState,
            ): Boolean {
                val threshold = family.bestSchedulingScore
                if (!threshold.isFinite()) return true
                return queuedPairs.any { it.schedulingScore >= threshold } ||
                    activePairPriorities.values.any { it >= threshold }
            }

            fun recordCompletedPair(
                completed: CompletedPairEvaluation,
            ) {
                evaluatedPairs++

                val family = completed.hypothesis.family
                val pairMatch = completed.evaluation.match
                family.evaluatedPairs++
                if (
                    AutoSyncNoFitTracker.confirmsNoFit(
                        result = pairMatch?.timeline,
                        sampledReference = completed.hypothesis.rankedReference.track.sampled,
                    )
                ) {
                    family.noFitPairs++
                }
                if (pairMatch != null) {
                    family.completedUsableAttempts++
                    if (isBetterMatch(pairMatch, family.best, sameTarget = true)) {
                        family.best = pairMatch
                        family.bestSchedulingScore = completed.hypothesis.schedulingScore
                    }
                }

                val familyBest = family.best
                if (
                    familyBest != null &&
                    familyBest.timeline.confident &&
                    isBetterMatch(familyBest, bestMatch, sameTarget = family === bestFamily)
                ) {
                    val previousBestFamily = bestFamily
                    bestMatch = familyBest
                    bestFamily = family
                    if (previousBestFamily !== family) {
                        releaseFamilyResourcesIfUnused(previousBestFamily)
                    }
                    // Release non-winning families that were only retained for forced fallback.
                    if (forcedFallbackTracks.isNotEmpty()) {
                        timingFamilies.forEach { other ->
                            if (other !== bestFamily) releaseFamilyResourcesIfUnused(other)
                        }
                    }
                    if (onProposal != null) {
                        resolveWinningProposal(
                            family = family,
                            match = familyBest,
                            revision = ++nextProposalRevision,
                        )?.let { proposal ->
                            onProposal.invoke(proposal)
                        }
                    }
                }

                if (
                    !family.abandoned &&
                    familyBest?.timeline?.confident != true &&
                    AutoSyncNoFitTracker.isNoFit(pairMatch?.timeline)
                ) {
                    val referenceActivity = preparedReferenceActivity(
                        completed.hypothesis.rankedReference.track,
                        referenceActivityCache,
                    )
                    if (referenceActivity != null && family.noFit.recordNoFit(referenceActivity)) {
                        family.abandoned = true
                        queuedPairs.removeAll { it.family === family }
                    }
                }

                releaseFamilyResourcesIfUnused(family)
                recordMemoryWatermark()
            }

            suspend fun drainCompletedPairs() {
                val completedIds = activePairJobs
                    .filterValues { it.isCompleted }
                    .keys
                    .toList()

                for (jobId in completedIds) {
                    val job = activePairJobs.remove(jobId) ?: continue
                    activePairPriorities.remove(jobId)
                    activePairFamilies.remove(jobId)
                    recordCompletedPair(job.await())
                }
            }

            fun findStopFamily(): CandidateTimingFamilyState? {
                val exceptional = timingFamilies.firstOrNull { family ->
                    family.best?.let { !it.partial && !it.track.sampled && isExceptionalMatch(it) } == true
                }
                if (exceptional != null) return exceptional

                return timingFamilies
                    .asSequence()
                    .filter { family ->
                        val match = family.best ?: return@filter false
                        match.timeline.confident &&
                            canStopForFamily(family, match) &&
                            !hasEqualOrHigherPriorityOutstanding(family)
                    }
                    .maxByOrNull { it.bestSchedulingScore }
            }

            scheduleMoreLoads()
            startPairJobs()

            fun authoritativeStopFamily(): CandidateTimingFamilyState? =
                findStopFamily()

            var strongStop = false
            try {
                while (!strongStop) {
                    // Pair workers may finish while candidate preparation is running. Always
                    // consume those results before launching or admitting more speculative work.
                    drainCompletedPairs()
                    if (authoritativeStopFamily() != null) strongStop = true
                    if (strongStop) break

                    startPairJobs()
                    scheduleMoreLoads()

                    // Starting/refilling is cheap, but a worker may already have completed.
                    drainCompletedPairs()
                    if (authoritativeStopFamily() != null) strongStop = true
                    if (strongStop) break
                    // Re-launch queued pairs if draining freed every worker slot so select {}
                    // is never entered with zero active clauses while queuedPairs is non-empty.
                    startPairJobs()

                    if (
                        activeLoads.isEmpty() &&
                        activePairJobs.isEmpty() &&
                        queuedPairs.isEmpty()
                    ) {
                        val hasExceptionalFull = bestMatch?.let {
                            !it.partial && !it.track.sampled && isExceptionalMatch(it)
                        } == true
                        val shouldWaitForLateProviders =
                            !hasExceptionalFull && (onProposal != null || bestMatch?.partial != false)
                        val waitMs = if (shouldWaitForLateProviders) remainingCandidateWait() else 0L
                        // Always take a final provider snapshot when providers finish.
                        scheduleMoreLoads()
                        if (activeLoads.isEmpty()) {
                            if (waitMs == 0L) break
                            delay(minOf(waitMs, FALLBACK_CANDIDATE_POLL_MS))
                            continue
                        }
                    }

                    val event = select<SchedulerEvent> {
                        activeLoads.forEach { (key, job) ->
                            job.onAwait { loaded ->
                                SchedulerEvent.CandidateLoaded(key, loaded)
                            }
                        }
                        activePairJobs.forEach { (jobId, job) ->
                            job.onAwait { completed ->
                                SchedulerEvent.PairEvaluated(jobId, completed)
                            }
                        }
                    }

                    when (event) {
                        is SchedulerEvent.CandidateLoaded -> {
                            activeLoads.remove(event.key)
                            val candidate = candidateByKey[event.key]
                            scheduleMoreLoads()

                            // Do not let synchronous activity/preflight/ranking preparation hide
                            // a matcher result that already completed.
                            drainCompletedPairs()
                            if (authoritativeStopFamily() != null) strongStop = true
                            if (strongStop) continue

                            if (candidate != null && event.loaded != null) {
                                admitLoadedCandidate(event.key, candidate, event.loaded)
                            }

                            drainCompletedPairs()
                        }

                        is SchedulerEvent.PairEvaluated -> {
                            activePairJobs.remove(event.jobId)
                            activePairPriorities.remove(event.jobId)
                            activePairFamilies.remove(event.jobId)
                            recordCompletedPair(event.completed)
                            drainCompletedPairs()
                        }
                    }

                    if (authoritativeStopFamily() != null) strongStop = true
                }
            } finally {
                val pendingLoads =
                    activeLoads.filterValues { !it.isCompleted }
                val pendingPairs =
                    activePairJobs.values.filterNot { it.isCompleted }

                pendingLoads.values.forEach { it.cancel() }
                pendingPairs.forEach { it.cancel() }
                onDiagnostics?.invoke(
                    AutoSyncSearchDiagnostics(
                        evaluatedPairs = evaluatedPairs,
                        peakPairWorkers = peakPairWorkers,
                        peakRetainedBytes = peakRetainedBytes,
                        peakRetainedBodies = peakRetainedBodies,
                        familiesCreated = timingFamilies.size,
                    ),
                )
            }

            var winningFamily = bestFamily
            var winningMatch = bestMatch
            if (
                (winningFamily == null || winningMatch == null || !winningMatch.timeline.confident) &&
                forcedFallbackTracks.isNotEmpty()
            ) {
                evaluateForcedReferenceFallback()?.let { fallback ->
                    winningFamily = fallback.first
                    winningMatch = fallback.second
                }
            }
            if (winningFamily == null || winningMatch == null || !winningMatch.timeline.confident) {
                // Only a selected subtitle that clearly fits none of the references it was tried
                // against is reported as out of sync; anything less certain stays inconclusive.
                val selectedFamily = timingFamilies.firstOrNull { family ->
                    family.members.any { it.key == selectedKey }
                }
                val confirmedNoFit = selectedFamily != null &&
                    AutoSyncNoFitTracker.isConfirmedNoFit(
                        evaluatedPairs = selectedFamily.evaluatedPairs,
                        noFitPairs = selectedFamily.noFitPairs,
                        rankedReferences = selectedFamily.rankedReferences.size,
                        abandoned = selectedFamily.abandoned,
                    )
                onAnalysisOutcome?.invoke(
                    if (confirmedNoFit) {
                        AutoSyncAnalysisOutcome.NO_FIT
                    } else {
                        AutoSyncAnalysisOutcome.INCONCLUSIVE
                    },
                )
                if (!selectedResolved) {
                    selectedSubtitleDeferred.cancel()
                }
                return@supervisorScope null
            }

            val finalProposal = resolveWinningProposal(
                family = winningFamily,
                match = winningMatch,
                revision = ++nextProposalRevision,
            )
            if (!selectedResolved) {
                selectedSubtitleDeferred.cancel()
            }
            if (finalProposal == null) {
                onAnalysisOutcome?.invoke(AutoSyncAnalysisOutcome.INCONCLUSIVE)
                return@supervisorScope null
            }
            if (onProposal != null && winningFamily !== bestFamily) {
                // Emit forced-fallback proposal if it wasn't emitted during the primary loop.
                onProposal.invoke(finalProposal)
            }
            return@supervisorScope finalProposal.toResolvedTimeline()
        }
        if (result != null && cacheOnReturn && !result.reused) {
            val resultKey = AutoSyncSubtitleKey.of(result.subtitleUrl, result.subtitleHeaders)
            val cacheKey = ResolvedCacheKey(sourceKey, resultKey, result.bodyDigest)
            synchronized(resolvedCacheLock) { resolvedCache[cacheKey] = result }
        }
        return result
    }

    /** Unit-scale activity for [track], prepared once per run and shared across workers. */
    internal fun preparedReferenceActivity(
        track: ReferenceTrack,
        cache: MutableMap<String, AutoSyncTimelineRetimer.PreparedActivity?>,
    ): AutoSyncTimelineRetimer.PreparedActivity? = synchronized(cache) {
        if (cache.containsKey(track.key)) {
            cache[track.key]
        } else {
            AutoSyncTimelineRetimer.prepareUnitActivity(track.cues).also { cache[track.key] = it }
        }
    }

    internal suspend fun downloadSubtitleBody(
        url: String,
        headers: Map<String, String>,
        languageHint: String? = null,
        episode: SubtitleEpisode? = null,
    ): String =
        downloadSubtitleTextWithSingle429Retry(
            url = url,
            headers = headers,
            languageHint = languageHint,
            episode = episode,
        )

    internal fun isSdhReferenceTrack(track: ReferenceTrack): Boolean {
        if ((track.roleFlags and C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND) != 0) return true
        val label = track.label.orEmpty().lowercase()
        return label.contains("sdh") ||
            label.contains("shd") ||
            label.contains("hoh") ||
            label.contains("hearing impaired") ||
            label.contains("hearing-impaired") ||
            label.contains("closed caption")
    }

    internal data class ResolvedCacheKey(
        val sourceKey: String,
        val subtitleKey: AutoSyncSubtitleKey,
        val bodyDigest: Long,
    )

    internal data class ParsedSubtitleCacheKey(
        val url: String,
        val headers: List<Pair<String, String>>,
        val episode: SubtitleEpisode?,
    )
    internal data class LoadedSubtitle(
        val cues: List<SubtitleSyncCue>,
        val rawBody: String?,
    )
    internal data class ReferenceTimingFingerprint(
        val cueCount: Int,
        val firstStartMs: Long,
        val lastStartMs: Long,
        val timingHash: Long,
    )
    internal data class ReferenceTimingGroup(val members: MutableList<ReferenceTrack>)
    internal data class ReferenceSelection(
        val primary: List<ReferenceTrack> = emptyList(),
        val forcedFallback: List<ReferenceTrack> = emptyList(),
    )
    internal data class ReferenceProfile(
        val track: ReferenceTrack,
        val cueCount: Int,
        val spanMs: Long,
        val densityPerMinute: Double,
        val fullDialogueCandidate: Boolean,
        val fullDialogue: Boolean,
        val forcedCandidate: Boolean,
        val lowDensityDialogueCandidate: Boolean,
        val unflaggedSparseCandidate: Boolean,
        val rankingScore: Double,
    )
    internal data class RankedReferenceCandidate(
        val track: ReferenceTrack,
        val cheapAffinity: Double,
        val suitability: Double,
    )
    internal data class PairEvaluation(
        val match: TimelineRetimeMatch?,
    )
    internal data class CachedParsedSubtitle(
        val cues: List<SubtitleSyncCue>,
        val rawBody: String,
    )
    private class LoadedAlternative(
        val index: Int,
        val key: AutoSyncSubtitleKey,
        val candidate: AutoSyncSubtitleCandidate,
        var cues: List<SubtitleSyncCue>,
        val cueCount: Int,
        var rawBody: String?,
        val bodyDigest: Long,
    )
    private class CandidateTimingFamilyState(
        val representative: LoadedAlternative,
        val members: MutableList<LoadedAlternative>,
        var targetActivity: AutoSyncTimelineRetimer.PreparedActivity?,
        val preflight: AutoSyncDelayPreflight.Match?,
        var preflightEvidenceByReferenceKey: Map<String, AutoSyncDelayPreflight.Evidence>,
        val rankedReferences: List<RankedReferenceCandidate>,
        val startedReferenceKeys: MutableSet<String> = hashSetOf(),
        var completedUsableAttempts: Int = 0,
        var best: TimelineRetimeMatch? = null,
        var bestSchedulingScore: Double = Double.NEGATIVE_INFINITY,
        val noFit: AutoSyncNoFitTracker = AutoSyncNoFitTracker(),
        var abandoned: Boolean = false,
        var evaluatedPairs: Int = 0,
        /** Pairs that confirmed a no-fit ([AutoSyncNoFitTracker.confirmsNoFit]). */
        var noFitPairs: Int = 0,
    )
    private data class PairHypothesis(
        val family: CandidateTimingFamilyState,
        val rankedReference: RankedReferenceCandidate,
        val preflightHint: AutoSyncDelayPreflight.Match?,
        val preflightEvidence: AutoSyncTimelineRetimer.DelayOnlySearchEvidence?,
        val preflightChampion: Boolean,
        val schedulingScore: Double,
    )
    private data class CompletedPairEvaluation(
        val hypothesis: PairHypothesis,
        val evaluation: PairEvaluation,
    )
    private sealed class SchedulerEvent {
        data class CandidateLoaded(
            val key: AutoSyncSubtitleKey,
            val loaded: LoadedSubtitle?,
        ) : SchedulerEvent()

        data class PairEvaluated(
            val jobId: Int,
            val completed: CompletedPairEvaluation,
        ) : SchedulerEvent()
    }

    internal data class TimelineRetimeMatch(
        val track: ReferenceTrack,
        val timeline: AutoSyncTimelineRetimeResult,
    ) {
        val spanRatio: Double = run {
            if (track.sampled || timeline.cues.size < 2 || track.cues.size < 2) {
                1.0
            } else {
                val refSpan = (track.cues.last().startTimeMs - track.cues.first().startTimeMs)
                    .coerceAtLeast(1L)
                val outSpan = (timeline.cues.last().startTimeMs - timeline.cues.first().startTimeMs)
                    .coerceAtLeast(0L)
                outSpan.toDouble() / refSpan.toDouble()
            }
        }

        // A CD1/CD2 file may fit perfectly while leaving half the movie unsubtitled.
        // Only apply the 75% span threshold with a full (non-sampled) reference.
        val partial: Boolean = !track.sampled && timeline.cues.isNotEmpty() &&
            spanRatio < AutoSyncTimelineRetimer.PARTIAL_TARGET_SPAN_RATIO
    }
}
