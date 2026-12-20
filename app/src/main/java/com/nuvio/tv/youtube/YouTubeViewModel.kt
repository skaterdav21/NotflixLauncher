package com.nuvio.tv.youtube

import android.content.Context
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import com.nuvio.tv.R
import androidx.lifecycle.viewModelScope
import com.liskovsoft.mediaserviceinterfaces.ContentService
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData
import com.nuvio.tv.data.local.PlayerSettingsDataStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import java.util.concurrent.TimeoutException
import javax.inject.Inject

enum class YtKind { VIDEO, CHANNEL, PLAYLIST }

/** One card. Kept separate from MediaServiceCore's types so the UI never touches them. */
data class YtItem(
    val kind: YtKind,
    val videoId: String?,
    val title: String,
    val author: String?,
    /** Views and upload time, as YouTube words them. */
    val meta: String? = null,
    /** The engine's published-time text, used when the second line leaves it out. */
    val postTime: String? = null,
    val thumbnail: String?,
    val badge: String?,
    val isLive: Boolean,
    /** A vertical Short: its card keeps the tall shape instead of a 16:9 crop. */
    val isShorts: Boolean = false,
    val channelId: String?,
    /** How much YouTube says you've watched (0-100), from your account. */
    val percentWatched: Int,
    internal val source: MediaItem
)

data class YtRow(
    val title: String,
    val items: List<YtItem>,
    /** Where this row's next page comes from, so scrolling to its end can load more. */
    internal val group: MediaGroup? = null,
    val canLoadMore: Boolean = false,
)

/** The feeds along the top. Grid feeds are one long list; the others are rows of videos. */
enum class YtTab(
    /** The English label the YouTube engine expects for this feed. */
    val title: String,
    @StringRes val titleRes: Int,
    val needsSignIn: Boolean = false,
    val grid: Boolean = false
) {
    // No Trending: YouTube retired that page, and its requests are now refused.
    HOME("Home", R.string.onetube_tab_home),
    SUBSCRIPTIONS("Subscriptions", R.string.onetube_tab_subscriptions, needsSignIn = true, grid = true),
    HISTORY("History", R.string.onetube_tab_history, needsSignIn = true, grid = true),
    PLAYLISTS("Playlists", R.string.onetube_tab_playlists, needsSignIn = true, grid = true),
    LIVE("Live", R.string.onetube_tab_live),
    MUSIC("Music", R.string.onetube_tab_music),
    GAMING("Gaming", R.string.onetube_tab_gaming),
    NEWS("News", R.string.onetube_tab_news),
    SPORTS("Sports", R.string.onetube_tab_sports),
    SHORTS("Shorts", R.string.onetube_tab_shorts, grid = true),
    CHANNELS("Channels", R.string.onetube_tab_channels, needsSignIn = true, grid = true)
}

data class YtUiState(
    val tab: YtTab = YtTab.HOME,
    val signedIn: Boolean = false,
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val rows: List<YtRow> = emptyList(),
    val grid: List<YtItem> = emptyList(),
    val canLoadMore: Boolean = false,
    /** Set while looking at a channel, playlist or search opened from a feed; Back returns to the feed. */
    val subTitle: String? = null
) {
    val isEmpty get() = rows.isEmpty() && grid.isEmpty()
}

/** A card's long-press menu: what it is, and what the menu has found out about it. */
data class YtItemMenu(
    val item: YtItem,
    val signedIn: Boolean = false,
    /** Whether the video's channel is subscribed, once it's known. */
    val subscribed: Boolean? = null,
    /** A feed card often arrives without its channel ID; the menu is looking it up. */
    val loadingChannel: Boolean = false,
    val playlists: List<YtPlaylistRow>? = null,
    val loadingPlaylists: Boolean = false,
    val busy: Boolean = false,
    /** A playlist card that is already in the pinned row on the YouTube page. */
    val pinned: Boolean = false,
    /** The playlist page this card was opened from, when it is one; lets the menu take the video back out. */
    val playlistId: String? = null,
    val message: String? = null
)

/** What the player needs to start a video. */
data class YtPlayable(
    val url: String,
    val title: String,
    val poster: String?,
    val videoId: String,
    val headers: Map<String, String> = emptyMap(),
    /** Whether this is a live stream; live uses VLC when it is the selected engine. */
    val isLive: Boolean = false,
    /** When this was looked up. YouTube's stream links stop working after a few hours. */
    val lookedUpAt: Long = android.os.SystemClock.elapsedRealtime()
) {
    /** Still safe to play from, without asking YouTube again. */
    val isFresh: Boolean get() = android.os.SystemClock.elapsedRealtime() - lookedUpAt < 20 * 60 * 1000L
}

/**
 * A card's identity: what the feed de-duplicates by, and what the feed's list uses as its
 * Compose key. Playlists go by title because the engine's two copies can differ in id.
 *
 * It must not depend on position. The Home rows are re-sorted as batches arrive, and a key that
 * moved with the position would hand a card's scroll position and focus to whatever replaced it.
 */
internal fun YtItem.uniqueKey(): String = cardKey(
    kind = kind,
    videoId = videoId,
    channelId = channelId,
    reloadPageKey = source.reloadPageKey,
    title = title
)

/** [YtItem.uniqueKey] without needing a whole engine item to work it out. */
internal fun cardKey(
    kind: YtKind,
    videoId: String?,
    channelId: String?,
    reloadPageKey: String?,
    title: String
): String = when (kind) {
    YtKind.PLAYLIST -> "p:" + title.trim().lowercase()
    YtKind.CHANNEL -> "c:" + (channelId ?: reloadPageKey ?: title)
    YtKind.VIDEO -> "v:" + (videoId ?: title)
}

/**
 * The YouTube section's data. Everything here is shown only inside the YouTube page; nothing is
 * handed to Home, Continue Watching or the library.
 */
@HiltViewModel
class YouTubeViewModel @Inject constructor(
    @ApplicationContext internal val context: Context,
    internal val playerSettingsDataStore: PlayerSettingsDataStore
) : ViewModel() {
    internal companion object {
        const val TAG = "YouTubeVM"
        const val MAX_CLIENT_SWITCHES = 5
        /** A single format lookup that takes longer than this is treated as stuck. */
        const val LOOKUP_TIMEOUT_MS = 30_000L
        /** Total time a video may spend switching clients before the user gets an error. */
        const val LOOKUP_BUDGET_MS = 75_000L
        const val PREFETCH_DELAY_MS = 1_000L
        const val MAX_CACHED = 24
        const val MAX_HISTORY = 50
        /** How much of a video counts as watched for hiding it. */
        const val WATCHED_PERCENT = 90
        /** A feed older than this is reloaded when the app comes back to OneTube. */
        const val FEED_MAX_AGE_MS = 60 * 60 * 1000L

        /**
         * Clients the engine marks as needing a proof-of-origin token. Their plain stream URLs come
         * back HTTP 403 in the player often enough that they are not worth trying for finished
         * videos. Live HLS from them is still used, since that path works.
         */
        val BROKEN_CLIENTS = setOf(
            "WEB", "WEB_CREATOR", "WEB_REMIX", "WEB_EMBEDDED_PLAYER", "MWEB",
            "ANDROID_VR", "iOS", "TVHTML5_SIMPLY_EMBEDDED_PLAYER"
        )
    }

    internal val _state = MutableStateFlow(YtUiState())
    val state: StateFlow<YtUiState> = _state.asStateFlow()

    internal val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    /** The video whose stream is being looked up right now, so the card can show a spinner. */
    internal val _resolving = MutableStateFlow<String?>(null)

    /** The card whose long-press menu is open. */
    internal val _menu = MutableStateFlow<YtItemMenu?>(null)
    val menu: StateFlow<YtItemMenu?> = _menu.asStateFlow()

    internal val service: com.liskovsoft.mediaserviceinterfaces.ServiceManager
        get() = YouTubeAccountScopes.engine(context, AccountScope.ONETUBE)
    internal val content: ContentService get() = service.contentService

    /** The page being shown: pages opened from it go on top, and Back takes them off. */
    internal class Page(val state: YtUiState, val group: MediaGroup?, val channelBlockOn: Boolean)
    internal val backStack = ArrayDeque<Page>()
    internal var currentGroup: MediaGroup? = null
    internal var loadJob: Job? = null
    /** When the feed last finished loading, used to refresh after the app has been away. */
    internal var lastFeedLoadedAt = 0L
    /** The nuTube page has asked for its feed (see ensureLoaded). */
    internal var feedRequested = false

    /**
     * Caption languages kept in YouTube's generated manifest. YouTube offers a translation for
     * every language it knows (often 150+), which ExoPlayer turns into a separate text track.
     * Only the subtitle preference, the device languages and English are kept; see
     * [YouTubeCaptionTracks]. Starts with the device languages so playback works before settings load.
     */
    internal val captionKeepLanguages = MutableStateFlow(YouTubeCaptionTracks.keepLanguages(null, null))

    val canGoBack: Boolean get() = backStack.isNotEmpty()

    // Each tab's last loaded page and when it loaded, so going back to a tab shows it at once.
    // Declared before init: init calls selectTab, which reads this map.
    internal val tabCache = mutableMapOf<YtTab, Pair<YtUiState, Long>>()

    // Declared before init, which registers it: new links when YouTube refuses the playing ones.
    private val streamRefreshSource = object : OneTubeStreamRefresh.Source {
        // The engine keeps the last video's links too; drop both, or the next lookup gets them back.
        override fun forget(videoId: String) {
            resolved.remove(videoId)
            runCatching { service.invalidatePlaybackCache() }
        }

        override suspend fun refresh(videoId: String): YtPlayable? {
            val old = resolved.remove(videoId)
            inflight.remove(videoId)?.cancel()
            runCatching { service.invalidatePlaybackCache() }
            return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { resolveBlocking(videoId, old?.title.orEmpty(), old?.poster) }
                    .onFailure { android.util.Log.w(TAG, "refresh $videoId failed", it) }
                    .getOrNull()
            }?.also { resolved[videoId] = it }
        }

        override suspend fun lookup(videoId: String): Result<YtPlayable> = lookupById(videoId, "", null).await()
    }

    override fun onCleared() {
        OneTubeStreamRefresh.unregister(streamRefreshSource)
        super.onCleared()
    }

    init {
        // Clear an old experiment flag: VLC's adaptive HLS path crashes on YouTube manifests.
        runCatching {
            service
            MediaServiceData.instance().setFormatEnabled(MediaServiceData.FORMATS_EXTENDED_HLS, false)
        }
        // No feed yet: Home and the player make this view model too (Continue Watching, Up Next) and must not pay
        // for a feed nobody sees. The nuTube page loads it (ensureLoaded).
        YouTubeContentRegion.apply(context)
        _state.value = YtUiState(tab = YouTubeSettings.lastTab(context))
        YouTubeMpdServer.attach(context.cacheDir)
        OneTubeStreamRefresh.register(streamRefreshSource)
        // Keep the caption keep-list in step with Playback > Subtitles. Reading the whole
        // settings flow is cheap here and avoids a DataStore read for every video lookup.
        viewModelScope.launch {
            runCatching {
                playerSettingsDataStore.playerSettings.collect { settings ->
                    val subtitle = settings.subtitleStyle
                    captionKeepLanguages.value = YouTubeCaptionTracks.keepLanguages(
                        preferred = subtitle.preferredLanguage,
                        secondary = subtitle.secondaryPreferredLanguage
                    )
                }
            }
        }
    }

    // ---- feeds ----

    /** The playlist shown on the current page, or null when the page is not a playlist. */
    internal var openedPlaylistId: String? = null

    internal val rowsLoading: MutableSet<MediaGroup> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** The videos of the channel highlighted in the Channels list, shown beside it. */
    data class ChannelPreview(
        val title: String = "",
        val items: List<YtItem> = emptyList(),
        val loading: Boolean = false,
        val canLoadMore: Boolean = false,
        internal val group: MediaGroup? = null
    )

    internal val _preview = MutableStateFlow(ChannelPreview())
    val preview: StateFlow<ChannelPreview> = _preview.asStateFlow()
    internal val previews = java.util.concurrent.ConcurrentHashMap<String, ChannelPreview>()
    internal var previewJob: Job? = null

    internal sealed interface Feed {
        data object Nothing : Feed
        class Rows(val rows: List<YtRow>) : Feed
        class Grid(val group: MediaGroup) : Feed
    }

    internal val deArrow = java.util.concurrent.ConcurrentHashMap<String, Pair<String?, String?>>()
    internal val deArrowAsked: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Feed filters apply everywhere except History, which is meant to show what you've watched. */
    internal var filtersOn = true
    /** Hidden channels are left out of feeds, but not out of that channel's own page. */
    internal var channelBlockOn = true
    internal var hiddenWords: List<String> = emptyList()
    internal var hiddenChannelIds: Set<String> = emptySet()

    internal val resolved = java.util.concurrent.ConcurrentHashMap<String, YtPlayable>()
    internal var prefetchJob: Job? = null
    internal var prefetchLookup: Deferred<Result<YtPlayable>>? = null
    internal var prefetchLookupId: String? = null
    internal val inflight = java.util.concurrent.ConcurrentHashMap<String, Deferred<Result<YtPlayable>>>()

    /** RxJava wraps the checked TimeoutException, so walk the cause chain. */
    internal fun Throwable.isLookupTimeout(): Boolean {
        var current: Throwable? = this
        while (current != null) {
            if (current is TimeoutException) return true
            current = current.cause
        }
        return false
    }

    /** What plays after the video that's on now: the rest of the list it was picked from, then YouTube's pick. */
    internal var queue: List<YtItem> = emptyList()
    internal val played = HashSet<String>()

    /** What will play after the video on now, once it's been picked. Shown as the "up next" card. */
    internal val _upNext = MutableStateFlow<YtItem?>(null)
    val upNext: StateFlow<YtItem?> = _upNext.asStateFlow()
    internal var upNextFor: String? = null

    /** Videos played in this session, most recent last, so Previous can walk back. */
    internal val history = ArrayDeque<YtItem>()

    /** Plays a video, or opens a channel or playlist. [onReady] runs on the main thread. */
    var lastPlayedVideoId: String? = null
        internal set

    internal val _suggestions = MutableStateFlow<List<String>>(emptyList())
    val suggestions: StateFlow<List<String>> = _suggestions.asStateFlow()
    internal var suggestJob: Job? = null
}
