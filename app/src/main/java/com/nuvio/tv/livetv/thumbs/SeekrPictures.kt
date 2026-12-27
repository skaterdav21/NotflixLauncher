package com.nuvio.tv.livetv.thumbs

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.util.LruCache
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import tv.seekr.previews.core.PreviewTrack
import tv.seekr.previews.core.SeekrContent
import tv.seekr.previews.core.SeekrCue
import tv.seekr.previews.core.SeekrPreviews
import tv.seekr.previews.core.TrackResult

/**
 * Ready-made seek pictures from Seekr (seekr.tv), through its own library. Only with the user's own key; without
 * one nothing is ever asked. Where Seekr has nothing, the pictures made on this device are used as before.
 */
internal object Seekr {
    private const val PREFS = "seekr"
    private const val KEY = "api_key"
    private const val DURATION_SLACK_MS = 2_000L

    private val _key = MutableStateFlow("")
    /** The user's key, empty for none. Stays on this device: not in Setup Sync or backups. */
    val key: StateFlow<String> = _key.asStateFlow()
    @Volatile private var loaded = false

    val http: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS).build()
    }
    /** Replaced in tests. */
    internal var client: (String) -> SeekrPreviews = { SeekrPreviews.create(it, httpClient = http) }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var ask: Ask? = null

    /** One title's question to Seekr and, once answered, its pictures. */
    private class Ask(val key: String, val content: SeekrContent, val durationMs: Long) {
        var job: Job? = null
        @Volatile var track: PreviewTrack? = null
        @Volatile var answered = false
        var pictures: SeekrPictures? = null
    }

    @Synchronized
    fun load(context: Context): String {
        if (!loaded) {
            _key.value = prefs(context).getString(KEY, null).orEmpty()
            loaded = true
        }
        return _key.value
    }

    @Synchronized
    fun setKey(context: Context, value: String) {
        val trimmed = value.trim()
        prefs(context).edit().putString(KEY, trimmed).apply()
        _key.value = trimmed
        loaded = true
    }

    /** Whether Seekr accepts [key]. Also false when it can't be reached. */
    suspend fun accepts(key: String): Boolean = runCatching { client(key.trim()).validateKey() }.getOrDefault(false)

    /**
     * Uses Seekr's pictures for [content] on [owner]'s seek bar. True while Seekr is being asked or its pictures are
     * in use; false when this device's own pictures should be used. Called every couple of seconds, on the main thread.
     */
    fun show(context: Context, owner: SeekThumbs.Owner, content: SeekrContent?, durationMs: Long, positionMs: Long): Boolean {
        val key = load(context)
        if (key.isEmpty() || content == null) { forget(); return false }
        val now = ask?.takeIf { it.key == key && it.content == content && abs(it.durationMs - durationMs) <= DURATION_SLACK_MS }
        if (now == null) {
            forget()
            // Nothing from the last video while Seekr is asked about this one.
            SeekThumbs.unsupported(owner, SeekThumbs.MSG_MAKING)
            ask = Ask(key, content, durationMs).also { new ->
                new.job = scope.launch {
                    val answer = runCatching { client(key).lookupTrack(content, durationMs, positionMs) }.getOrDefault(TrackResult.Unavailable)
                    new.track = (answer as? TrackResult.Found)?.track
                    LiveTvLoadReport.add("Seek thumbnails: ${report(answer)}")
                    new.answered = true
                }
            }
            return true
        }
        if (!now.answered) return true
        val track = now.track ?: return false
        val shown = now.pictures
        if (shown?.broken == true) return false
        if (shown == null || shown.closed) {
            val pictures = SeekrPictures(track, http)
            now.pictures = pictures
            SeekThumbs.useReadyMade(owner, pictures)
        }
        return true
    }

    /** The player closed or moved to something Seekr isn't asked about: the next video asks afresh. */
    fun forget() {
        ask?.job?.cancel()
        ask = null
    }

    private fun report(answer: TrackResult): String = when (answer) {
        is TrackResult.Found -> "from Seekr"
        TrackResult.NoPreviews -> "Seekr has none for this video"
        is TrackResult.Rejected -> "Seekr refused (${answer.reason})"
        is TrackResult.RateLimited -> "Seekr's daily limit is used up"
        TrackResult.Unavailable -> "Seekr couldn't be reached"
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** What to ask Seekr for, from the ids the player has (IMDb, TMDB or Kitsu); null when Seekr can't know the video. */
internal fun seekrContent(contentId: String?, contentType: String?, season: Int?, episode: Int?): SeekrContent? {
    val parts = contentId?.trim()?.split(':') ?: return null
    val imdb = parts[0].takeIf { IMDB_ID.matches(it) }
    val number = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }
    val tmdb = number.takeIf { parts[0] == "tmdb" }
    val movie = contentType.equals("movie", ignoreCase = true)
    if (parts[0] == "kitsu" && number != null) return when {
        movie -> SeekrContent.Anime(number)
        episode != null && episode > 0 -> SeekrContent.Anime(number, episode)
        else -> null
    }
    if (imdb == null && tmdb == null) return null
    return when {
        movie -> SeekrContent.Movie(tmdbId = tmdb, imdbId = imdb)
        season != null && episode != null -> SeekrContent.Episode(showTmdbId = tmdb, showImdbId = imdb, season = season, episode = episode)
        else -> null
    }
}

private val IMDB_ID = Regex("tt\\d+")

/** One title's pictures: small tiles cut out of Seekr's sheets, fetched only where the user seeks. */
internal class SeekrPictures(private val track: PreviewTrack, private val http: OkHttpClient) : SeekThumbs.ReadyMade {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wanted = MutableStateFlow(-1L)
    private val tiles = object : LruCache<Long, Bitmap>(TILE_BYTES) {
        override fun sizeOf(key: Long, value: Bitmap) = value.byteCount
    }
    private val sheets = object : LruCache<String, ByteArray>(SHEET_BYTES) {
        override fun sizeOf(key: String, value: ByteArray) = value.size
    }
    private var failures = 0

    @Volatile var closed = false
        private set
    /** The sheets can't be fetched (offline, or their links ran out): use this device's own pictures. */
    @Volatile var broken = false
        private set

    init {
        // One at a time; positions passed over while a sheet loads are skipped, and the newest one is next.
        scope.launch { wanted.collect { if (it >= 0) make(cueNear(it)) } }
    }

    override fun frame(positionMs: Long): Bitmap? {
        val at = cueNear(positionMs)?.startMs ?: return null
        tiles.get(at)?.let { return it }
        // A close neighbour while this one loads.
        return tiles.snapshot().minByOrNull { abs(it.key - at) }?.takeIf { abs(it.key - at) <= NEIGHBOUR_MS }?.value
    }

    override fun want(positionMs: Long) { wanted.value = positionMs.coerceAtLeast(0L) }

    override fun close() {
        closed = true
        scope.cancel()
    }

    /** The picture taken closest to [positionMs]: each is from the start of its stretch, so past halfway it's the next one. */
    private fun cueNear(positionMs: Long): SeekrCue? {
        val cue = track.cueAt(positionMs) ?: return null
        return if (positionMs - cue.startMs > cue.endMs - positionMs) track.cueAt(cue.endMs) else cue
    }

    private fun make(cue: SeekrCue?) {
        if (cue == null || tiles.get(cue.startMs) != null) return
        val sheet = sheets.get(cue.tile.sheetUrl) ?: download(cue.tile.sheetUrl)?.also { sheets.put(cue.tile.sheetUrl, it) }
        val bitmap = sheet?.let { cut(it, cue) }
        if (closed) return
        if (bitmap == null) {
            if (++failures >= MAX_FAILURES) broken = true
            return
        }
        failures = 0
        tiles.put(cue.startMs, bitmap)
        SeekThumbs.pictureReady()
    }

    private fun download(url: String): ByteArray? = runCatching {
        http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            val source = response.body?.source()
            if (!response.isSuccessful || source == null || source.request(MAX_SHEET_BYTES + 1)) null else source.readByteArray()
        }
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun cut(sheet: ByteArray, cue: SeekrCue): Bitmap? = runCatching {
        val decoder = BitmapRegionDecoder.newInstance(sheet, 0, sheet.size, false) ?: return null
        try {
            val t = cue.tile
            val area = Rect(t.x, t.y, t.x + t.w, t.y + t.h)
            if (area.isEmpty || !Rect(0, 0, decoder.width, decoder.height).contains(area)) return null
            decoder.decodeRegion(area, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 })
        } finally {
            decoder.recycle()
        }
    }.getOrNull()

    private companion object {
        const val TILE_BYTES = 3 * 1024 * 1024
        const val SHEET_BYTES = 4 * 1024 * 1024
        const val MAX_SHEET_BYTES = 4L * 1024 * 1024
        const val NEIGHBOUR_MS = 40_000L
        const val MAX_FAILURES = 3
    }
}
