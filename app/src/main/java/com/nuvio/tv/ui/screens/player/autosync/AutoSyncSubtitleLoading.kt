package com.nuvio.tv.ui.screens.player.autosync

import android.os.SystemClock
import com.nuvio.tv.core.player.SubtitleEpisode
import com.nuvio.tv.ui.screens.player.SubtitleSyncCue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.nuvio.tv.ui.screens.player.autosync.AutomaticSubtitleSync.CachedParsedSubtitle
import com.nuvio.tv.ui.screens.player.autosync.AutomaticSubtitleSync.LoadedSubtitle
import com.nuvio.tv.ui.screens.player.autosync.AutomaticSubtitleSync.ParsedSubtitleCacheKey
import com.nuvio.tv.ui.screens.player.autosync.AutomaticSubtitleSync.ReferenceProfile
import com.nuvio.tv.ui.screens.player.autosync.AutomaticSubtitleSync.ReferenceSelection

internal suspend fun AutomaticSubtitleSync.loadSelectedSubtitle(
    url: String,
    headers: Map<String, String>,
    rawBodyOverride: String? = null,
    languageHint: String? = null,
    downloadSemaphore: Semaphore? = null,
    parseSemaphore: Semaphore? = null,
    bypassParsedCache: Boolean = false,
    episode: SubtitleEpisode? = null,
): LoadedSubtitle? {
    // A season pack can sit behind the same URL for every episode, so the episode is part of the key.
    val cacheKey = ParsedSubtitleCacheKey(url, stableHeaderIdentity(headers), episode)
    if (rawBodyOverride == null && !bypassParsedCache) {
        synchronized(parsedSubtitleCacheLock) {
            parsedSubtitleCache[cacheKey]
        }?.let { cached ->
            return LoadedSubtitle(
                cues = cached.cues,
                rawBody = cached.rawBody,
            )
        }
    }

    val text = if (rawBodyOverride != null) {
        rawBodyOverride
    } else {
        try {
            if (downloadSemaphore != null) {
                downloadSemaphore.withPermit {
                    downloadSubtitleTextWithSingle429Retry(url, headers, languageHint, episode)
                }
            } else {
                downloadSubtitleTextWithSingle429Retry(url, headers, languageHint, episode)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            return null
        }
    }
    val cues = try {
        val parseAndNormalize: suspend () -> List<SubtitleSyncCue> = {
            withContext(autoSyncDispatcher) {
                val parseContext = currentCoroutineContext()
                val parsed = AutoSyncSubtitleCueParser.parse(
                    text = text,
                    sourceUrl = url,
                    cancellationCheck = { parseContext.ensureActive() },
                )
                parseContext.ensureActive()
                val normalized = AutoSyncTimelineRetimer.normalizeExternalTimeline(parsed)
                AutoSyncSdhCueFilter.dialogueCues(normalized)
            }
        }
        if (parseSemaphore != null) {
            parseSemaphore.withPermit {
                parseAndNormalize()
            }
        } else {
            parseAndNormalize()
        }
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Exception) {
        return null
    }

    if (cues.size < MIN_SELECTED_CUES) {
        return null
    }

    val immutable = cues.toList()
    // A body supplied by the active sidecar is selection-owned and exact. Do not let a
    // URL/header-only cache substitute bytes from a mutable same-URL resource later.
    if (rawBodyOverride == null) {
        synchronized(parsedSubtitleCacheLock) {
            parsedSubtitleCache[cacheKey] = CachedParsedSubtitle(
                cues = immutable,
                rawBody = text,
            )
        }
    }
    return LoadedSubtitle(
        cues = immutable,
        rawBody = text,
    )
}
internal suspend fun AutomaticSubtitleSync.downloadSubtitleTextWithSingle429Retry(
    url: String,
    headers: Map<String, String>,
    languageHint: String?,
    episode: SubtitleEpisode?,
): String {
    val first = requestSubtitle(url, headers, languageHint, episode)
    if (first.status == 429) {
        delay(HTTP_429_RETRY_DELAY_MS)
        return validatedSubtitleBody(requestSubtitle(url, headers, languageHint, episode))
    }
    return validatedSubtitleBody(first)
}
internal suspend fun AutomaticSubtitleSync.requestSubtitle(
    url: String,
    headers: Map<String, String>,
    languageHint: String?,
    episode: SubtitleEpisode?,
): AutoSyncRawHttpResponse =
    withTimeoutOrNull(SUBTITLE_DOWNLOAD_TIMEOUT_MS) {
        AutoSyncSubtitleHttp.get(
            url = url,
            headers = mapOf("Accept" to "*/*") + headers,
            maxResponseBodyBytes = MAX_SUBTITLE_RESPONSE_BYTES,
            languageHint = languageHint,
            episode = episode,
        )
    } ?: error("subtitle request timed out after ${SUBTITLE_DOWNLOAD_TIMEOUT_MS}ms")
internal fun AutomaticSubtitleSync.validatedSubtitleBody(
    response: AutoSyncRawHttpResponse,
): String {
    if (response.status !in 200..299) error("subtitle HTTP ${response.status}")
    if (response.body.isBlank()) error("empty subtitle response")
    return response.body
}
internal suspend fun AutomaticSubtitleSync.awaitNearCompleteLiveReferences(
    sourceKey: String,
    preferredLanguage: String?,
    target: List<SubtitleSyncCue>,
    waitMs: Long = LIVE_REFERENCE_WAIT_MS,
    allowSparseLiveReference: Boolean = false,
): ReferenceSelection {
    val targetSpan = referenceSpanMs(target).coerceAtLeast(1L)
    val started = SystemClock.elapsedRealtime()
    var lastSignature = ""
    var lowDensityFallback: List<ReferenceProfile> = emptyList()
    var forcedFallback: List<ReferenceProfile> = emptyList()

    while (true) {
        currentCoroutineContext().ensureActive()
        val prepared = EmbeddedSubtitleCueStore
            .candidateTracks(sourceKey, preferredLanguage)
            .map { track -> track.copy(cues = deduplicateReferenceCues(track.cues)) }

        val profiles = prepared.map(::buildReferenceProfile)
        val ready = orderReferenceProfiles(
            profiles.filter { profile ->
                profile.fullDialogue &&
                    profile.cueCount >= MIN_LIVE_REFERENCE_CUES &&
                    profile.spanMs.toDouble() / targetSpan.toDouble() >= MIN_LIVE_REFERENCE_SPAN_RATIO
            },
        )
        val sparseReady = if (allowSparseLiveReference) {
            orderReferenceProfiles(
                prepared.asSequence()
                    .filter { track ->
                        track.cues.size >= MIN_SPARSE_LIVE_REFERENCE_CUES &&
                            referenceSpanMs(track.cues) >= MIN_SPARSE_LIVE_REFERENCE_SPAN_MS
                    }
                    .map { track -> buildReferenceProfile(track.copy(sampled = true)) }
                    .filter { profile -> profile.fullDialogue }
                    .toList(),
            )
        } else {
            emptyList()
        }
        lowDensityFallback = orderReferenceProfiles(
            profiles.filter { profile ->
                profile.lowDensityDialogueCandidate &&
                    profile.spanMs.toDouble() / targetSpan.toDouble() >= MIN_LIVE_REFERENCE_SPAN_RATIO
            },
        )
        forcedFallback = orderReferenceProfiles(
            profiles.filter { profile ->
                (profile.forcedCandidate || profile.unflaggedSparseCandidate) &&
                    profile.spanMs.toDouble() / targetSpan.toDouble() >= MIN_LIVE_REFERENCE_SPAN_RATIO
            },
        )

        val signature = prepared.joinToString("|") { track ->
            "${track.key}:g${track.generation}:${track.cues.size}:" +
                "${track.cues.lastOrNull()?.startTimeMs ?: -1L}"
        }
        if (signature != lastSignature) {
            lastSignature = signature
        }

        if (ready.isNotEmpty()) {
            return ReferenceSelection(
                primary = ready.map { it.track.copy(cues = it.track.cues.toList()) },
                forcedFallback = forcedFallback.map {
                    it.track.copy(cues = it.track.cues.toList())
                },
            )
        }

        if (sparseReady.isNotEmpty()) {
            return ReferenceSelection(
                primary = sparseReady.map { it.track.copy(cues = it.track.cues.toList()) },
            )
        }

        val elapsedMs = SystemClock.elapsedRealtime() - started
        if (elapsedMs >= waitMs) break
        delay(minOf(LIVE_REFERENCE_POLL_MS, waitMs - elapsedMs))
    }

    if (lowDensityFallback.isNotEmpty()) {
        val keys = lowDensityFallback.mapTo(hashSetOf()) { it.track.key }
        return ReferenceSelection(
            primary = lowDensityFallback.map { it.track.copy(cues = it.track.cues.toList()) },
            forcedFallback = forcedFallback
                .filterNot { it.track.key in keys }
                .map { it.track.copy(cues = it.track.cues.toList()) },
        )
    }

    if (forcedFallback.isNotEmpty()) {
        return ReferenceSelection(
            primary = forcedFallback.map { it.track.copy(cues = it.track.cues.toList()) },
        )
    }

    return ReferenceSelection()
}
