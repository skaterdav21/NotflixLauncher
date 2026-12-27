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
    /** A subscribed channel with videos you haven't seen yet (YouTube's dot). */
    val hasNew: Boolean = false,
    internal val source: MediaItem
)

data class YtRow(
    val title: String,
    val items: List<YtItem>,
    /** Where this row's next page comes from, so scrolling to its end can load more. */
    internal val group: MediaGroup? = null,
    val canLoadMore: Boolean = false,
    /** On the You page: the list of yours this is the start of. */
    val all: YtYours? = null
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
    // No Channels: Subscriptions lists your channels (YouTubeSettings.hiddenTabs moves people over).
    // No History or Playlists: Library has them (YouTubeSettings.tabNamed).
    HOME("Home", R.string.nutube_tab_home),
    SUBSCRIPTIONS("Subscriptions", R.string.nutube_tab_subscriptions, needsSignIn = true, grid = true),
    /** Your history, playlists and saved videos on one page (NuTubeLibrary.kt); on an upright phone it is the You page. */
    LIBRARY("Library", R.string.library_title, needsSignIn = true),
    LIVE("Live", R.string.nutube_tab_live),
    MUSIC("Music", R.string.nutube_tab_music),
    GAMING("Gaming", R.string.nutube_tab_gaming),
    NEWS("News", R.string.nutube_tab_news),
    SPORTS("Sports", R.string.nutube_tab_sports),
    SHORTS("Shorts", R.string.nutube_tab_shorts, grid = true)
}

/** The filter chips over search results, in the order they show. */
enum class YtSearchFilter(@StringRes val labelRes: Int) {
    ALL(R.string.nutube_search_all),
    VIDEOS(R.string.nutube_search_videos),
    CHANNELS(R.string.nutube_tab_channels),
    LIVE(R.string.nutube_tab_live),
    SHORTS(R.string.nutube_tab_shorts)
}

data class YtSearch(val query: String, val filter: YtSearchFilter = YtSearchFilter.ALL)

/** What YouTube's Subscriptions page has besides its newest-first videos. */
data class YtSubsPage(
    /** YouTube's own (translated) heading for [relevant], when it sent one. */
    val relevantTitle: String? = null,
    val relevant: List<YtItem> = emptyList(),
    val shorts: List<YtItem> = emptyList(),
    /** The channels YouTube lists first, then every channel A to Z. */
    val topChannels: List<YtItem> = emptyList(),
    val channels: List<YtItem> = emptyList()
)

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
    val subTitle: String? = null,
    /** On a channel's page: its header (NuTubeChannelPage.kt). */
    val channel: NuTubeChannel? = null,
    /** The Subscriptions page's rows and channel list; null on every other page. */
    val subs: YtSubsPage? = null,
    /** What was searched and which filter chip is picked, while the page is a search. */
    val search: YtSearch? = null,
    /** The page is an opened playlist: a video started from it plays on through it. */
    val isPlaylist: Boolean = false,
    /** A page of your own, opened from your picture or the bell (NuTubeYours.kt). */
    val yours: YtYours? = null
) {
    val isEmpty get() = rows.isEmpty() && grid.isEmpty() &&
        (subs == null || (subs.relevant.isEmpty() && subs.shorts.isEmpty() && subs.channels.isEmpty()))

    /** Everything in the page's grid is a Short, whatever the engine marks it as. */
    internal val shortsOnly get() = search?.filter == YtSearchFilter.SHORTS || (search == null && subTitle == null && tab == YtTab.SHORTS) ||
        channel?.tab?.kind == com.liskovsoft.youtubeapi.community.ChannelTab.Kind.SHORTS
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
    val message: String? = null,
    /** Opened on the History page (NuTubeHistoryMenu.kt). */
    val onHistory: Boolean = false,
    /** Opened with Save under a video: only your playlists. */
    val saving: Boolean = false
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
    /** Opened as a Short, so it plays in the Shorts player. */
    val isShorts: Boolean = false,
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
        /** Pages looked through for the next Short before giving up. */
        const val MAX_SHORTS_PAGES = 4
        /** How much of a video counts as watched for hiding it. */
        const val WATCHED_PERCENT = 90
        /** A feed older than this is reloaded when the app comes back to nuTube. */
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
        get() = YouTubeAccountScopes.engine(context, AccountScope.NUTUBE)
    internal val content: ContentService get() = service.contentService

    /** The page being shown: pages opened from it go on top, and Back takes them off. */
    internal class Page(
        val state: YtUiState,
        val group: MediaGroup?,
        val channelBlockOn: Boolean,
        /** Fork: the card that opened the next page, highlighted again on the way back. */
        val returnKey: String? = null,
        /** Loads this page again ([reloadPage]). */
        val reload: (() -> Unit)? = null
    )
    /** Fork: the card being opened, for the page [pushPage] saves. */
    internal var pendingReturnKey: String? = null
    /** The Home row of the card whose menu is open, for its Hide this row (NuTubePins.kt); null elsewhere. */
    internal var menuRowTitle: String? = null
    internal val backStack = ArrayDeque<Page>()
    /** The buttons under a phone's videos (NuTubeQuickActions.kt): what was liked, and whose comments are open. */
    internal val likes = QuickLikes()
    internal val commentsOf = MutableStateFlow<YtItem?>(null)
    /** The bell has something new (NuTubeYours.kt), and when it was last looked for. */
    internal val bellNew = MutableStateFlow(false)
    internal var bellCheckedAt = 0L
    internal var currentGroup: MediaGroup? = null
    internal var loadJob: Job? = null
    /** Loads the page being shown again, for its Try again; null after going back to an earlier page. */
    internal var reloadPage: (() -> Unit)? = null
    /** When the feed last finished loading, used to refresh after the app has been away. */
    internal var lastFeedLoadedAt = 0L
    /** The page was pulled down and loads again (NuTubePullRefresh.kt), and when that last brought new videos. */
    internal val refreshing = MutableStateFlow(false)
    internal val refreshedAt = MutableStateFlow(0L)
    /** The nuTube page has asked for its feed (see ensureLoaded). */
    internal var feedRequested = false
    /** A video was played since the page last loaded (YouTubeAfterWatching). */
    internal var watchedSinceLoad = false
    /** Long-press menu lookups started while OK is still held, by video id (YouTubeMenuWarmup). */
    internal val menuWarmups = java.util.concurrent.ConcurrentHashMap<String, MenuWarmup>()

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
    private val streamRefreshSource = object : NuTubeStreamRefresh.Source {
        // The engine keeps the last video's links too; drop both, or the next lookup gets them back.
        override fun forget(videoId: String) {
            resolved.remove(videoId)
            runCatching { service.invalidateFormatCache() }
        }

        override suspend fun refresh(videoId: String): YtPlayable? {
            val old = resolved.remove(videoId)
            inflight.remove(videoId)?.cancel()
            runCatching { service.invalidateFormatCache() }
            return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { resolveBlocking(videoId, old?.title.orEmpty(), old?.poster) }
                    .onFailure { android.util.Log.w(TAG, "refresh $videoId failed", it) }
                    .getOrNull()
            }?.also { resolved[videoId] = it }
        }

        override suspend fun lookup(videoId: String): Result<YtPlayable> = lookupById(videoId, "", null).await()

        override suspend fun downloadChoices(videoId: String): List<YtDownloadChoice> = this@YouTubeViewModel.downloadChoices(videoId)
    }

    override fun onCleared() {
        NuTubeStreamRefresh.unregister(streamRefreshSource)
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
        NuTubeStreamRefresh.register(streamRefreshSource)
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
        val failed: Boolean = false,
        internal val group: MediaGroup? = null
    )

    internal val _preview = MutableStateFlow(ChannelPreview())
    val preview: StateFlow<ChannelPreview> = _preview.asStateFlow()
    internal val previews = java.util.concurrent.ConcurrentHashMap<String, ChannelPreview>()
    internal var previewJob: Job? = null

    internal sealed interface Feed {
        data object Nothing : Feed
        class Rows(val rows: List<YtRow>) : Feed
        class Grid(val group: MediaGroup, val subs: YtSubsPage? = null) : Feed
    }

    internal val deArrow = java.util.concurrent.ConcurrentHashMap<String, Pair<String?, String?>>()
    internal val deArrowAsked: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Feed filters apply everywhere except History, which is meant to show what you've watched. */
    internal var filtersOn = true
    /** Hidden channels are left out of feeds, but not out of that channel's own page. */
    internal var channelBlockOn = true
    internal var hiddenWords: List<String> = emptyList()
    internal var hiddenChannelIds: Set<String> = emptySet()
    /** The card to take the highlight once the one it was on is taken off the page (YouTubeCardRefocus.kt). */
    val refocusKey = MutableStateFlow<String?>(null)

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

    /** The playlist a video was started from, for Previous and Next; empty when it came from anywhere else. */
    internal var playlist: List<YtItem> = emptyList()

    /** What will play after the video on now, once it's been picked. Shown as the "up next" card. */
    internal val _upNext = MutableStateFlow<YtItem?>(null)
    val upNext: StateFlow<YtItem?> = _upNext.asStateFlow()
    internal var upNextFor: String? = null
    /** What the queue had next when that was picked (NuTubeQueue.kt). */
    internal var upNextQueued: String? = null

    /** What plays next, once its stream is found: (the video on now, the one after it). Shorts load it early. */
    internal val _nextReady = MutableStateFlow<Pair<String, YtPlayable>?>(null)
    val nextReady: StateFlow<Pair<String, YtPlayable>?> = _nextReady.asStateFlow()

    /** The Short on screen in the Shorts player (ShortsPlayer.kt), or null when it's closed. */
    internal val _short = MutableStateFlow<YtPlayable?>(null)
    val short: StateFlow<YtPlayable?> = _short.asStateFlow()

    /** Videos opened as Shorts, so what plays after one is another Short. */
    internal val shortIds: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    /** Where the list a video was opened from goes on (its row's or page's next page), for Shorts. */
    internal var queueGroup: MediaGroup? = null
    /** That list is all Shorts (the Shorts tab, a Shorts row). */
    internal var queueAllShorts = false
    /** YouTube's own Shorts feed has already been added after the list ran out. */
    internal var queueUsedShortsFeed = false

    /** Videos played in this session, most recent last, so Previous can walk back. */
    internal val history = ArrayDeque<YtItem>()

    /** Plays a video, or opens a channel or playlist. [onReady] runs on the main thread. */
    var lastPlayedVideoId: String? = null
        internal set

    internal val _suggestions = MutableStateFlow<List<String>>(emptyList())
    val suggestions: StateFlow<List<String>> = _suggestions.asStateFlow()
    internal var suggestJob: Job? = null
}
