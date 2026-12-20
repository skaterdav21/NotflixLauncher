package com.nuvio.tv.ui.screens.player.autosync

import androidx.media3.common.util.UnstableApi
import com.nuvio.tv.ui.screens.player.PlayerPlaybackNetworking
import com.nuvio.tv.ui.screens.player.SubtitleSyncCue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import java.util.LinkedHashMap
import java.util.concurrent.TimeUnit

/**
 * Player-independent embedded subtitle timeline loader.
 *
 * For seekable Matroska/WebM HTTP sources this reads the container's EBML metadata and Cues index
 * with HTTP range requests. Matroska recommends indexing every subtitle frame in Cues, so a normal
 * remux can expose the whole embedded subtitle timing timeline without playing or seeking ExoPlayer.
 *
 * This is deliberately best-effort. If range requests, Tracks, or subtitle Cues are unavailable,
 * AutoSync falls back to the existing live Media3 observation path.
 */
@OptIn(UnstableApi::class)
internal object EmbeddedSubtitleTimelineLoader {
    internal const val TOTAL_TIMEOUT_MS = 7_000L
    internal const val INITIAL_PROBE_BYTES = 512 * 1024
    internal const val HEADER_PROBE_BYTES = 64
    internal const val METADATA_ELEMENT_PROBE_BYTES = 16 * 1024
    internal const val CUES_FALLBACK_PROBE_BYTES = 128 * 1024
    internal const val MAX_CUES_DIRECT_FETCH_BYTES = 2 * 1024 * 1024
    internal const val MAX_MP4_DIRECT_MOOV_BYTES = 4 * 1024 * 1024
    internal const val TAIL_PROBE_BYTES = 4 * 1024 * 1024
    internal const val MAX_SEEK_HEAD_BYTES = 2 * 1024 * 1024
    internal const val MAX_INFO_BYTES = 512 * 1024
    internal const val MAX_TRACKS_BYTES = 4 * 1024 * 1024
    internal const val MAX_CUES_BYTES = 8 * 1024 * 1024
    internal const val MAX_TOTAL_DOWNLOAD_BYTES = 24L * 1024L * 1024L
    internal const val MAX_RANGE_REQUESTS = 16
    internal const val MAX_SEEK_HEAD_HOPS = 4
    internal const val DEFAULT_TIMESTAMP_SCALE_NS = 1_000_000L
    internal const val DEFAULT_CUE_DURATION_MS = 5_000L
    internal const val LAST_MKV_CUE_ESTIMATED_DURATION_MS = 2_000L
    internal const val MAX_MKV_INTER_CUE_ESTIMATED_DURATION_MS = 4_000L
    internal const val PGS_SILENCE_BOUNDARY_MS = 10_000L
    internal const val PGS_MIN_DISPLAY_DURATION_MS = 150L
    internal const val PGS_MAX_DISPLAY_DURATION_MS = 10_000L
    internal const val PGS_MIN_EXPLICIT_DIALOGUE_DURATION_MS = 400L
    internal const val MATROSKA_PGS_CODEC_ID = "S_HDMV/PGS"
    private const val MATROSKA_ASS_CODEC_ID = "S_TEXT/ASS"
    private const val MATROSKA_SSA_CODEC_ID = "S_TEXT/SSA"
    private const val MATROSKA_LEGACY_ASS_CODEC_ID = "S_ASS"
    private const val MATROSKA_LEGACY_SSA_CODEC_ID = "S_SSA"
    internal const val MIN_INDEXED_CUES = 8
    internal const val MIN_INDEXED_SPAN_MS = 30_000L
    private const val MAX_CACHE_ENTRIES = 2
    private const val NEGATIVE_CACHE_TTL_MS = 120_000L
    internal const val MAX_MP4_MOOV_BYTES = 24 * 1024 * 1024
    internal const val MAX_MP4_TOP_LEVEL_BOXES = 64
    internal const val MP4_BOX_HEADER_BYTES = 16

    // Top-level Matroska/EBML IDs.
    internal const val ID_EBML = 0x1A45DFA3L
    internal const val ID_SEGMENT = 0x18538067L
    internal const val ID_SEEK_HEAD = 0x114D9B74L
    internal const val ID_INFO = 0x1549A966L
    internal const val ID_TRACKS = 0x1654AE6BL
    internal const val ID_CUES = 0x1C53BB6BL
    internal const val ID_CLUSTER = 0x1F43B675L

    // SeekHead.
    internal const val ID_SEEK = 0x4DBBL
    internal const val ID_SEEK_ID = 0x53ABL
    internal const val ID_SEEK_POSITION = 0x53ACL

    // Info.
    internal const val ID_TIMESTAMP_SCALE = 0x2AD7B1L

    // Tracks.
    internal const val ID_TRACK_ENTRY = 0xAEL
    internal const val ID_TRACK_NUMBER = 0xD7L
    internal const val ID_TRACK_TYPE = 0x83L
    internal const val ID_FLAG_DEFAULT = 0x88L
    internal const val ID_FLAG_FORCED = 0x55AAL
    internal const val ID_FLAG_HEARING_IMPAIRED = 0x55ABL
    internal const val ID_FLAG_VISUAL_IMPAIRED = 0x55ACL
    internal const val ID_FLAG_TEXT_DESCRIPTIONS = 0x55ADL
    internal const val ID_FLAG_COMMENTARY = 0x55AFL
    internal const val ID_NAME = 0x536EL
    internal const val ID_LANGUAGE = 0x22B59CL
    internal const val ID_LANGUAGE_IETF = 0x22B59DL
    internal const val ID_CODEC_ID = 0x86L
    internal const val TRACK_TYPE_SUBTITLE = 17L

    // Cues.
    internal const val ID_CUE_POINT = 0xBBL
    internal const val ID_CUE_TIME = 0xB3L
    internal const val ID_CUE_TRACK_POSITIONS = 0xB7L
    internal const val ID_CUE_TRACK = 0xF7L
    internal const val ID_CUE_DURATION = 0xB2L

    internal val httpClient: OkHttpClient by lazy {
        // Share PlayerPlaybackNetworking's connection pool, dispatcher, IPv4-first DNS,
        // TCP_NODELAY socket factory, and self-signed server fallback to avoid cold TLS/DNS setup,
        // while still retrying over HTTP/2 if an HTTPS host rejects HTTP/1.1 with 403.
        val http1Client = PlayerPlaybackNetworking.playbackHttpClient.newBuilder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
        PlayerPlaybackNetworking.withHttp2On403Fallback(http1Client)
    }

    private val cacheLock = Any()
    private val cache = object : LinkedHashMap<String, CachedLoadResult>(
        MAX_CACHE_ENTRIES,
        0.75f,
        true,
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, CachedLoadResult>?,
        ): Boolean = size > MAX_CACHE_ENTRIES
    }
    private val inFlight = mutableMapOf<String, CompletableDeferred<IndexedEmbeddedTimeline?>>()

    /**
     * Starts loading the index in [scope] so a later [load] finds it cached or joins the
     * in-flight download instead of starting from zero when AutoSync runs.
     */
    fun prefetch(
        scope: CoroutineScope,
        sourceUrl: String,
        sourceHeaders: Map<String, String> = emptyMap(),
    ) {
        scope.launch {
            val loaded = load(sourceUrl, sourceHeaders)
            if (loaded != null && loaded.tracks.isNotEmpty()) {
                AutomaticSubtitleSync.warmIndexedReferences(loaded)
            }
        }
    }

    suspend fun load(
        sourceUrl: String,
        sourceHeaders: Map<String, String> = emptyMap(),
    ): IndexedEmbeddedTimeline? {
        if (!sourceUrl.startsWith("http://", ignoreCase = true) &&
            !sourceUrl.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }

        val cacheKey = "$sourceUrl#${sourceHeaders.hashCode()}"
        val nowNs = System.nanoTime()
        val ownedLoad = CompletableDeferred<IndexedEmbeddedTimeline?>()
        val activeLoad = synchronized(cacheLock) {
            val cached = cache[cacheKey]
            if (cached != null) {
                if (cached.timeline != null) return cached.timeline
                val ageMs = (nowNs - cached.createdAtNs).coerceAtLeast(0L) / 1_000_000L
                if (ageMs < NEGATIVE_CACHE_TTL_MS) return null
                cache.remove(cacheKey)
            }
            inFlight.getOrPut(cacheKey) { ownedLoad }
        }

        if (activeLoad !== ownedLoad) {
            return try {
                activeLoad.await()
            } catch (cancel: CancellationException) {
                // The owning load was cancelled (e.g. its player closed). Load for this caller
                // unless this caller itself is the one being cancelled.
                currentCoroutineContext().ensureActive()
                synchronized(cacheLock) {
                    if (inFlight[cacheKey] === activeLoad) inFlight.remove(cacheKey)
                }
                load(sourceUrl, sourceHeaders)
            }
        }

        try {
            return loadAndCache(cacheKey, sourceUrl, sourceHeaders)
                .also(ownedLoad::complete)
        } finally {
            synchronized(cacheLock) {
                if (inFlight[cacheKey] === ownedLoad) inFlight.remove(cacheKey)
            }
            ownedLoad.cancel()
        }
    }

    private suspend fun loadAndCache(
        cacheKey: String,
        sourceUrl: String,
        sourceHeaders: Map<String, String>,
    ): IndexedEmbeddedTimeline? {
        return try {
            val loaded = try {
                withTimeout(TOTAL_TIMEOUT_MS) {
                    withContext(Dispatchers.IO) {
                        loadMatroskaCueIndex(sourceUrl, sourceHeaders)
                    }
                }
            } catch (_: TimeoutCancellationException) {
                // A transient deadline is not evidence that the container is unsupported.
                // Do not publish a negative cache entry for timed-out work.
                return null
            }

            synchronized(cacheLock) {
                cache[cacheKey] = CachedLoadResult(
                    timeline = loaded,
                    createdAtNs = System.nanoTime(),
                )
            }
            loaded
        } catch (cancel: CancellationException) {
            // External cancellation must remain observable and must never publish cache state.
            throw cancel
        } catch (_: Exception) {
            synchronized(cacheLock) {
                cache[cacheKey] = CachedLoadResult(
                    timeline = null,
                    createdAtNs = System.nanoTime(),
                )
            }
            null
        }
    }

    internal class PrimitiveTrackCueBuffer {
        var starts = LongArray(256)
        var durations = LongArray(256) // <= 0L means absent
        var size = 0

        fun add(startMs: Long, durationMs: Long) {
            val idx = size
            if (idx == starts.size) {
                val newCap = starts.size * 2
                starts = starts.copyOf(newCap)
                durations = durations.copyOf(newCap)
            }
            starts[idx] = startMs
            durations[idx] = durationMs
            size = idx + 1
        }
    }

    internal fun isMatroskaAssCodec(codecId: String?): Boolean =
        codecId.equals(MATROSKA_ASS_CODEC_ID, ignoreCase = true) ||
            codecId.equals(MATROSKA_SSA_CODEC_ID, ignoreCase = true) ||
            codecId.equals(MATROSKA_LEGACY_ASS_CODEC_ID, ignoreCase = true) ||
            codecId.equals(MATROSKA_LEGACY_SSA_CODEC_ID, ignoreCase = true)

    internal data class Mp4BoxLocation(
        val position: Long,
        val size: Long,
        val prefetchedBytes: ByteArray? = null,
    )

    internal data class Mp4BoxHeader(
        val type: Int,
        val size: Long,
        val headerSize: Int,
    ) {
        fun dataStart(boxStart: Int): Int = boxStart + headerSize
    }

    internal data class Mp4ChildRange(
        val start: Int,
        val dataStart: Int,
        val end: Int,
        val headerSize: Int,
    )

    private data class CachedLoadResult(
        val timeline: IndexedEmbeddedTimeline?,
        val createdAtNs: Long,
    )

    internal data class RangeResponse(
        val bytes: ByteArray,
        val totalLength: Long?,
    )

    internal data class RangeStats(
        var requests: Int = 0,
        var bytesDownloaded: Long = 0L,
        val deadlineNs: Long,
        val maxBytes: Long,
        val maxRequests: Int,
    ) {
        fun remainingBudgetMs(): Long =
            ((deadlineNs - System.nanoTime()) / 1_000_000L).coerceAtLeast(0L)

        fun remainingByteBudget(): Long =
            (maxBytes - bytesDownloaded).coerceAtLeast(0L)

        fun canRequest(length: Int): Boolean =
            length > 0 &&
                requests < maxRequests &&
                length.toLong() <= remainingByteBudget() &&
                remainingBudgetMs() > 0L
    }

    internal data class ContentRange(
        val start: Long?,
        val end: Long?,
        val total: Long?,
    )

    internal data class InitialMetadata(
        val segmentDataStart: Long,
        val directPositions: Map<Long, Long>,
        val totalLength: Long?,
        val initialBytes: ByteArray,
    )

    internal data class EbmlElement(
        val id: Long,
        val size: Long?,
        val headerStart: Int,
        val dataStart: Int,
        val headerSize: Int,
    ) {
        fun endWithin(limit: Int): Int? {
            val contentSize = size ?: return null
            if (contentSize < 0L || contentSize > Int.MAX_VALUE) return null
            val end = dataStart.toLong() + contentSize
            if (end > limit.toLong()) return null
            return end.toInt()
        }
    }

    internal data class MatroskaSubtitleTrack(
        val number: Int,
        val name: String?,
        val language: String?,
        val languageIetf: String?,
        val codecId: String?,
        val isDefault: Boolean,
        val forced: Boolean,
        val hearingImpaired: Boolean,
        val visualImpaired: Boolean,
        val textDescriptions: Boolean,
        val commentary: Boolean,
    )

    internal data class IndexedSubtitleTimeline(
        val cues: List<SubtitleSyncCue>,
        val estimatedEndStartsMs: Set<Long>,
    )
}

internal data class IndexedEmbeddedTimeline(
    val tracks: List<ReferenceTrack>,
    val source: String,
    val bytesDownloaded: Long,
    val rangeRequests: Int,
    val loadMs: Long,
    val skipLiveFallbackWait: Boolean = false,
    val noSubtitleTracks: Boolean = false,
)
