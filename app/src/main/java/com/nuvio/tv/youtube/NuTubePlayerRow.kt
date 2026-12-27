package com.nuvio.tv.youtube

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import com.nuvio.tv.ui.theme.NuvioTheme

/** Other videos for the row under a nuTube video's buttons, and what picking one does. */
class NuTubePlayerRowSource(
    val videos: List<YtItem>,
    val onLoad: () -> Unit,
    /** The same videos and more, row by row, for the page Down opens (NuTubeRelatedPage.kt). */
    val rows: List<YtRow> = emptyList(),
    val onLoadMore: (YtRow) -> Unit = {},
    val onPlay: (YtItem) -> Unit
)

/** Set round the player of a nuTube video; null for everything else it plays. */
val LocalNuTubePlayerRow = staticCompositionLocalOf<NuTubePlayerRowSource?> { null }

/** What of the player's related list goes in the row: videos only, a channel has no place among them. */
internal fun playerRowVideos(related: List<YtItem>): List<YtItem> = related.filter { it.kind == YtKind.VIDEO && it.videoId != null }

/**
 * TV: more videos under the player's buttons, as YouTube has them. Their tops peek over the edge of the screen; Down
 * from the buttons brings the row up, and it is gone through with the remote while the video plays on. Up goes back,
 * Down once more opens the whole page of them.
 */
@Composable
internal fun NuTubePlayerRow(source: NuTubePlayerRowSource, firstCard: FocusRequester, buttons: FocusRequester, onFocused: () -> Unit) {
    LaunchedEffect(Unit) { source.onLoad() }
    if (source.videos.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<YtItem?>(null) }
    var page by remember { mutableStateOf(false) }
    if (page) NuTubeRelatedPage(source, onFocused) { page = false }
    menuFor?.let { NuTubeQueueMenu(it) { menuFor = null } }
    val height by animateDpAsState(if (open) OPEN_HEIGHT else PEEK_HEIGHT, tween(260), label = "moreVideos") // theme-check: ok: an animation label, not shown
    // Closed, the highlighted button's name stands over the row.
    val over by animateDpAsState(if (open) 0.dp else NAME_ROOM, tween(260), label = "moreVideosOver") // theme-check: ok: an animation label, not shown
    // The controls keep this much free under them; the row runs on through it to the edge of the screen.
    val under = NuvioTheme.spacing.xl
    Box(
        Modifier.fillMaxWidth()
            .layout { measurable, constraints ->
                // As wide as the controls and the cards' room to grow, so the first card starts where the seek bar does.
                val side = ROOM.roundToPx()
                val row = measurable.measure(constraints.copy(minWidth = 0, maxWidth = constraints.maxWidth + side * 2))
                layout(constraints.maxWidth, (row.height - under.roundToPx()).coerceAtLeast(0)) { row.place(-side, 0) }
            }
            .padding(top = over)
            .height(height).clipToBounds()
            .onFocusChanged { open = it.hasFocus }
    ) {
        LazyRow(
            Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true),
            contentPadding = PaddingValues(horizontal = ROOM, vertical = ROOM),
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)
        ) {
            itemsIndexed(source.videos, key = { _, it -> it.uniqueKey() }) { i, item ->
                Box(Modifier.onFocusChanged { if (it.hasFocus) onFocused() }.onDownKey { if (source.rows.isNotEmpty()) page = true }) {
                    RecommendationCard(
                        title = item.title,
                        detail = cardInfoLines(item).toList().filterNot { it.isNullOrBlank() }.joinToString("  ·  "),
                        thumbnail = item.thumbnail, badge = item.badge,
                        onHold = { menuFor = item }.takeIf { NuTubeQueue.canHold(item) },
                        focusRequester = firstCard.takeIf { i == 0 },
                        upFocusRequester = buttons, onUpFromTop = { runCatching { buttons.requestFocus() } },
                        width = CARD_WIDTH,
                        onClick = { source.onPlay(item) }
                    )
                }
            }
        }
    }
}

private val CARD_WIDTH = 268.dp
/** Room for the highlighted card to grow. */
private val ROOM = 12.dp
private val NAME_ROOM = 14.dp
/** The tops of the cards; and a whole card: its picture, two title lines and one more. */
private val PEEK_HEIGHT = 64.dp
private val OPEN_HEIGHT = 262.dp
