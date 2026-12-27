package com.nuvio.tv.youtube

import android.content.Context
import android.util.Log
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.nuvio.tv.core.profile.ActiveProfile
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/** One video you started on the YouTube page, with enough detail for a Home card. */
data class YouTubeHistoryItem(
    val videoId: String,
    val title: String,
    val channel: String?,
    val poster: String?,
    val positionMs: Long,
    val durationMs: Long,
    val lastWatched: Long,
) {
    val contentId: String get() = YouTubeProgress.ID_PREFIX + videoId

    val percent: Int
        get() = if (durationMs <= 0L) 0 else ((positionMs * 100) / durationMs).toInt().coerceIn(0, 100)

    /** Near the end counts as watched, so it leaves Continue Watching like any other title. */
    val isFinished: Boolean
        get() = durationMs > 0L && (
            percent >= 95 ||
                (durationMs > 120_000L && positionMs >= durationMs - YouTubeProgress.FINISHED_MARGIN_MS)
            )

    val posterOrStill: String
        get() = poster?.takeIf { it.isNotBlank() }
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
}

/**
 * Watch progress for YouTube videos.
 *
 * Nuvio's player calls [record] as a video plays. That keeps a local copy (for the bar on each
 * card, signed in or not) and, when signed in, tells YouTube too, so the video shows up in your
 * YouTube history and carries its watched bar on your other devices.
 *
 * The local copy also holds the title, channel and thumbnail, which is what the optional
 * Continue Watching row on Home reads. It never becomes a normal WatchProgress entry: YouTube
 * stays out of Nuvio's history, Trakt and Next Up.
 *
 * Each Nuvio profile has its own copy, like its own YouTube sign-in ([YouTubeAccountScopes]):
 * profile 1 keeps the store from before profiles were separated, others get `<store>_p<id>`.
 */
object YouTubeProgress {
    private const val TAG = "YouTubeProgress"
    private const val PREFS = "youtube_progress"
    /** Videos taken off Home's Continue Watching row by hand. Nothing else reads this list. */
    private const val HIDDEN_PREFS = "youtube_progress_hidden"
    const val ID_PREFIX = "youtube:"

    /** Each report to YouTube is a few requests; once every this often is plenty. */
    private const val REPORT_EVERY_MS = 20_000L

    /** A video this close to its end counts as watched. */
    internal const val FINISHED_MARGIN_MS = 20_000L

    private const val KEY_POSITION = "p"
    private const val KEY_DURATION = "d"
    private const val KEY_LAST_WATCHED = "at"
    private const val KEY_TITLE = "t"
    private const val KEY_CHANNEL = "c"
    private const val KEY_POSTER = "i"

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "yt-progress").apply { isDaemon = true } }
    private val lastReported = ConcurrentHashMap<String, Long>()

    private val _changes = MutableStateFlow(0)

    /** When each profile's backfill last ran; a failure must not retry on every progress tick. */
    private val backfillAtMs = ConcurrentHashMap<Int, Long>()
    private const val BACKFILL_COOLDOWN_MS = 10L * 60L * 1000L

    /** Bumped whenever a video's saved place or details change; Home rebuilds its row from it. */
    val changes: StateFlow<Int> = _changes

    fun isYouTubeId(contentId: String?) = contentId?.startsWith(ID_PREFIX) == true

    /** Called by the player with where it's got to. Safe to call often. */
    fun record(
        context: Context,
        contentId: String?,
        positionMs: Long,
        durationMs: Long,
        title: String? = null,
        channel: String? = null,
        poster: String? = null,
    ) {
        val videoId = contentId?.removePrefix(ID_PREFIX)?.takeIf { it.isNotBlank() } ?: return
        if (positionMs < 1000) return
        val app = context.applicationContext
        val profile = ActiveProfile.id
        // Watching a video again puts it back on the row it was taken off.
        unhideFromContinueWatching(app, videoId, profile)
        store(app, videoId, positionMs, durationMs, title, channel, poster, profile)

        val now = android.os.SystemClock.elapsedRealtime()
        val reportKey = "$profile:$videoId"
        val last = lastReported[reportKey] ?: 0L
        // Always report the end of a video; otherwise keep to the interval.
        val finished = durationMs > 0 && positionMs >= durationMs - 5_000L
        if (!finished && now - last < REPORT_EVERY_MS) return
        lastReported[reportKey] = now

        worker.execute {
            runCatching {
                val service = YouTubeAccountScopes.engine(app, AccountScope.NUTUBE)
                if (!service.signInService.isSigned) return@execute
                service.mediaItemService.updateHistoryPosition(videoId, positionMs / 1000f)
                Log.i(TAG, "reported $videoId at ${positionMs / 1000}s")
            }.onFailure { Log.w(TAG, "couldn't report $videoId", it) }
        }
    }

    private fun store(
        context: Context,
        videoId: String,
        positionMs: Long,
        durationMs: Long,
        title: String?,
        channel: String?,
        poster: String?,
        profile: Int = ActiveProfile.id,
    ) {
        runCatching {
            val prefs = prefs(context, profile)
            val previous = parse(videoId, prefs.getString(videoId, null))
            val savedDuration = durationMs.takeIf { it > 0L } ?: previous?.durationMs ?: 0L
            val json = JSONObject().apply {
                put(KEY_POSITION, positionMs)
                put(KEY_DURATION, savedDuration)
                put(KEY_LAST_WATCHED, System.currentTimeMillis())
                (title?.takeIf { it.isNotBlank() } ?: previous?.title)
                    ?.let { put(KEY_TITLE, it) }
                (channel?.takeIf { it.isNotBlank() } ?: previous?.channel)
                    ?.let { put(KEY_CHANNEL, it) }
                (poster?.takeIf { it.isNotBlank() } ?: previous?.poster)
                    ?.let { put(KEY_POSTER, it) }
            }
            prefs.edit().putString(videoId, json.toString()).apply()
            _changes.value = _changes.value + 1
        }.onFailure { Log.w(TAG, "couldn't save $videoId locally", it) }
    }

    /**
     * Takes one video off Home's Continue Watching row (hold OK on its card).
     *
     * Only the row changes: the saved place, the YouTube account's history and the nuTube
     * History tab are left alone. Watching the video again brings it back.
     */
    fun hideFromContinueWatching(context: Context, contentIdOrVideoId: String?) {
        val videoId = contentIdOrVideoId?.removePrefix(ID_PREFIX)?.takeIf { it.isNotBlank() } ?: return
        runCatching {
            hiddenPrefs(context).edit().putLong(videoId, System.currentTimeMillis()).apply()
            _changes.value = _changes.value + 1
        }.onFailure { Log.w(TAG, "couldn't hide $videoId", it) }
    }

    private fun unhideFromContinueWatching(context: Context, videoId: String, profile: Int) {
        runCatching {
            val hidden = hiddenPrefs(context, profile)
            if (hidden.contains(videoId)) hidden.edit().remove(videoId).apply()
        }
    }

    private fun hiddenFromContinueWatching(context: Context): Set<String> =
        runCatching {
            hiddenPrefs(context).all.keys.toSet()
        }.getOrDefault(emptySet())

    /** How much of the video you've watched, 0 to 100, from this device. */
    fun localPercent(context: Context, videoId: String?): Int = localPercentOrNull(context, videoId) ?: 0

    /**
     * Like [localPercent], or null when this device has no saved place for the video. A finished
     * video counts as 100, so its bar goes away even when it stopped a few seconds short.
     */
    fun localPercentOrNull(context: Context, videoId: String?): Int? {
        if (videoId == null) return null
        val entry = runCatching {
            parse(videoId, prefs(context).getString(videoId, null))
        }.getOrNull() ?: return null
        return if (entry.isFinished) 100 else entry.percent
    }

    /** Everything with a saved place, newest first. */
    fun history(context: Context, limit: Int = 60): List<YouTubeHistoryItem> {
        val prefs = runCatching { prefs(context) }.getOrNull() ?: return emptyList()
        return prefs.all.asSequence()
            .mapNotNull { (id, value) -> parse(id, value as? String) }
            .sortedByDescending { it.lastWatched }
            .take(limit)
            .toList()
    }

    /**
     * The account's own YouTube history, for the videos this device never saved.
     *
     * The local store above only knows what was played here since it was introduced, so a fresh
     * install started the Home row from one or two videos. YouTube already has the full list (it
     * is what the History tab shows), so it is read through the engine and used to fill the rest
     * of the row. Only entries the engine reports a length and a position for are usable.
     */
    fun accountHistory(context: Context, limit: Int = 40): List<YouTubeHistoryItem> {
        val group = runCatching {
            YouTubeAccountScopes.engine(context, AccountScope.NUTUBE)
                .contentService
                .historyObserve
                .blockingFirst()
        }.getOrNull() ?: return emptyList()
        val now = System.currentTimeMillis()
        // The engine returns the history newest-first, and it is the same list the nuTube History
        // tab shows. Its order has to be kept, so each entry gets a descending timestamp: stamping
        // them all with `now` made them tie, and the caller's newest-first sort then reshuffled them
        // into an order that didn't match nuTube's History at all.
        return group.mediaItems.orEmpty().asSequence()
            .filter { !it.videoId.isNullOrBlank() }
            // Videos only: the History feed also carries channels and playlist rows.
            .filter { it.type == MediaItem.TYPE_VIDEO && !it.isLive && !it.isShorts }
            .take(limit)
            .mapIndexed { index, mi ->
                val id = mi.videoId!!
                YouTubeHistoryItem(
                    videoId = id,
                    title = mi.title.orEmpty(),
                    channel = mi.author,
                    poster = mi.cardImageUrl ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg",
                    positionMs = mi.startTimeSeconds.coerceAtLeast(0) * 1000L,
                    durationMs = mi.durationMs.coerceAtLeast(0L),
                    // One step per position, so keepOrder() can restore the engine's sequence.
                    lastWatched = now - index,
                )
            }
            .toList()
    }

    /**
     * The videos that belong in Continue Watching: started, not finished, with a real length.
     *
     * [fillFromHistory]: videos watched to the end are normally dropped (there is nowhere left to
     * resume), which left the Home row with only one or two cards. With this on, recently finished
     * ones fill the row out after the unfinished ones. They keep their real position, so a card
     * that is nearly done still reads that way and clicking it starts from the beginning.
     *
     * [withAccountHistory]: also read the account's YouTube history, so videos watched before this
     * device started keeping its own list still make up the row.
     */
    fun continueWatching(
        context: Context,
        limit: Int = 30,
        fillFromHistory: Boolean = false,
        withAccountHistory: Boolean = false,
    ): List<YouTubeHistoryItem> {
        val local = history(context, limit = if (fillFromHistory) 200 else limit * 2)
        // This device's own list first (it is what was watched here, most recently), then the
        // account history in the order nuTube's History tab shows it.
        val merged = if (withAccountHistory) {
            val mine = local.mapTo(HashSet()) { it.videoId }
            local + accountHistory(context, limit = limit * 3).filter { it.videoId !in mine }
        } else {
            local
        }
        val hidden = hiddenFromContinueWatching(context)
        val started = merged.filter {
            it.durationMs > 0L && it.positionMs >= 5_000L && it.videoId !in hidden
        }
        val unfinished = started.filter { !it.isFinished }
        if (!fillFromHistory) return unfinished.take(limit)
        // Keep the order the entries arrived in. Sorting by lastWatched was wrong once the two
        // sources were mixed: the account entries carry synthetic timestamps, so the sort pulled
        // them out of the order nuTube's own History shows.
        return (unfinished + started.filter { it.isFinished })
            .distinctBy { it.videoId }
            .take(limit)
    }

    /**
     * Fills in title/channel for videos saved by an older version, which kept only the place.
     * One request each, at most a handful, and the result is cached in the same store.
     */
    fun backfillMissingDetails(context: Context) {
        val now = android.os.SystemClock.elapsedRealtime()
        val profile = ActiveProfile.id
        val last = backfillAtMs[profile]
        if (last != null && now - last < BACKFILL_COOLDOWN_MS) return
        backfillAtMs[profile] = now
        val missing = history(context)
            .filter { it.title.isBlank() || it.durationMs <= 0L }
            .take(12)
        if (missing.isEmpty()) return
        GlobalPreferences.instance(context.applicationContext)
        for (entry in missing) {
            val meta = runCatching {
                YouTubeAccountScopes.engine(context, AccountScope.NUTUBE)
                    .mediaItemService.getMetadata(entry.videoId)
            }.getOrNull() ?: continue
            store(
                context = context,
                videoId = entry.videoId,
                positionMs = entry.positionMs,
                durationMs = entry.durationMs.takeIf { it > 0L } ?: meta.durationMs,
                title = meta.title,
                channel = meta.author,
                poster = "https://i.ytimg.com/vi/${entry.videoId}/hqdefault.jpg",
                profile = profile,
            )
        }
    }

    /** Profile 1 keeps the name the store had before profiles were separated. */
    internal fun storeName(base: String, profile: Int) = if (profile == 1) base else "${base}_p$profile"

    private fun prefs(context: Context, profile: Int = ActiveProfile.id) =
        context.applicationContext.getSharedPreferences(storeName(PREFS, profile), Context.MODE_PRIVATE)

    private fun hiddenPrefs(context: Context, profile: Int = ActiveProfile.id) =
        context.applicationContext.getSharedPreferences(storeName(HIDDEN_PREFS, profile), Context.MODE_PRIVATE)

    /** Forgets a deleted profile's saved places, so a new profile reusing its id starts empty. */
    fun removeProfile(context: Context, profile: Int) {
        if (profile == 1) return
        val app = context.applicationContext
        for (base in listOf(PREFS, HIDDEN_PREFS)) {
            runCatching {
                app.getSharedPreferences(storeName(base, profile), Context.MODE_PRIVATE).edit().clear().commit()
                app.deleteSharedPreferences(storeName(base, profile))
            }.onFailure { Log.w(TAG, "couldn't remove profile $profile's $base", it) }
        }
        lastReported.keys.removeIf { it.startsWith("$profile:") }
        backfillAtMs.remove(profile)
        _changes.value = _changes.value + 1
    }

    /** Called when the active profile changes, so Home rebuilds its row from that profile's store. */
    fun profileChanged() {
        _changes.value = _changes.value + 1
    }

    private fun parse(videoId: String, raw: String?): YouTubeHistoryItem? {
        if (raw.isNullOrBlank()) return null
        val json = runCatching { JSONObject(raw) }.getOrNull()
        if (json != null) {
            val position = json.optLong(KEY_POSITION, 0L)
            val duration = json.optLong(KEY_DURATION, 0L)
            if (position <= 0L) return null
            return YouTubeHistoryItem(
                videoId = videoId,
                title = json.optString(KEY_TITLE).trim(),
                channel = json.optString(KEY_CHANNEL).trim().takeIf { it.isNotEmpty() },
                poster = json.optString(KEY_POSTER).trim().takeIf { it.isNotEmpty() },
                positionMs = position,
                durationMs = duration,
                lastWatched = json.optLong(KEY_LAST_WATCHED, 0L),
            )
        }
        // Older versions stored "position,duration" only.
        val parts = raw.split(',')
        val position = parts.getOrNull(0)?.toLongOrNull() ?: return null
        val duration = parts.getOrNull(1)?.toLongOrNull() ?: 0L
        if (position <= 0L) return null
        return YouTubeHistoryItem(
            videoId = videoId,
            title = "",
            channel = null,
            poster = null,
            positionMs = position,
            durationMs = duration,
            lastWatched = 0L,
        )
    }
}
