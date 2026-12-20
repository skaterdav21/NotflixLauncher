package com.nuvio.tv.youtube

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.theme.NuvioTheme
import androidx.tv.material3.MaterialTheme
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import coil3.compose.AsyncImage
import com.nuvio.tv.R

private enum class PanelMode { HOME, PLAYLISTS, COMMENTS, REPLIES }

// Drawn as Nuvio draws its player side panels (ChaptersSidePanel): an elevated panel, Nuvio cards, the focus ring.
private val RowBg: Color @Composable get() = NuvioTheme.colors.BackgroundCard
private val RowFocusedBg: Color @Composable get() = NuvioTheme.colors.FocusBackground
private val TextMain: Color @Composable get() = NuvioTheme.colors.TextPrimary
private val TextMuted: Color @Composable get() = NuvioTheme.colors.TextSecondary
private val RowShape: RoundedCornerShape @Composable get() = RoundedCornerShape(NuvioTheme.radii.xl)
@Composable private fun focusBorder(focused: Boolean): BorderStroke =
    if (focused) NuvioTheme.focusRing.border(NuvioTheme.spacing.xxs) else BorderStroke(NuvioTheme.spacing.xxs, Color.Transparent)

/** One row in the panel's lists. */
private class PanelEntry(
    val title: String,
    val detail: String?,
    val titleLines: Int = 2,
    val thumbnail: String? = null,
    val extraDetail: String? = null,
    /** A comment's author and time: shown small above [title], in the compact comment style. */
    val author: String? = null,
    /** Holding OK on the row, when it has something to do for that. */
    val onLongClick: (() -> Unit)? = null,
    val onClick: () -> Unit = {}
)

/**
 * The OneTube sheet over the player: comments, replies and playlists, rising from the bottom of the screen.
 * The video's actions live in the player controls. Back goes up a level, then closes the sheet.
 */
@Composable
fun BoxScope.YouTubePlayerPanel(
    videoId: String,
    viewModel: YouTubePlayerViewModel,
    onClose: () -> Unit,
    /** Up from the top of the related list: back to the video, with its controls showing. */
    onReturnToVideo: () -> Unit = onClose,
    onOpenChannel: (channelId: String, name: String) -> Unit,
    onPlayVideo: (YtItem) -> Unit = {},
    onSeekTo: (Long) -> Unit = {},
    /** Opened with Down: show chapters and recommendations first, not the action list. */
    startWithRecommendations: Boolean = false,
    /** Opened by the player's Comments button: show the comments list first. */
    startInComments: Boolean = false,
    /** Opened by the player's Save to playlist button: show the playlists first. */
    startInPlaylists: Boolean = false,
    /** 0 = video at full screen, 1 = recommendations fill the screen. */
    scrollFraction: Float = 0f,
    onScrollFractionChange: (Float) -> Unit = {}
) {
    val state by viewModel.state.collectAsState()
    // Frosted copy of the video behind the panel, taken once when it opens.
    var mode by remember(videoId, startWithRecommendations, startInComments, startInPlaylists) {
        mutableStateOf(
            when {
                startInComments -> PanelMode.COMMENTS
                startInPlaylists -> PanelMode.PLAYLISTS
                startWithRecommendations -> PanelMode.HOME
                else -> PanelMode.COMMENTS
            }
        )
    }
    // Where you were in the comments, so coming back from a comment's replies lands on it.
    var commentsIndex by remember { mutableIntStateOf(0) }
    var replyingTo by remember { mutableStateOf<YtComment?>(null) }

    LaunchedEffect(videoId) {
        viewModel.load(videoId)
        if (startInComments) viewModel.loadComments()
        if (startInPlaylists) viewModel.loadPlaylists()
        if (com.nuvio.tv.ui.screens.player.YouTubePageScrollUi.ENABLED) {
            viewModel.loadRelated()
        }
    }
    // One Back press moves one level: replies → comments → the panel's main page → closed.
    val goBack: () -> Unit = {
        when (mode) {
            PanelMode.REPLIES -> {
                viewModel.clearReplies()
                mode = PanelMode.COMMENTS
            }
            PanelMode.COMMENTS, PanelMode.PLAYLISTS, PanelMode.HOME -> onClose()
        }
    }
    BackHandler { goBack() }

    val panelLayout = if (mode == PanelMode.HOME) {
        // Sized to its content at the bottom, so the video stays visible above it.
        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .clip(RoundedCornerShape(topStart = NuvioTheme.spacing.lg, topEnd = NuvioTheme.spacing.lg))
    } else {
        // Nuvio's side panel on the right, so the video stays visible on the left.
        Modifier
            .align(Alignment.CenterEnd)
            .fillMaxHeight()
            .width(520.dp)
            .clip(RoundedCornerShape(topStart = NuvioTheme.spacing.lg, bottomStart = NuvioTheme.spacing.lg))
    }
    Box(
        panelLayout
            .background(NuvioTheme.colors.BackgroundElevated)
            // Taking Back on the panel itself, before the activity's back dispatcher, is what makes
            // one press move one level while the panel has the remote.
            .onPreviewKeyEvent { e ->
                if (e.key != Key.Back && e.key != Key.Escape) return@onPreviewKeyEvent false
                // Move one level on the press, and swallow the release too so the activity's back
                // callback can't count the same press a second time.
                if (e.type == KeyEventType.KeyDown) goBack()
                true
            }
    ) {
        if (mode == PanelMode.HOME) {
            val info = state.info
            // One fluid move: the page rises from below while the video and its controls scroll up.
            var started by remember { mutableStateOf(false) }
            val pageScroll by animateFloatAsState(
                targetValue = if (started) scrollFraction else 0f,
                animationSpec = tween(460),
                label = "youtube-page-scroll"
            )
            val rootFocus = remember { FocusRequester() }
            val firstItemFocus = remember { FocusRequester() }
            val upToVideo = remember { FocusRequester() }
            LaunchedEffect(Unit) { started = true }
            // Focus goes straight onto the first card, so the remote can move down through the list. It is
            // asked again when the cards arrive, because the first one isn't on screen until then.
            LaunchedEffect(info?.chapters?.size, state.related.size) {
                runCatching { firstItemFocus.requestFocus() }
                    .onFailure { runCatching { rootFocus.requestFocus() } }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer { translationY = (1f - pageScroll) * size.height }
                    .focusRequester(rootFocus)
                    .focusable()
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        // Fades in from the video above, so the list reads as a continuation of the page.
                        .padding(horizontal = NuvioTheme.spacing.xl, vertical = NuvioTheme.spacing.lg)
                ) {
                    // A hairline above the list: Up from its top row lands here, which returns to the video.
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .focusRequester(upToVideo)
                            .focusable()
                            .onFocusChanged { if (it.isFocused) onReturnToVideo() }
                    )
                    RecommendationsContent(
                        title = info?.title.orEmpty(),
                        chapters = info?.chapters.orEmpty(),
                        chapterThumbnails = info?.chapterThumbnails.orEmpty(),
                        related = state.related,
                        loading = state.loading || state.relatedLoading,
                        firstItemFocusRequester = firstItemFocus,
                        firstItemUpFocusRequester = upToVideo,
                        onUpFromTop = onReturnToVideo,
                        onSeekTo = { startMs ->
                            onSeekTo(startMs)
                            onClose()
                        },
                        onOpenChannel = { item ->
                            item.channelId?.let { onOpenChannel(it, item.title) }
                        },
                        onPlayVideo = onPlayVideo
                    )
                }
            }
        } else {
            Column(Modifier.fillMaxSize().padding(NuvioTheme.spacing.lg), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
                val info = state.info

            // The heading for this level. The list below it is always there, so it always owns the remote.
            when (mode) {
                PanelMode.HOME -> Text(stringResource(R.string.onetube_chapters_recommendations), style = MaterialTheme.typography.headlineSmall, color = TextMain)
                PanelMode.PLAYLISTS -> Text(stringResource(R.string.onetube_save_to_playlist), style = MaterialTheme.typography.headlineSmall, color = TextMain)
                PanelMode.COMMENTS -> Text(stringResource(R.string.onetube_comments), style = MaterialTheme.typography.headlineSmall, color = TextMain)
                PanelMode.REPLIES -> {
                    Text(stringResource(R.string.onetube_replies), style = MaterialTheme.typography.headlineSmall, color = TextMain)
                    replyingTo?.let {
                        Text(
                            "${it.author}: ${it.text}",
                            style = MaterialTheme.typography.bodySmall, color = TextMuted, maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            val busy = when (mode) {
                PanelMode.HOME -> state.loading && info == null || state.relatedLoading && state.related.isEmpty()
                PanelMode.PLAYLISTS -> state.playlists == null
                PanelMode.COMMENTS -> state.commentsLoading && state.comments.isEmpty()
                PanelMode.REPLIES -> state.repliesLoading && state.replies.isEmpty()
            }

            val entries: List<PanelEntry> = when (mode) {
                PanelMode.HOME -> buildList {
                    val chapters = info?.chapters.orEmpty()
                    if (chapters.isEmpty() && state.related.isEmpty() && !state.relatedLoading) {
                        add(PanelEntry(stringResource(R.string.onetube_no_chapters), null))
                    }
                    if (chapters.isNotEmpty()) {
                        add(PanelEntry(stringResource(R.string.onetube_chapters_label), null))
                        chapters.forEach { (title, startMs) ->
                            add(PanelEntry(title, formatChapterTime(startMs)) {
                                onSeekTo(startMs)
                                onClose()
                            })
                        }
                    }
                    add(PanelEntry(stringResource(R.string.onetube_related_videos), null))
                    state.related.forEach { item ->
                        add(PanelEntry(
                            title = item.title,
                            detail = item.author,
                            extraDetail = listOfNotNull(item.meta, item.postTime, item.badge).distinct().joinToString("  ·  ").takeIf { it.isNotBlank() },
                            thumbnail = item.thumbnail,
                            onClick = { onPlayVideo(item) }
                        ))
                    }
                }
                PanelMode.PLAYLISTS -> state.playlists.orEmpty().map { row ->
                    PanelEntry(if (row.contains) "${row.title}   ✓" else row.title, null) { viewModel.togglePlaylist(row) }
                }
                PanelMode.COMMENTS -> state.comments.map { c ->
                    PanelEntry(
                        title = c.text,
                        author = listOfNotNull(c.author, c.published).joinToString("  ·  "),
                        detail = listOfNotNull(
                            "Liked  ✓".takeIf { c.liked },
                            c.likes?.let { "$it likes" },
                            c.replyCount?.let { if (c.replyKey == null) null else if (it.any { ch -> ch.isLetter() }) it else "$it replies" }
                        ).joinToString("  ·  "),
                        titleLines = 5,
                        // Hold OK to like a comment (or take the like back), the way SmartTube does.
                        onLongClick = { viewModel.toggleCommentLike(c) },
                        onClick = {
                            // A comment with replies opens them; the list keeps its place for the way back.
                            val key = c.replyKey
                            if (key != null) {
                                replyingTo = c
                                mode = PanelMode.REPLIES
                                viewModel.loadReplies(key)
                            }
                        }
                    )
                }
                PanelMode.REPLIES -> state.replies.map { c ->
                    PanelEntry(
                        title = c.text,
                        author = listOfNotNull(c.author, c.published).joinToString("  ·  "),
                        detail = c.likes?.let { "$it likes" },
                        titleLines = 5
                    )
                }
            }

            // The list, with its spinner and empty message laid over it: in the column above the list they pushed the
            // sort bar down each time a page of comments started loading.
            Box(Modifier.weight(1f).fillMaxWidth()) {
            if (!busy && entries.isEmpty()) {
                Text(
                    when (mode) {
                        PanelMode.HOME -> if (state.relatedLoading) stringResource(R.string.onetube_loading_recommendations) else stringResource(R.string.onetube_no_chapters)
                        PanelMode.PLAYLISTS -> stringResource(R.string.onetube_no_playlists)
                        PanelMode.COMMENTS -> stringResource(R.string.onetube_no_comments)
                        PanelMode.REPLIES -> stringResource(R.string.onetube_no_replies)
                    },
                    style = MaterialTheme.typography.bodyMedium, color = TextMuted
                )
            }

            // A fresh list for each level; the comments list starts where you left it.
            key(mode) {
                NavigableList(
                    entries = entries,
                    modifier = Modifier.fillMaxSize(),
                    startAt = if (mode == PanelMode.COMMENTS) commentsIndex else 0,
                    onSelectedChange = { if (mode == PanelMode.COMMENTS) commentsIndex = it },
                    header = if (mode == PanelMode.COMMENTS) {
                        { focused -> SortBar(sort = state.commentsSort, focused = focused) }
                    } else null,
                    onHeaderStep = { delta ->
                        val next = (state.commentsSort + delta).coerceIn(0, 1)
                        if (next != state.commentsSort) {
                            commentsIndex = 0
                            viewModel.loadComments(newest = next == 1)
                        }
                    },
                    onNearEnd = {
                        when (mode) {
                            PanelMode.COMMENTS -> if (state.canLoadMoreComments) viewModel.loadMoreComments()
                            PanelMode.REPLIES -> if (state.canLoadMoreReplies) viewModel.loadMoreReplies()
                            else -> Unit
                        }
                    }
                )
            }
            if (busy) Box(Modifier.fillMaxSize(), Alignment.Center) { LoadingIndicator() }
            }

            state.message?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = NuvioTheme.colors.Warning)
            }
            if (mode == PanelMode.COMMENTS && entries.isNotEmpty()) {
                Text(
                    if (state.signedIn) stringResource(com.nuvio.tv.mobile.touchHint(R.string.onetube_hold_ok_like, R.string.onetube_hold_like_touch)) else stringResource(R.string.onetube_sign_in_like_comments),
                    style = MaterialTheme.typography.bodySmall, color = TextMuted
                )
            }
            }
        }
    }
}

@Composable
private fun RecommendationsContent(
    title: String,
    chapters: List<Pair<String, Long>>,
    chapterThumbnails: Map<Long, String>,
    related: List<YtItem>,
    loading: Boolean,
    firstItemFocusRequester: FocusRequester,
    firstItemUpFocusRequester: FocusRequester? = null,
    onUpFromTop: () -> Unit = {},
    onSeekTo: (Long) -> Unit,
    onOpenChannel: (YtItem) -> Unit,
    onPlayVideo: (YtItem) -> Unit
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = title.ifBlank { stringResource(R.string.onetube_up_next) },
                style = MaterialTheme.typography.headlineSmall,
                color = TextMain,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(stringResource(R.string.onetube_back_return), style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }

        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (chapters.isNotEmpty()) {
                item {
                    Text(stringResource(R.string.onetube_chapters), style = MaterialTheme.typography.titleSmall, color = TextMain)
                }
                item {
                    LazyRow(contentPadding = CARD_ROW_ROOM, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(chapters.size) { index ->
                            val (chapterTitle, startMs) = chapters[index]
                            RecommendationCard(
                                title = chapterTitle,
                                detail = "",
                                badge = formatChapterTime(startMs),
                                thumbnail = chapterThumbnails[startMs],
                                focusRequester = if (index == 0) firstItemFocusRequester else null,
                                upFocusRequester = if (index == 0) firstItemUpFocusRequester else null,
                                onUpFromTop = onUpFromTop,
                                onClick = { onSeekTo(startMs) }
                            )
                        }
                    }
                }
            }

            item {
                Text(stringResource(R.string.onetube_related_suggestions), style = MaterialTheme.typography.titleSmall, color = TextMain)
            }
            if (related.isEmpty() && loading) {
                item { Text(stringResource(R.string.onetube_loading_recommendations), style = MaterialTheme.typography.bodySmall, color = TextMuted) }
            } else if (related.isEmpty()) {
                item { Text(stringResource(R.string.onetube_no_recommendations), style = MaterialTheme.typography.bodySmall, color = TextMuted) }
            } else {
                item {
                    LazyRow(contentPadding = CARD_ROW_ROOM, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(related.size) { index ->
                            val item = related[index]
                            val focusRequester = if (chapters.isEmpty() && index == 0) firstItemFocusRequester else null
                            val upFocusRequester = if (chapters.isEmpty() && index == 0) firstItemUpFocusRequester else null
                            if (item.kind == YtKind.CHANNEL) {
                                ChannelRecommendationCard(
                                    channel = item,
                                    focusRequester = focusRequester,
                                    upFocusRequester = upFocusRequester,
                                    onUpFromTop = onUpFromTop,
                                    onClick = { onOpenChannel(item) }
                                )
                            } else {
                                RecommendationCard(
                                    title = item.title,
                                    detail = item.author.orEmpty(),
                                    badge = item.badge,
                                    thumbnail = item.thumbnail,
                                    focusRequester = focusRequester,
                                    upFocusRequester = upFocusRequester,
                                    onUpFromTop = onUpFromTop,
                                    onClick = { onPlayVideo(item) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecommendationCard(
    title: String,
    detail: String,
    thumbnail: String?,
    /** The duration (or a chapter's start), drawn on the thumbnail. */
    badge: String? = null,
    focusRequester: FocusRequester?,
    upFocusRequester: FocusRequester? = null,
    onUpFromTop: () -> Unit = {},
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focusModifier = if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier
    Column(
        modifier = Modifier
            .then(focusModifier)
            .then(if (upFocusRequester != null) Modifier.focusProperties { up = upFocusRequester } else Modifier)
            // Up from a top-row card closes the sheet directly. Focus search was losing the hairline
            // target and dropping focus onto the player controls.
            .then(if (upFocusRequester != null) Modifier.onPreviewKeyEvent { e ->
                if (e.key == Key.DirectionUp) {
                    if (e.type == KeyEventType.KeyDown) onUpFromTop()
                    true
                } else {
                    false
                }
            } else Modifier)
            .width(220.dp)
            .clip(RowShape)
            .background(if (focused) RowFocusedBg else RowBg)
            .border(focusBorder(focused), RowShape)
            // The focused card grows a little, so it's clear where the remote is.
            .graphicsLayer {
                val scale = if (focused) 1.06f else 1f
                scaleX = scale
                scaleY = scale
            }
            // No ripple or dim: the selection border is the focus indication.
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(NuvioTheme.colors.SurfaceVariant)
        ) {
            if (!thumbnail.isNullOrBlank()) {
                AsyncImage(
                    model = thumbnail,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            if (!badge.isNullOrBlank()) {
                Text(
                    badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = NuvioTheme.colors.TextPrimary,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(NuvioTheme.radii.sm))
                        .background(NuvioTheme.colors.Background.copy(alpha = 0.8f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        // Two title lines and a detail line on every card, so a row's cards are all the same height.
        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = TextMain, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ChannelRecommendationCard(
    channel: YtItem,
    focusRequester: FocusRequester?,
    upFocusRequester: FocusRequester? = null,
    onUpFromTop: () -> Unit = {},
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focusModifier = if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier
    Column(
        modifier = Modifier
            .then(focusModifier)
            .then(if (upFocusRequester != null) Modifier.focusProperties { up = upFocusRequester } else Modifier)
            // Up from a top-row card closes the sheet directly. Focus search was losing the hairline
            // target and dropping focus onto the player controls.
            .then(if (upFocusRequester != null) Modifier.onPreviewKeyEvent { e ->
                if (e.key == Key.DirectionUp) {
                    if (e.type == KeyEventType.KeyDown) onUpFromTop()
                    true
                } else {
                    false
                }
            } else Modifier)
            .width(220.dp)
            .clip(RowShape)
            .background(if (focused) RowFocusedBg else RowBg)
            .border(focusBorder(focused), RowShape)
            // The focused card grows a little, so it's clear where the remote is.
            .graphicsLayer {
                val scale = if (focused) 1.06f else 1f
                scaleX = scale
                scaleY = scale
            }
            // No ripple or dim: the selection border is the focus indication.
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(92.dp)
                .background(NuvioTheme.colors.SurfaceVariant)
        ) {
            if (!channel.thumbnail.isNullOrBlank()) {
                AsyncImage(
                    model = channel.thumbnail,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Text(
                stringResource(R.string.onetube_channel_tag),
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.75f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp)) {
            Text(channel.title, style = MaterialTheme.typography.bodyMedium, color = TextMain, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val detail = channel.author ?: channel.meta
            if (!detail.isNullOrBlank()) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Room around a row of cards, so the highlighted one can grow without its edges being cut off by the row. */
private val CARD_ROW_ROOM = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 10.dp)

private fun formatChapterTime(timeMs: Long): String {
    val totalSeconds = (timeMs / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) "%d:%02d:%02d".format(hours, minutes, seconds)
    else "%d:%02d".format(minutes, seconds)
}

/** The "Top / Newest" choice above the comments, like the one on the YouTube page. */
@Composable
private fun SortBar(sort: Int, focused: Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RowShape)
            .border(focusBorder(focused), RowShape)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(stringResource(R.string.onetube_sort_by), style = MaterialTheme.typography.bodySmall, color = TextMuted)
        listOf(stringResource(R.string.onetube_top), stringResource(R.string.onetube_newest)).forEachIndexed { index, label ->
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = if (index == sort) NuvioTheme.colors.OnSecondary else TextMain,
                modifier = Modifier
                    .clip(RoundedCornerShape(NuvioTheme.radii.xl))
                    .background(if (index == sort) NuvioTheme.colors.Secondary else RowBg)
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            )
        }
        if (focused && com.nuvio.tv.mobile.keyHintsShown) Text(stringResource(R.string.onetube_switch_hint), style = MaterialTheme.typography.bodySmall, color = TextMuted)
    }
}

/**
 * A list that handles the remote itself. Up and Down move a highlight and scroll it into view, OK presses
 * the highlighted row, and Left and Right do nothing. Focus never leaves the list, so scrolling a long list
 * can't drop you back onto the player's controls; Back is how you leave.
 *
 * With a [header], Up from the first row moves onto it; there, Left and Right call [onHeaderStep] and Down
 * goes back to the list.
 */
@Composable
private fun NavigableList(
    entries: List<PanelEntry>,
    modifier: Modifier = Modifier,
    startAt: Int = 0,
    onSelectedChange: (Int) -> Unit = {},
    header: (@Composable (focused: Boolean) -> Unit)? = null,
    onHeaderStep: (Int) -> Unit = {},
    onNearEnd: () -> Unit = {}
) {
    val listState = rememberLazyListState()
    val focus = remember { FocusRequester() }
    var selected by remember { mutableIntStateOf(startAt.coerceAtLeast(0)) }
    var onHeader by remember { mutableStateOf(false) }
    // OK is held down on a row (and whether that already counted as a long press).
    var pressed by remember { mutableStateOf(false) }
    var longFired by remember { mutableStateOf(false) }

    // This list keeps the remote for as long as it's showing.
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    // A list that gets shorter can't leave the highlight past its end.
    LaunchedEffect(entries.size) {
        if (selected > entries.lastIndex) selected = entries.lastIndex.coerceAtLeast(0)
    }
    LaunchedEffect(selected) { onSelectedChange(selected) }
    // Bring the highlighted row into view, only when it isn't already fully visible.
    LaunchedEffect(selected, entries.size) {
        if (entries.isEmpty()) return@LaunchedEffect
        val info = listState.layoutInfo
        val row = info.visibleItemsInfo.firstOrNull { it.index == selected }
        val fullyVisible = row != null && row.offset >= 0 && row.offset + row.size <= info.viewportEndOffset
        if (!fullyVisible) listState.animateScrollToItem(selected)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { e ->
                // OK presses the row when it's let go; holding it (long press) does the row's other action, if
                // it has one. A release with no press seen here (the press opened this list) is ignored.
                if (e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter) {
                    if (e.type == KeyEventType.KeyDown) {
                        if (e.nativeKeyEvent.repeatCount == 0) {
                            pressed = true
                            longFired = false
                        } else if (pressed && !longFired && !onHeader) {
                            entries.getOrNull(selected)?.onLongClick?.let { onLong ->
                                longFired = true
                                onLong()
                            }
                        }
                    } else if (e.type == KeyEventType.KeyUp) {
                        if (pressed && !longFired && !onHeader) entries.getOrNull(selected)?.onClick?.invoke()
                        pressed = false
                        longFired = false
                    }
                    return@onPreviewKeyEvent true
                }
                val handled = when (e.key) {
                    Key.DirectionDown, Key.DirectionUp, Key.DirectionLeft, Key.DirectionRight -> true
                    else -> false
                }
                if (handled && e.type == KeyEventType.KeyDown) {
                    when (e.key) {
                        Key.DirectionDown -> {
                            if (onHeader) {
                                onHeader = false
                            } else {
                                if (selected < entries.lastIndex) selected += 1
                                if (selected >= entries.lastIndex - 2) onNearEnd()
                            }
                        }
                        Key.DirectionUp -> {
                            if (!onHeader) {
                                if (selected > 0) selected -= 1 else if (header != null) onHeader = true
                            }
                        }
                        Key.DirectionLeft -> if (onHeader) onHeaderStep(-1)
                        Key.DirectionRight -> if (onHeader) onHeaderStep(1)
                        else -> Unit
                    }
                }
                handled
            },
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        header?.invoke(onHeader)
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(if (entries.firstOrNull()?.author != null) 2.dp else 8.dp)
        ) {
            itemsIndexed(entries) { index, entry ->
                val isSelected = index == selected && !onHeader
                if (entry.author != null) {
                    CommentRow(entry, isSelected)
                    return@itemsIndexed
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RowShape)
                        .background(if (isSelected) RowFocusedBg else RowBg)
                        .border(focusBorder(isSelected), RowShape)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!entry.thumbnail.isNullOrBlank()) {
                        AsyncImage(
                            model = entry.thumbnail,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .width(124.dp)
                                .height(70.dp)
                                .clip(RoundedCornerShape(NuvioTheme.radii.md))
                                .background(NuvioTheme.colors.SurfaceVariant)
                        )
                    }
                    Column(
                        Modifier
                            .weight(1f)
                            .padding(horizontal = if (entry.thumbnail.isNullOrBlank()) 6.dp else 0.dp, vertical = 3.dp)
                    ) {
                        Text(entry.title, style = MaterialTheme.typography.bodyLarge, color = TextMain, maxLines = entry.titleLines, overflow = TextOverflow.Ellipsis)
                        if (!entry.detail.isNullOrBlank()) {
                            Text(entry.detail, style = MaterialTheme.typography.bodySmall, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (!entry.extraDetail.isNullOrBlank()) {
                            Text(entry.extraDetail, style = MaterialTheme.typography.bodySmall, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

/** A comment as SmartTube lists it: no card, just the author and time, the text, then likes and replies. */
@Composable
private fun CommentRow(entry: PanelEntry, selected: Boolean) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RowShape)
            .background(if (selected) RowFocusedBg else Color.Transparent)
            .border(focusBorder(selected), RowShape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(entry.author.orEmpty(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(entry.title, style = MaterialTheme.typography.bodyMedium, color = TextMain, maxLines = entry.titleLines, overflow = TextOverflow.Ellipsis)
        if (!entry.detail.isNullOrBlank()) {
            Text(entry.detail, style = MaterialTheme.typography.labelSmall, color = TextMuted, maxLines = 1)
        }
    }
}
