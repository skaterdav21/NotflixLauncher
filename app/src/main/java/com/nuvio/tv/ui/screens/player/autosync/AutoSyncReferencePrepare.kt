package com.nuvio.tv.ui.screens.player.autosync

import com.nuvio.tv.ui.screens.player.autosync.AutomaticSubtitleSync.ResolvedCacheKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import com.nuvio.tv.ui.screens.player.autosync.AutomaticSubtitleSync.PreparedIndexedRefEntry
import com.nuvio.tv.ui.screens.player.autosync.AutomaticSubtitleSync.PreparedIndexedReferences
import com.nuvio.tv.ui.screens.player.autosync.AutomaticSubtitleSync.ReferenceProfile

internal suspend fun AutomaticSubtitleSync.prepareIndexedReferences(
    indexedTimeline: IndexedEmbeddedTimeline,
): PreparedIndexedReferences = withContext(autoSyncDispatcher) {
    // Prefetch resumes in the player's Main scope after loading the index. Profiling,
    // copying and deduplicating a movie's tracks must stay on the bounded CPU dispatcher too.
    prepareIndexedReferencesOnWorker(indexedTimeline)
}
internal suspend fun AutomaticSubtitleSync.prepareIndexedReferencesOnWorker(
    indexedTimeline: IndexedEmbeddedTimeline,
): PreparedIndexedReferences {
    val owned = kotlinx.coroutines.CompletableDeferred<PreparedIndexedReferences>()
    val existing: kotlinx.coroutines.CompletableDeferred<PreparedIndexedReferences>? =
        synchronized(preparedIndexedRefLock) {
            for (i in preparedIndexedRefCache.indices) {
                val entry = preparedIndexedRefCache[i]
                if (entry.timeline === indexedTimeline) {
                    if (i != preparedIndexedRefCache.lastIndex) {
                        preparedIndexedRefCache.removeAt(i)
                        preparedIndexedRefCache.add(entry)
                    }
                    return entry.prepared
                }
            }
            for (i in preparedIndexedRefInFlight.indices) {
                val pair = preparedIndexedRefInFlight[i]
                if (pair.first === indexedTimeline) {
                    return@synchronized pair.second
                }
            }
            preparedIndexedRefInFlight.add(indexedTimeline to owned)
            null
        }

    if (existing != null) {
        return try {
            existing.await()
        } catch (cancel: CancellationException) {
            currentCoroutineContext().ensureActive()
            prepareIndexedReferences(indexedTimeline)
        }
    }

    try {
        val profiles = indexedTimeline.tracks.map(::buildReferenceProfile)
        fun toTracks(list: List<ReferenceProfile>): List<ReferenceTrack> =
            orderReferenceProfiles(list).map { it.track.copy(cues = it.track.cues.toList()) }

        val preferred = profiles.filter {
            it.fullDialogue && it.cueCount >= MIN_FULL_DIALOGUE_CUES && it.spanMs >= MIN_INDEXED_REFERENCE_SPAN_MS
        }
        val lowDensity = profiles.filter {
            it.lowDensityDialogueCandidate && it.spanMs >= MIN_INDEXED_REFERENCE_SPAN_MS
        }
        val sparse = profiles.filter {
            (it.forcedCandidate || it.unflaggedSparseCandidate) && it.spanMs >= MIN_INDEXED_REFERENCE_SPAN_MS
        }.distinctBy { it.track.key }

        val (rawRefs, rawForced) = when {
            preferred.isNotEmpty() -> toTracks(preferred) to toTracks(sparse)
            lowDensity.isNotEmpty() -> {
                val keys = lowDensity.mapTo(hashSetOf()) { it.track.key }
                toTracks(lowDensity) to toTracks(sparse.filterNot { it.track.key in keys })
            }
            else -> toTracks(sparse) to emptyList()
        }

        val activityCache = mutableMapOf<String, AutoSyncTimelineRetimer.PreparedActivity?>()
        val (referenceTracks, forcedFallbackTracks) = filterOutliersAndDeduplicate(
            referenceTracks = rawRefs,
            forcedFallbackTracks = rawForced,
            activityCache = activityCache,
        )

        val prepared = PreparedIndexedReferences(
            referenceTracks = referenceTracks,
            forcedFallbackTracks = forcedFallbackTracks,
            activityCache = activityCache,
        )
        synchronized(preparedIndexedRefLock) {
            preparedIndexedRefCache.removeAll { it.timeline === indexedTimeline }
            if (preparedIndexedRefCache.size >= 2) preparedIndexedRefCache.removeAt(0)
            preparedIndexedRefCache.add(PreparedIndexedRefEntry(indexedTimeline, prepared))
        }
        owned.complete(prepared)
        return prepared
    } finally {
        synchronized(preparedIndexedRefLock) {
            preparedIndexedRefInFlight.removeAll { it.second === owned }
        }
        owned.cancel()
    }
}
internal suspend fun AutomaticSubtitleSync.filterOutliersAndDeduplicate(
    referenceTracks: List<ReferenceTrack>,
    forcedFallbackTracks: List<ReferenceTrack>,
    activityCache: MutableMap<String, AutoSyncTimelineRetimer.PreparedActivity?>,
): Pair<List<ReferenceTrack>, List<ReferenceTrack>> {
    var refs = referenceTracks
    var forced = forcedFallbackTracks
    if (refs.size > 1 || forced.size > 1) {
        val unique = withContext(autoSyncDispatcher) {
            distinctReferenceTracks(refs) to distinctReferenceTracks(forced)
        }
        refs = unique.first
        forced = unique.second
    }
    if (refs.size >= 3) {
        val consistencyContext = currentCoroutineContext()
        val outliers = withContext(autoSyncDispatcher) {
            AutoSyncReferenceConsistency.findOutliers(
                references = refs.mapNotNull { track ->
                    preparedReferenceActivity(track, activityCache)?.let {
                        AutoSyncReferenceConsistency.Reference(
                            key = track.key,
                            activity = it,
                            cueCount = track.cues.size,
                        )
                    }
                },
                cancellationCheck = { consistencyContext.ensureActive() },
            )
        }
        if (outliers.isNotEmpty()) {
            refs = refs.filterNot { it.key in outliers }
        }
    }
    return refs to forced
}

    /** Records a verified applied timeline in the content-validated reuse cache. */
    internal fun AutomaticSubtitleSync.recordAppliedTimeline(
        sourceKey: String,
        proposal: AutoSyncProgressiveProposal,
    ) {
        if (sourceKey.isBlank() || !proposal.isVerifiedFullLength) return
        val cacheKey = ResolvedCacheKey(
            sourceKey = sourceKey,
            subtitleKey = proposal.candidateKey,
            bodyDigest = proposal.bodyDigest,
        )
        val resolved = proposal.toResolvedTimeline().copy(reused = false)
        synchronized(resolvedCacheLock) {
            resolvedCache[cacheKey] = resolved
        }
    }

    internal fun AutomaticSubtitleSync.clearCachesForTests() {
        synchronized(resolvedCacheLock) { resolvedCache.clear() }
        synchronized(parsedSubtitleCacheLock) { parsedSubtitleCache.clear() }
        synchronized(preparedIndexedRefLock) {
            preparedIndexedRefCache.clear()
            preparedIndexedRefInFlight.clear()
        }
    }
