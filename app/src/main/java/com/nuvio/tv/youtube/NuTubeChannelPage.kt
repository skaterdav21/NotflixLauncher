package com.nuvio.tv.youtube

import com.nuvio.tv.ui.screens.detail.heroActionRing
import com.nuvio.tv.ui.screens.detail.heroActionFocusInk
import com.nuvio.tv.ui.screens.detail.heroActionFocusFill
import com.nuvio.tv.ui.components.skinControlShape
import com.nuvio.tv.mobile.behindStatusBar
import com.nuvio.tv.ui.components.skinCard
import androidx.compose.foundation.background
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.tv.material3.IconButton
import androidx.tv.material3.IconButtonDefaults
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.liskovsoft.youtubeapi.community.ChannelPost
import com.liskovsoft.youtubeapi.community.ChannelTab
import com.liskovsoft.youtubeapi.community.YouTubeCommunity
import com.nuvio.tv.R
import com.nuvio.tv.mobile.mobileTap
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A channel's page header, as YouTube's TV app has one: its round picture, name and subscribers over a still of its
 * newest video, with Play and Subscribe. The engine's channel feed carries only the rows, so the picture, count and
 * whether you're subscribed come from the newest video's details, looked up once the rows are in.
 */
data class NuTubeChannel(
    val id: String,
    val name: String,
    val avatar: String? = null,
    val subscribers: String? = null,
    val subscribed: Boolean? = null,
    val busy: Boolean = false,
    /** "@handle", and "2.69M subscribers", "6.1K videos" in YouTube's own words. */
    val handle: String? = null,
    val facts: List<String> = emptyList(),
    val about: String? = null,
    val links: String? = null,
    /** The wide strip over its page. */
    val banner: String? = null,
    val verified: Boolean = false,
    /** Phone: the page's tabs beside Home, and the one open (null: Home). See NuTubeChannelTabs.kt. */
    val tabs: List<ChannelTab> = emptyList(),
    val tab: ChannelTab? = null,
    /** Home's rows, while another tab is open. */
    val homeRows: List<YtRow>? = null,
    val posts: List<ChannelPost> = emptyList(),
) {
    /** One line: the handle, subscribers and videos, or the subscribers alone until its page has answered. */
    val factsLine: String? get() = (listOfNotNull(handle) + facts).joinToString("  •  ").takeIf { it.isNotBlank() }
}

/** The whole 16:9 picture that a channel's strip is cut from, for a TV; the strip itself when its address has another form. */
internal fun wideBanner(strip: String): String = strip.replace(Regex("=w\\d+-fcrop64=1,[0-9a-fA-F]+"), "=w1920-fcrop64=1,00000000ffffffff")

/** So many of the channel's videos are asked for its picture and count. */
private const val DETAILS_ASKED = 5

/** Called as a channel page opens: shows its name straight away, then fills in the rest. */
internal fun YouTubeViewModel.loadChannelDetails(channelId: String, name: String, avatar: String? = null, subscribers: String? = null) {
    _state.update { it.copy(channel = NuTubeChannel(channelId, name, avatar = avatar, subscribers = subscribers)) }
    viewModelScope.launch {
        val about = withContext(Dispatchers.IO) {
            runCatching { YouTubeCommunity.about(channelId) }.onFailure { android.util.Log.w("NuTubeChannel", "no channel details", it) }.getOrNull()
        } ?: return@launch
        _state.update { s ->
            val c = s.channel?.takeIf { it.id == channelId } ?: return@update s
            s.copy(
                channel = c.copy(
                    handle = about.handle, facts = about.facts, about = about.description, links = about.links, banner = about.banner,
                    verified = about.verified, tabs = about.tabs, avatar = c.avatar ?: about.avatar
                )
            )
        }
    }
    viewModelScope.launch {
        // The rows arrive first; the page may also be left before they do.
        val rows = runCatching {
            _state.first { it.channel?.id != channelId || it.rows.isNotEmpty() || (!it.loading && it.isEmpty) }
        }.getOrNull() ?: return@launch
        if (rows.channel?.id != channelId) return@launch
        // A video made with another channel can be that channel's, with its picture and count: then the next one is asked.
        val videos = rows.rows.flatMap { it.items }.filter { it.kind == YtKind.VIDEO }.mapNotNull { it.videoId }.distinct().take(DETAILS_ASKED)
        val meta = withContext(Dispatchers.IO) {
            videos.firstNotNullOfOrNull { id ->
                runCatching { service.mediaItemService.getMetadata(id) }.getOrNull()?.takeIf { it.channelId == null || it.channelId == channelId }
            }
        } ?: return@launch
        _state.update { s ->
            val c = s.channel?.takeIf { it.id == channelId } ?: return@update s
            s.copy(
                channel = c.copy(
                    avatar = meta.authorImageUrl?.takeIf { it.isNotBlank() } ?: c.avatar,
                    subscribers = meta.subscriberCount?.let(::subscriberCountOnly) ?: c.subscribers,
                    subscribed = if (service.signInService.isSigned) meta.isSubscribed else null
                )
            )
        }
    }
}

/** The video the header's Play starts and whose still sits behind it: the first in the page's first row of videos. */
internal fun channelNewestVideo(state: YtUiState): YtItem? =
    state.rows.firstNotNullOfOrNull { row -> row.items.firstOrNull { it.kind == YtKind.VIDEO && it.videoId != null } }

/** Subscribe to the open channel, or leave it. */
internal fun YouTubeViewModel.toggleChannelSubscribe() {
    val channel = _state.value.channel ?: return
    val was = channel.subscribed ?: return
    if (channel.busy) return
    _state.update { s -> s.copy(channel = s.channel?.copy(busy = true)) }
    viewModelScope.launch {
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                val media = service.mediaItemService
                (if (was) media.unsubscribeObserve(channel.id) else media.subscribeObserve(channel.id))
                    .ignoreElements().blockingAwait()
            }.isSuccess
        }
        _state.update { s ->
            val c = s.channel?.takeIf { it.id == channel.id } ?: return@update s
            s.copy(channel = c.copy(busy = false, subscribed = if (ok) !was else c.subscribed))
        }
    }
}

/**
 * A channel's rows as shown. YouTube ends the page with a link to all the channel's videos ("Videos"), which arrives as
 * a channel with no picture, or as this same channel ([channelId]): it's left out, and its row when nothing else is in it.
 * The feed also often has the same videos twice ("Videos" and "New Uploads"); the second copy is dropped. Two rows are
 * the same when they start with the same videos.
 */
internal fun channelRows(rows: List<YtRow>, channelId: String): List<YtRow> {
    val seen = HashSet<List<String>>()
    return rows.mapNotNull { row ->
        val items = row.items.filterNot { it.kind == YtKind.CHANNEL && (it.thumbnail.isNullOrBlank() || it.channelId == channelId) }
        if (items.isEmpty() || !seen.add(items.take(6).map { it.videoId ?: it.title })) null
        else if (items.size == row.items.size) row
        else row.copy(items = items)
    }
}

/** The header at its tallest (a phone held upright), and the least its name and buttons fit in. */
private val CHANNEL_HEADER_MAX = 320.dp
private val CHANNEL_HEADER_MIN = 120.dp

/** Kept free under the first row of cards. */
private val CHANNEL_ROW_BOTTOM_ROOM = 24.dp

/** The channel header's height: what the page has left once the top line and the whole first row of cards are on it. */
@Composable
private fun rememberChannelHeaderHeight(pageInsets: Dp): Dp {
    val thumb = (rememberNuTubeCardWidth(pageInsets, inRow = true) - CARD_PADDING * 2) * 9f / 16f
    val type = MaterialTheme.typography
    val pageHeight = LocalWindowInfo.current.containerSize.height
    return with(LocalDensity.current) {
        // The row's title, then a card as ItemCard lays it out: the thumbnail, the title and two info lines.
        val row = type.titleMedium.lineHeight.toDp() + 2.dp + (FOCUS_ROOM + CARD_PADDING) * 2 + thumb + 12.dp +
            type.titleSmall.lineHeight.toDp() + type.labelMedium.lineHeight.toDp() * 2
        (pageHeight.toDp() - HEADER_TOP - HEADER_LINE - HEADER_GAP - row - CHANNEL_ROW_BOTTOM_ROOM)
            .coerceIn(CHANNEL_HEADER_MIN, CHANNEL_HEADER_MAX)
    }
}

/**
 * The newest video's still behind the top of a channel's page, from the very top of the screen (Search and your
 * profile sit on it) down past the header, fading into the page to the left, where the text is, and at the bottom,
 * where the rows start. It fades away once the rows are scrolled ([shown] false), as the header does.
 */
@Composable
internal fun NuTubeChannelBackdrop(state: YtUiState, shown: Boolean, height: Dp) {
    val newest = channelNewestVideo(state)
    val banner = state.channel?.banner?.let(::wideBanner)
    // Its own banner, or a still of its newest video when it has none.
    val thumbnail = newest?.thumbnail ?: banner ?: return
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(220), label = "channelBackdrop") // theme-check: ok: an animation's debug name, never shown
    val page = NuvioTheme.colors.Background
    Box(Modifier.fillMaxWidth().height(height).behindStatusBar().graphicsLayer { this.alpha = alpha }) {
        AsyncImage(
            // The biggest still YouTube keeps; older videos may not have it, then the card's own picture.
            model = banner ?: newest?.videoId?.let { "https://i.ytimg.com/vi/$it/maxresdefault.jpg" } ?: thumbnail,
            error = coil3.compose.rememberAsyncImagePainter(thumbnail),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.align(Alignment.TopEnd).fillMaxWidth(if (banner != null) 1f else 0.68f).fillMaxHeight()
        )
        Box(
            Modifier.fillMaxSize().background(
                // The banner runs on under the text, darker there.
                if (banner != null) Brush.horizontalGradient(0f to page.copy(alpha = 0.92f), 0.4f to page.copy(alpha = 0.8f), 0.62f to page.copy(alpha = 0.6f), 0.85f to page.copy(alpha = 0.1f), 1f to Color.Transparent)
                else Brush.horizontalGradient(0f to page, 0.32f to page, 0.55f to page.copy(alpha = 0.55f), 1f to Color.Transparent)
            )
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to page)))
    }
}

/**
 * A channel's header, the first thing in its page's list (it scrolls away with the rows, as Home's hero does):
 * its round picture, name and subscribers, the newest video's title, and the details page's buttons: Play (the
 * newest video), then round Subscribe and Pin buttons. The picture behind it is [NuTubeChannelBackdrop]; the
 * channel's own words take one line, and an info button opens all of them. With big cards the picture shrinks, then the
 * newest title goes, so the first row still fits under it.
 */
@Composable
internal fun NuTubeChannelHeader(
    channel: NuTubeChannel,
    state: YtUiState,
    viewModel: YouTubeViewModel,
    pageInsets: Dp,
    /** On the first button: the page opens on it, and Up from the rows comes here. */
    firstButton: FocusRequester,
    onPlay: (YtItem) -> Unit
) {
    val context = LocalContext.current
    val newest = channelNewestVideo(state)
    val height = rememberChannelHeaderHeight(pageInsets)
    val showNewest = height >= 180.dp
    // What's left of the height beside the buttons, the newest title and the gaps.
    val avatarSize = (height - if (showNewest) 116.dp else 80.dp).coerceIn(60.dp, 76.dp)
    var reading by androidx.compose.runtime.remember(channel.id) { androidx.compose.runtime.mutableStateOf(false) }
    if (reading) com.nuvio.tv.ui.components.SynopsisOverlay(channel.name, listOfNotNull(channel.about, channel.links).joinToString("\n\n")) { reading = false }
    val pinned = androidx.compose.runtime.remember(NuTubePinnedChannels.changes, channel.id) {
        NuTubePinnedChannels.isPinned(context, channel.id)
    }
    Column(
        Modifier.fillMaxWidth().padding(start = CARD_EDGE, end = CARD_EDGE, top = NuvioTheme.spacing.xs, bottom = NuvioTheme.spacing.lg),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)) {
            Box(Modifier.size(avatarSize).skinCard(CircleShape, NuvioTheme.colors.BackgroundCard)) {
                if (channel.avatar != null) {
                    AsyncImage(
                        model = channel.avatar,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    channel.name,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = NuvioTheme.colors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.spokenHeading()
                )
                (channel.factsLine ?: channel.subscribers?.let { stringResource(R.string.nutube_channel_subscriber_count, it) })?.let {
                    Text(it, style = MaterialTheme.typography.bodyLarge, color = NuvioTheme.colors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        val line = channel.about?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim() ?: newest?.let { stringResource(R.string.nutube_channel_newest, it.title) }
        if (line != null && showNewest) {
            Text(
                line,
                modifier = Modifier.fillMaxWidth(0.6f),
                style = MaterialTheme.typography.bodyLarge,
                color = NuvioTheme.colors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md), verticalAlignment = Alignment.CenterVertically) {
            if (newest != null) {
                // The details page's own Play button.
                com.nuvio.tv.ui.screens.detail.PlayButton(
                    text = stringResource(R.string.nutube_channel_play_newest),
                    onClick = { viewModel.openCard(newest, state.rows.first { newest in it.items }.items, onPlay) },
                    modifier = Modifier.weight(1f, fill = false), // As wide as a phone allows, with room for the two beside it
                    focusRequester = firstButton
                )
            }
            channel.subscribed?.let { subscribed ->
                ChannelIconButton(
                    if (subscribed) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone,
                    stringResource(if (subscribed) R.string.nutube_channel_subscribed else R.string.nutube_channel_subscribe),
                    selected = subscribed,
                    enabled = !channel.busy
                ) { viewModel.toggleChannelSubscribe() }
            }
            ChannelIconButton(
                if (pinned) Icons.Default.PushPin else Icons.Outlined.PushPin,
                stringResource(if (pinned) R.string.nutube_channel_pinned else R.string.nutube_channel_pin),
                selected = pinned,
                focus = if (newest == null) firstButton else null // Pin is always there
            ) { toggleChannelPin(context, channel) }
            if (channel.about != null) ChannelIconButton(
                Icons.Outlined.Info, stringResource(R.string.library_list_description_label), selected = false
            ) { reading = true }
        }
    }
}

/** Pins the channel to the top of nuTube, or takes it off, and says so. */
internal fun toggleChannelPin(context: android.content.Context, channel: NuTubeChannel) {
    val now = NuTubePinnedChannels.toggle(context, channel.id, channel.name)
    android.widget.Toast.makeText(
        context,
        if (now) R.string.nutube_channel_pinned_toast else R.string.nutube_channel_unpinned_toast,
        android.widget.Toast.LENGTH_SHORT
    ).show()
}

/** A round icon button, drawn as the details page's own (Library, Watched), beside its Play button. */
@Composable
private fun ChannelIconButton(
    icon: ImageVector,
    description: String,
    selected: Boolean,
    enabled: Boolean = true,
    focus: FocusRequester? = null,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(NuvioTheme.spacing.xxxl)
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .mobileTap(onClick = { if (enabled) onClick() })
            .semantics { contentDescription = description; this.selected = selected },
        colors = IconButtonDefaults.colors(
            containerColor = NuvioTheme.colors.BackgroundCard,
            focusedContainerColor = heroActionFocusFill(),
            contentColor = NuvioTheme.colors.TextPrimary,
            focusedContentColor = heroActionFocusInk()
        ),
        border = IconButtonDefaults.border(focusedBorder = heroActionRing()),
        shape = IconButtonDefaults.shape(shape = skinControlShape()),
        scale = IconButtonDefaults.scale(focusedScale = NuvioTheme.skin.parts.buttonLift)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
    }
}
