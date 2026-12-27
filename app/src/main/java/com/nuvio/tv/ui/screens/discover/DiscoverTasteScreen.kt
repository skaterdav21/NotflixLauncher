@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.discover

import com.nuvio.tv.ui.components.rowEdgeFade
import com.nuvio.tv.ui.components.knownToMenu
import com.nuvio.tv.ui.components.NuvioPageTop
import androidx.compose.foundation.layout.RowScope
import com.nuvio.tv.ui.components.NuvioTile
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.tv.material3.Icon
import com.nuvio.tv.mobile.mobilePageScroll
import com.nuvio.tv.ui.components.NuvioTab
import com.nuvio.tv.ui.components.skinCard
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.core.image.sizedHomeArtworkUrl
import com.nuvio.tv.core.discover.DISCOVER_TASTE_MIN_TITLES
import com.nuvio.tv.core.discover.DiscoverSlices
import com.nuvio.tv.core.discover.DiscoverTastePerson
import com.nuvio.tv.core.discover.DiscoverTasteSummary
import com.nuvio.tv.domain.model.DiscoverPick
import com.nuvio.tv.domain.model.DiscoverRating
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.discover.DiscoverRateChip
import com.nuvio.tv.ui.discover.DiscoverRatingIcon
import com.nuvio.tv.ui.components.ProfileAvatarCircle
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.youtube.tabStripEdgeFade
import java.util.Locale

private val POSTER_TALLEST = 210.dp
private val POSTER_TALLEST_TABLET = 380.dp
private val FACE_NAME_ROOM = 40.dp
private val FACE_SMALLEST = 56.dp
private val FACE_SLOT = 84.dp
private val PHONE_ROW = 146.dp
private val PHONE_PICTURE_CLEAR = 104.dp
private val LEARN_HEIGHT = 104.dp
private val LEARN_BUTTONS = 440.dp
private const val LEARN_FILL = .55f
private val STATS_BAR = 46.dp
private const val SOFTER_BAR = .55f
private const val STATS_BAR_FILL = .32f
private const val BACKDROP_WIDTH = 500
private const val POSTER_IMAGE_WIDTH = 342

private fun genreRes(key: String): Int? = DiscoverSlices.byId("genre_$key")?.titleRes?.takeIf { it != 0 }

@Composable
internal fun genreName(key: String): String? = genreRes(key)?.let { stringResource(it) }

@Composable
internal fun countryName(code: String): String = remember(code) { Locale("", code).displayCountry }

@Composable
internal fun decadeName(key: String): String = stringResource(R.string.discover_slice_decade, key)

internal const val DISCOVER_ROW_TITLES = "titles"
internal const val DISCOVER_ROW_DIRECTORS = "directors"
internal const val DISCOVER_ROW_ACTORS = "actors"

/** Your Taste: what it has learnt in a sentence, what shapes the picks, a title to rate, and the way to Your Stats. */
@Composable
internal fun DiscoverTastePage(
    state: DiscoverTasteState,
    viewModel: DiscoverTasteViewModel,
    focus: (String) -> Modifier,
    entry: (String) -> FocusRequester,
    onOpenTitle: (String, String) -> Unit,
    onOpenPerson: (Int, String, Boolean) -> Unit,
    onThumbs: () -> Unit,
    onStartFresh: () -> Unit,
    onStats: () -> Unit,
    modifier: Modifier
) {
    val phone = com.nuvio.tv.mobile.rememberIsCompact()
    // A tablet sideways is taller than a TV: the title stands freer there and the posters grow.
    val tablet = !phone && com.nuvio.tv.mobile.rememberIsPhoneDevice()
    val edge = Modifier.padding(DiscoverRowRoom)
    val nudge = state.nudge?.takeIf { state.profile.settings.ratingsEnabled }
    // Answering the last one takes the card away, and the highlight with it.
    var answered by remember { mutableStateOf(false) }
    LaunchedEffect(nudge == null) {
        if (nudge == null && answered) entry(TASTE_ROW_KEY + shownRow(state, viewModel.rowShown.value)).requestFocusAfterFrames()
        answered = false
    }
    Column(modifier.mobilePageScroll(), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
        // Upright, the picture has the top of the page and everything else stands at the bottom, down to Your Stats.
        if (com.nuvio.tv.mobile.rememberIsMobileView()) {
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.height(PHONE_PICTURE_CLEAR)) // A small phone scrolls rather than have words over a face
        }
        val first = if (state.profile.settings.ratingsEnabled) TASTE_THUMBS_KEY else TASTE_FRESH_KEY
        val tidy: @Composable () -> Unit = {
            if (state.thumbs > 0) Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
                val back = Modifier.focusProperties { start = entry(TASTE_ROW_KEY + DISCOVER_ROW_ACTORS) }
                if (first == TASTE_THUMBS_KEY) NuvioTab(stringResource(R.string.discover_taste_thumbs, state.thumbs), false, onThumbs, back.then(focus(TASTE_THUMBS_KEY)), lift = false)
                NuvioTab(stringResource(R.string.discover_taste_start_fresh), false, onStartFresh, (if (first == TASTE_FRESH_KEY) back else Modifier).then(focus(TASTE_FRESH_KEY)), lift = false)
            }
        }
        DiscoverTasteHead(state, edge.padding(top = if (phone) NuvioTheme.spacing.md else if (tablet) NuvioTheme.spacing.xxl else NuvioTheme.spacing.lg), atEnd = if (phone) null else ({ tidy() }))
        val row = shownRow(state, viewModel.rowShown.collectAsState().value)
        DiscoverShapingTabs(row, viewModel::showRow, focus, phone, after = entry(first).takeIf { state.thumbs > 0 }, tidy)
        // The pictures take the height that is left, whatever the size of the text around them.
        BoxWithConstraints(if (phone) Modifier.height(PHONE_ROW) else Modifier.weight(1f)) {
            // Straight down from the first picture lies the bar: the title to rate comes first.
            val down = nudge?.let { entry(TASTE_LEARN_KEY) }
            val room = maxHeight - NuvioTheme.spacing.xs * 2
            val tall = room.coerceAtMost(POSTER_TALLEST)
            val poster = room.coerceAtMost(if (tablet) POSTER_TALLEST_TABLET else POSTER_TALLEST)
            val titles = rememberLazyListState()
            when (row) {
                DISCOVER_ROW_DIRECTORS -> DiscoverFaceRow(state.summary.directors, tall, down, focus, onOpenPerson)
                DISCOVER_ROW_ACTORS -> DiscoverFaceRow(state.summary.actors, tall, down, focus, onOpenPerson)
                else -> LazyRow(
                    state = titles,
                    modifier = Modifier.rowEdgeFade(titles, DiscoverFocusRoom).discoverRowBounds(down = down),
                    contentPadding = PaddingValues(start = DiscoverFocusRoom, end = DiscoverEndRoom, top = NuvioTheme.spacing.xs, bottom = NuvioTheme.spacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
                ) {
                    items(state.shaping, key = { it.id }) { title ->
                        DiscoverPosterTile(title, poster / 1.5f, onClick = { onOpenTitle(title.id, title.type) }, modifier = focus("taste_title_${title.id}"))
                    }
                }
            }
        }
        if (nudge != null) Box(edge) {
            DiscoverLearn(
                nudge,
                first = focus(TASTE_LEARN_KEY),
                onRate = { answered = true; viewModel.rate(nudge, it) },
                onSkip = { answered = true; viewModel.skip(nudge) }
            )
        }
        if (state.watchedCount > 0) DiscoverStatsBar(onStats, edge.padding(top = NuvioTheme.spacing.xs).then(focus(TASTE_STATS_KEY)).focusProperties { if (nudge != null) up = entry(TASTE_LEARN_KEY) })
    }
}

internal const val TASTE_STATS_KEY = "taste_stats"
private const val TASTE_LEARN_KEY = "taste_learn"
private const val TASTE_ROW_KEY = "taste_row_"
private const val TASTE_THUMBS_KEY = "taste_thumbs"
private const val TASTE_FRESH_KEY = "taste_fresh"

private fun shownRow(state: DiscoverTasteState, chosen: TasteRowChoice?): String =
    when (val row = chosen?.takeIf { it.profileId == state.profile.profileId }?.row ?: state.profile.settings.tasteRow) {
        DISCOVER_ROW_DIRECTORS, DISCOVER_ROW_ACTORS -> row
        else -> if (state.shaping.isEmpty()) DISCOVER_ROW_DIRECTORS else DISCOVER_ROW_TITLES
    }

@Composable
private fun DiscoverTasteHead(state: DiscoverTasteState, modifier: Modifier, atEnd: (@Composable RowScope.() -> Unit)?) {
    val working = state.working
    val few = state.titlesUsed < DISCOVER_TASTE_MIN_TITLES
    val line = when {
        working -> stringResource(R.string.discover_taste_working, state.done, state.total)
        few -> stringResource(R.string.discover_taste_new_sub)
        else -> null
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)) {
        NuvioPageTop(stringResource(if (few && !working) R.string.discover_taste_new else R.string.discover_your_taste), subtitle = line, actions = atEnd)
        if (working) DiscoverTrack(state.done.toFloat() / state.total.coerceAtLeast(1), Modifier.fillMaxWidth(.4f))
        if (line == null) DiscoverArtLabel(tasteLine(state.summary), state.summary.backdrops.firstOrNull())
    }
}

/** What they mostly watch, in a few words: "Comedy • Drama • 2010s • 2020s". */
@Composable
private fun tasteLine(summary: DiscoverTasteSummary): String =
    (summary.genres.mapNotNull { genreName(it.key) }.take(2) + summary.topDecades.map { decadeName(it) }).joinToString(" • ")

/** What the row under it shows: the heading and its three choices on one line, or one above the other on a phone, with [tidy] behind them. */
@Composable
private fun DiscoverShapingTabs(
    row: String,
    onRow: (String) -> Unit,
    focus: (String) -> Modifier,
    phone: Boolean,
    after: FocusRequester?,
    tidy: @Composable () -> Unit
) {
    val gap = Arrangement.spacedBy(NuvioTheme.spacing.sm)
    val heading: @Composable () -> Unit = {
        Text(
            stringResource(R.string.discover_taste_shaping_short), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            color = NuvioTheme.colors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
    val tabs: @Composable () -> Unit = {
        listOf(
            DISCOVER_ROW_TITLES to R.string.discover_taste_titles,
            DISCOVER_ROW_DIRECTORS to R.string.discover_taste_directors,
            DISCOVER_ROW_ACTORS to R.string.discover_taste_actors
        ).forEach { (key, label) ->
            val show = { if (row != key) onRow(key) }
            val onwards = if (key == DISCOVER_ROW_ACTORS && after != null) Modifier.focusProperties { end = after } else Modifier
            NuvioTab(stringResource(label), row == key, show, onwards.then(focus(TASTE_ROW_KEY + key)).onFocusChanged { if (it.isFocused) show() }, lift = false)
        }
    }
    if (phone) Column(verticalArrangement = gap) {
        Box(Modifier.padding(DiscoverRowRoom).padding(top = NuvioTheme.spacing.md)) { heading() }
        val scroll = rememberScrollState()
        // clip-check: ok: its tabs keep their size when highlighted (lift = false)
        Row(Modifier.fillMaxWidth().tabStripEdgeFade(scroll).horizontalScroll(scroll).padding(DiscoverRowRoom), horizontalArrangement = gap) {
            tabs()
            tidy()
        }
    } else Row(
        Modifier.fillMaxWidth().padding(DiscoverRowRoom).padding(top = NuvioTheme.spacing.lg),
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg),
        verticalAlignment = Alignment.CenterVertically
    ) {
        heading()
        // Long names scroll here before they run off the page.
        // clip-check: ok: its tabs keep their size when highlighted (lift = false)
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = gap) { tabs() }
    }
}

/** The way to Your Stats: pressing it, or Down once more. */
@Composable
private fun DiscoverStatsBar(onOpen: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(NuvioTheme.radii.lg)
    val open by rememberUpdatedState(onOpen)
    Card(
        onClick = onOpen,
        modifier = modifier.knownToMenu().fillMaxWidth().height(STATS_BAR).onKeyEvent {
            if (it.type != KeyEventType.KeyDown || it.key != Key.DirectionDown) return@onKeyEvent false
            // A held Down stops here; it takes a press of its own to go on.
            if (it.nativeKeyEvent.repeatCount == 0) open()
            true
        },
        shape = CardDefaults.shape(shape),
        scale = CardDefaults.scale(focusedScale = 1f),
        colors = discoverCardColors(NuvioTheme.colors.Secondary.copy(alpha = STATS_BAR_FILL), NuvioTheme.colors.TextPrimary),
        border = discoverCardBorder(shape)
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = NuvioTheme.spacing.lg),
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.BarChart, null, Modifier.size(NuvioTheme.spacing.xl))
            Text(stringResource(R.string.discover_stats_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(stringResource(R.string.discover_stats_sub), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (com.nuvio.tv.mobile.keyHintsShown) Text(stringResource(R.string.discover_stats_press_down), style = MaterialTheme.typography.labelLarge, maxLines = 1)
            Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(NuvioTheme.spacing.xl))
        }
    }
}

@Composable
private fun DiscoverPosterTile(title: DiscoverShapingTitle, width: Dp, onClick: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(NuvioTheme.radii.md)
    NuvioTile(
        onClick = onClick,
        modifier = modifier
            .size(width = width, height = width * 1.5f),
        shape = shape
    ) {
        Box(Modifier.fillMaxSize()) {
            AsyncImage(
                model = title.poster?.let { sizedHomeArtworkUrl(it, POSTER_IMAGE_WIDTH) },
                contentDescription = title.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            title.rating?.let { thumb ->
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(NuvioTheme.spacing.xs)
                        .background(NuvioTheme.colors.Background.copy(alpha = .72f), RoundedCornerShape(NuvioTheme.radii.full))
                        .padding(horizontal = NuvioTheme.spacing.xs, vertical = NuvioTheme.spacing.xxs)
                ) { DiscoverRatingIcon(thumb, 14.dp) }
            }
        }
    }
}

@Composable
private fun DiscoverFaceRow(people: List<DiscoverTastePerson>, height: Dp, down: FocusRequester?, focus: (String) -> Modifier, onOpen: (Int, String, Boolean) -> Unit) {
    val size = (height - FACE_NAME_ROOM).coerceAtLeast(FACE_SMALLEST)
    val slot = size.coerceAtLeast(FACE_SLOT)
    val list = rememberLazyListState()
    LazyRow(
        state = list,
        modifier = Modifier.rowEdgeFade(list, DiscoverFocusRoom).discoverRowBounds(down = down),
        contentPadding = PaddingValues(start = DiscoverFocusRoom, end = DiscoverEndRoom, top = NuvioTheme.spacing.xs, bottom = NuvioTheme.spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)
    ) {
        items(people, key = { it.id }) { person ->
            DiscoverFace(person, size, slot, onClick = { onOpen(person.id, person.name, person.crew) }, modifier = focus("taste_person_${person.id}"))
        }
    }
}

/** The question before starting over. */
@Composable
internal fun DiscoverTasteDialogs(
    viewModel: DiscoverTasteViewModel,
    thumbs: Int,
    confirmFresh: Boolean,
    onCloseFresh: () -> Unit,
    onFresh: () -> Unit
) {
    if (confirmFresh) {
        val cancel = remember { FocusRequester() }
        NuvioDialog(
            onDismiss = onCloseFresh,
            title = stringResource(R.string.discover_fresh_title),
            subtitle = pluralStringResource(R.plurals.discover_fresh_body, thumbs, thumbs)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
                DiscoverChip(stringResource(R.string.discover_cancel), onClick = onCloseFresh, modifier = Modifier.weight(1f).focusRequester(cancel))
                DiscoverChip(
                    stringResource(R.string.discover_taste_start_fresh),
                    onClick = {
                        onCloseFresh()
                        viewModel.startFresh()
                        onFresh()
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        LaunchedEffect(Unit) { cancel.requestFocusAfterFrames() }
    }
}

@Composable
private fun DiscoverFace(person: DiscoverTastePerson, size: Dp, slot: Dp, onClick: () -> Unit, modifier: Modifier) {
    val facePlaceholder = "#%06X".format(NuvioTheme.colors.BackgroundElevated.toArgb() and 0xFFFFFF)
    Column(Modifier.width(slot), horizontalAlignment = Alignment.CenterHorizontally) {
        NuvioTile(
            onClick = onClick,
            modifier = modifier.size(size),
            shape = CircleShape,
            fill = Color.Transparent
        ) {
            ProfileAvatarCircle(name = person.name, colorHex = facePlaceholder, size = size, avatarImageUrl = person.photo)
        }
        Spacer(Modifier.height(NuvioTheme.spacing.xxs))
        Text(person.name, style = MaterialTheme.typography.labelMedium, color = NuvioTheme.colors.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
private fun DiscoverLearn(
    pick: DiscoverPick,
    first: Modifier,
    onRate: (DiscoverRating) -> Unit,
    onSkip: () -> Unit
) {
    val shape = RoundedCornerShape(NuvioTheme.radii.md)
    val gap = Arrangement.spacedBy(NuvioTheme.spacing.sm)
    val fill = NuvioTheme.colors.BackgroundCard.let { it.copy(alpha = it.alpha * LEARN_FILL) }
    // Two by two, all as wide as the longest needs, so a long name or another language keeps its room beside them.
    val answers: @Composable (Modifier) -> Unit = { modifier ->
        val rate: @Composable (DiscoverRating, Modifier) -> Unit = { rating, room -> DiscoverRateChip(rating, selected = false, onClick = { onRate(rating) }, modifier = room) }
        Column(modifier, verticalArrangement = gap) {
            Row(horizontalArrangement = gap) {
                rate(DiscoverRating.NOT_FOR_ME, Modifier.weight(1f).then(first))
                rate(DiscoverRating.LIKE, Modifier.weight(1f))
            }
            Row(horizontalArrangement = gap) {
                rate(DiscoverRating.LOVE, Modifier.weight(1f))
                DiscoverChip(stringResource(R.string.discover_taste_not_seen), onClick = onSkip, modifier = Modifier.weight(1f))
            }
        }
    }
    if (com.nuvio.tv.mobile.rememberIsMobileView()) {
        Column(Modifier.fillMaxWidth().skinCard(shape, fill).padding(NuvioTheme.spacing.md), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
            Text(stringResource(R.string.discover_taste_seen, pick.name), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = NuvioTheme.colors.TextPrimary)
            Text(stringResource(R.string.discover_taste_learn_sub), style = discoverReadingStyle(), color = NuvioTheme.colors.TextSecondary)
            answers(Modifier.fillMaxWidth())
        }
        return
    }
    Row(Modifier.fillMaxWidth().height(LEARN_HEIGHT).skinCard(shape, fill), verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(
            model = (pick.backdrop ?: pick.poster)?.let { sizedHomeArtworkUrl(it, BACKDROP_WIDTH) },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.width(LEARN_HEIGHT * 16f / 9f).fillMaxHeight()
        )
        Column(Modifier.weight(1f).padding(horizontal = NuvioTheme.spacing.lg), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)) {
            Text(stringResource(R.string.discover_taste_seen, pick.name), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = NuvioTheme.colors.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.discover_taste_learn_sub), style = MaterialTheme.typography.bodySmall, color = NuvioTheme.colors.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        answers(Modifier.padding(end = NuvioTheme.spacing.md).widthIn(max = LEARN_BUTTONS).width(IntrinsicSize.Max))
    }
}

@Composable
internal fun DiscoverTrack(share: Float, modifier: Modifier, strongest: Boolean = true) {
    val shape = RoundedCornerShape(NuvioTheme.radii.full)
    Box(modifier.height(NuvioTheme.spacing.sm).background(NuvioTheme.colors.TextPrimary.copy(alpha = .12f), shape)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(share.coerceIn(0f, 1f)).alpha(if (strongest) 1f else SOFTER_BAR).background(NuvioTheme.colors.Secondary, shape))
    }
}
