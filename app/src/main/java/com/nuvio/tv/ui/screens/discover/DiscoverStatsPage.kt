@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.discover

import com.nuvio.tv.ui.components.NuvioPageTop
import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.core.discover.DISCOVER_STATS_GENRE_TITLES
import com.nuvio.tv.core.discover.DiscoverStats
import com.nuvio.tv.core.discover.DiscoverStatsGenre
import com.nuvio.tv.core.discover.DiscoverStatsMonth
import com.nuvio.tv.core.discover.DiscoverStatsSpan
import com.nuvio.tv.core.discover.DiscoverStatsTitle
import com.nuvio.tv.core.discover.DiscoverTasteBar
import com.nuvio.tv.core.image.sizedHomeArtworkUrl
import com.nuvio.tv.domain.model.DiscoverRating
import com.nuvio.tv.mobile.besideMenuPill
import com.nuvio.tv.ui.components.NUVIO_SUB_TAB_HEIGHT
import com.nuvio.tv.ui.components.NuvioSubTab
import com.nuvio.tv.ui.components.NuvioTabSurface
import com.nuvio.tv.ui.components.skinCard
import com.nuvio.tv.ui.discover.DiscoverRatingIcon
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.tryRequestFocus
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private const val SPAN_KEY = "span_"
private const val GENRE_KEY = "genre_"
private const val THUMB_KEY = "thumb_"
private const val SEE_MORE_KEY = "see_more"
private const val OTHER_GENRES = "else"
private const val DAYS = 7
private const val COUNTRIES = 3
private const val SHOWS = 4
private const val DECADE_SLOTS = 6
private const val SOFTER_BAR = .55f
private const val PICTURE_WIDTH = 342
private const val MIDDLE_SHARE = 1.72f
private val GENRE_LIST = 250.dp
private val GENRE_BAR = 42.dp
private val GENRE_PERCENT = 38.dp
private val GENRE_ROW = 25.dp
private val SHOW_PICTURE = 56.dp
private val SHOW_PICTURE_LARGE = 96.dp
private val STRIP = 14.dp
private val SPLIT = 8.dp
private val SPLIT_NARROWEST = 150.dp
private val SPLIT_NARROWEST_PAIRS = 220.dp
private val CALENDAR = 236.dp
private val CALENDAR_LARGE = 340.dp
private val PAIRS_NARROWEST = 540.dp
private val PAIRS_SHORTEST = 720.dp
private val TV_SHORTEST = 500.dp
private val ROOMY = 600.dp
private val PHONE_CALENDAR = 300.dp
private val PHONE_PANEL = 210.dp
private val PHONE_CARD = 170.dp

private fun DiscoverStatsGenre.key() = GENRE_KEY + (genre?.toString() ?: OTHER_GENRES)

@Composable
@ReadOnlyComposable
private fun locale(): Locale = LocalConfiguration.current.locales[0]

/** The accent for the strongest genre, paler for each one after it, and grey for the rest taken together. */
@Composable
@ReadOnlyComposable
private fun genreShade(index: Int, other: Boolean): Color =
    if (other) NuvioTheme.colors.TextPrimary.copy(alpha = .28f) else NuvioTheme.colors.Secondary.copy(alpha = (1f - index * .13f).coerceAtLeast(.25f))

/**
 * Your Stats, the page under Your Taste. [place] is the key of what was last highlighted, kept by the caller so coming
 * back from another page lands there again.
 */
@Composable
internal fun DiscoverStatsPage(
    state: DiscoverTasteState,
    stats: DiscoverStats?,
    span: DiscoverStatsSpan,
    place: String?,
    onPlace: (String) -> Unit,
    onSpan: (DiscoverStatsSpan) -> Unit,
    onSeeMore: (Int) -> Unit,
    onLeaveOut: (Int) -> Unit,
    onThumbs: () -> Unit,
    onBack: () -> Unit
) {
    val requesters = remember { HashMap<String, FocusRequester>() }
    val entry = { key: String -> requesters.getOrPut(key) { FocusRequester() } }
    val focus = { key: String -> Modifier.focusRequester(entry(key)).onFocusChanged { if (it.isFocused) onPlace(key) } }
    var chosen by remember { mutableStateOf(place?.takeIf { it.startsWith(GENRE_KEY) }) }
    val genres = stats?.genres.orEmpty()
    val shown = genres.firstOrNull { it.key() == chosen } ?: genres.firstOrNull()

    LaunchedEffect(stats != null) {
        if (stats == null) return@LaunchedEffect
        val wanted = listOfNotNull(place, shown?.key(), SPAN_KEY + span.name)
        wanted.firstOrNull { it in requesters && entry(it).requestFocusAfterFrames() }
    }

    val compact = com.nuvio.tv.mobile.rememberIsCompact()
    val touch = com.nuvio.tv.mobile.rememberIsPhoneDevice()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Wide enough for two cards beside each other: every card fits on the one page. A phone upright stacks them.
        val phone = compact && maxWidth < PAIRS_NARROWEST
        val pairs = compact && !phone
        // A tablet sideways is taller than a TV: what is small there grows into it.
        val roomy = !compact && maxHeight >= ROOMY
        val shortest = if (pairs) PAIRS_SHORTEST else TV_SHORTEST
        val room = when {
            phone -> Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            touch && maxHeight < shortest -> Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).height(shortest)
            else -> Modifier.fillMaxSize()
        }
        Column(room, verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
            StatsHeader(span, focus, onSpan, onBack)
            if (stats == null) return@Column
            if (stats.titles == 0) {
                Box(if (phone) Modifier.fillMaxWidth().height(PHONE_CARD) else Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.discover_stats_none), style = MaterialTheme.typography.titleMedium, color = NuvioTheme.colors.TextSecondary)
                }
                return@Column
            }
            StatsTotals(state, stats, compact, focus, onThumbs)
            val dna: @Composable (Modifier) -> Unit = { modifier ->
                StatsCard(R.string.discover_stats_dna, modifier, R.string.discover_stats_dna_sub) {
                    GenreStrip(genres)
                    val list: @Composable (Modifier) -> Unit = { room ->
                        GenreList(genres, shown, room, phone, if (touch) GENRE_ROW * 1.5f else GENRE_ROW, up = entry(SPAN_KEY + span.name), focus = focus, onChoose = { chosen = it.key() }, onPress = {
                            chosen = it.key()
                            if (it.genre != null && !phone) entry(SEE_MORE_KEY).tryRequestFocus()
                        })
                    }
                    val panel: @Composable (Modifier) -> Unit = { room ->
                        if (shown != null) GenrePanel(
                            shown, room,
                            leftOut = shown.genre in state.profile.settings.leaveOutGenres,
                            back = entry(shown.key()),
                            seeMore = focus(SEE_MORE_KEY),
                            onSeeMore = onSeeMore,
                            onLeaveOut = onLeaveOut
                        )
                    }
                    if (phone) {
                        list(Modifier.fillMaxWidth())
                        panel(Modifier.fillMaxWidth().height(PHONE_PANEL))
                    } else Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
                        list(Modifier.width(GENRE_LIST).fillMaxHeight())
                        panel(Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
            val rhythm: @Composable (Modifier) -> Unit = { modifier -> stats.month?.let { MonthCard(it, modifier) } }
            val most: @Composable (Modifier) -> Unit = { modifier -> StatsCard(R.string.discover_stats_most, modifier) { MostWatched(stats.mostWatched, across = if (pairs) 1 else 2, picture = if (pairs || roomy) SHOW_PICTURE_LARGE else SHOW_PICTURE) } }
            val decades: @Composable (Modifier) -> Unit = { modifier -> StatsCard(R.string.discover_taste_decades, modifier) { DecadeBars(stats.decades) } }
            val from: @Composable (Modifier) -> Unit = { modifier -> StatsCard(R.string.discover_taste_from, modifier) { CountryBars(stats.countries.take(COUNTRIES), spread = pairs || roomy) } }
            if (phone) {
                val whole = Modifier.fillMaxWidth()
                dna(whole)
                rhythm(whole.height(PHONE_CALENDAR))
                listOf(most, decades).forEach { it(whole.height(PHONE_CARD)) }
                from(whole)
            } else if (pairs) {
                val across = Arrangement.spacedBy(NuvioTheme.spacing.md)
                dna(Modifier.weight(1.2f).fillMaxWidth())
                Row(Modifier.weight(1.15f), horizontalArrangement = across) {
                    rhythm(Modifier.weight(1f).fillMaxHeight())
                    most(Modifier.weight(1f).fillMaxHeight())
                }
                Row(Modifier.weight(.75f), horizontalArrangement = across) {
                    decades(Modifier.weight(1f).fillMaxHeight())
                    from(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                val across = Arrangement.spacedBy(NuvioTheme.spacing.md)
                Row(Modifier.weight(MIDDLE_SHARE), horizontalArrangement = across) {
                    dna(Modifier.weight(1f).fillMaxHeight())
                    rhythm(Modifier.width(if (roomy) CALENDAR_LARGE else CALENDAR).fillMaxHeight())
                }
                Row(Modifier.weight(1f), horizontalArrangement = across) {
                    most(Modifier.weight(1.6f).fillMaxHeight())
                    decades(Modifier.weight(1.15f).fillMaxHeight())
                    from(Modifier.weight(.95f).fillMaxHeight())
                }
            }
        }
    }
}

/** The page's name, how far back it counts, and the way back. Up from here goes back too. */
@Composable
private fun StatsHeader(span: DiscoverStatsSpan, focus: (String) -> Modifier, onSpan: (DiscoverStatsSpan) -> Unit, onBack: () -> Unit) {
    NuvioPageTop(
        stringResource(R.string.discover_stats_title),
        Modifier.besideMenuPill(NuvioTheme.spacing.lg).onKeyEvent {
            if (it.type != KeyEventType.KeyDown || it.key != Key.DirectionUp) return@onKeyEvent false
            // A held Up stops here, as a held Down does on the bar that opens this page.
            if (it.nativeKeyEvent.repeatCount == 0) onBack()
            true
        },
        beside = {
            Row(
                Modifier.background(NuvioTheme.colors.BackgroundCard, RoundedCornerShape(NuvioTheme.radii.full)).padding(NuvioTheme.spacing.xxs),
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)
            ) {
                DiscoverStatsSpan.entries.forEach { each ->
                    NuvioSubTab(stringResource(each.label()), each == span, { onSpan(each) }, focus(SPAN_KEY + each.name), lift = false)
                }
            }
        },
        actions = {
            NuvioTabSurface(false, onBack, focus("back").height(NUVIO_SUB_TAB_HEIGHT), lift = false, contentPadding = PaddingValues(horizontal = NuvioTheme.spacing.lg)) {
                Icon(Icons.Default.KeyboardArrowUp, null, Modifier.size(NuvioTheme.spacing.lg))
                Spacer(Modifier.width(NuvioTheme.spacing.xs))
                Text(stringResource(R.string.discover_stats_back), style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
    )
}

@StringRes
private fun DiscoverStatsSpan.label(): Int = when (this) {
    DiscoverStatsSpan.ALL -> R.string.watch_stats_all_time
    DiscoverStatsSpan.MONTH -> R.string.discover_stats_this_month
    DiscoverStatsSpan.WEEK -> R.string.watch_stats_this_week
}

/** A card with its title; [body] gets the rest of the height. */
@Composable
private fun StatsCard(@StringRes title: Int, modifier: Modifier, @StringRes sub: Int? = null, body: @Composable ColumnScope.() -> Unit) =
    StatsCard(stringResource(title), modifier, sub?.let { stringResource(it) }, body)

@Composable
private fun StatsCard(title: String, modifier: Modifier, sub: String?, body: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.skinCard(RoundedCornerShape(NuvioTheme.radii.lg), NuvioTheme.colors.BackgroundCard).padding(horizontal = NuvioTheme.spacing.md, vertical = NuvioTheme.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = NuvioTheme.colors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.alignByBaseline())
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = NuvioTheme.colors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.alignByBaseline())
        }
        body()
    }
}

/** The counts and the thumbs: on one line, or the thumbs under the counts on a [compact] page. */
@Composable
private fun StatsTotals(state: DiscoverTasteState, stats: DiscoverStats, compact: Boolean, focus: (String) -> Modifier, onThumbs: () -> Unit) {
    val locale = locale()
    val number = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    val rated = state.profile.settings.ratingsEnabled
    val thumbs: @Composable (Modifier, @Composable RowScope.() -> Modifier) -> Unit = { modifier, tile ->
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
            ThumbTile(DiscoverRating.LOVE, state.loved, R.string.discover_taste_stat_loved, tile(), compact, focus, onThumbs)
            ThumbTile(DiscoverRating.LIKE, state.liked, R.string.discover_taste_stat_liked, tile(), compact, focus, onThumbs)
            ThumbTile(DiscoverRating.NOT_FOR_ME, state.notForMe, R.string.discover_taste_stat_no, tile(), compact, focus, onThumbs)
        }
    }
    Column(
        Modifier.fillMaxWidth().skinCard(RoundedCornerShape(NuvioTheme.radii.lg), NuvioTheme.colors.BackgroundCard)
            .padding(horizontal = if (compact) NuvioTheme.spacing.md else NuvioTheme.spacing.lg, vertical = NuvioTheme.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
    ) {
        BoxWithConstraints {
            // An upright phone has no room beside the counts: the bar goes under them.
            val under = compact && maxWidth < PAIRS_NARROWEST - NuvioTheme.spacing.xl * 2
            Column(verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg), verticalAlignment = Alignment.CenterVertically) {
                    Total(aboutTime(stats.minutes, locale), stringResource(R.string.discover_stats_time))
                    Total(number.format(stats.titles), stringResource(R.string.discover_taste_titles))
                    Total(number.format(stats.episodes), stringResource(R.string.trakt_stat_episodes))
                    // Left out where long names around it leave no room for its two.
                    if (!under) BoxWithConstraints(Modifier.weight(1f)) { if (stats.minutes > 0 && maxWidth >= if (compact) SPLIT_NARROWEST_PAIRS else SPLIT_NARROWEST) KindSplit(stats, Modifier.fillMaxWidth()) }
                    if (rated && !compact) thumbs(Modifier) { Modifier }
                }
                if (under && stats.minutes > 0) KindSplit(stats, Modifier.fillMaxWidth())
            }
        }
        if (rated && compact) thumbs(Modifier.fillMaxWidth()) { Modifier.weight(1f) }
    }
}

/** A worked-out length, in hours once there is one: "~214h". */
@Composable
private fun aboutTime(minutes: Int, locale: Locale): String = remember(minutes, locale) {
    val hours = minutes >= 60
    val measure = android.icu.util.Measure(if (hours) minutes / 60 else minutes, if (hours) android.icu.util.MeasureUnit.HOUR else android.icu.util.MeasureUnit.MINUTE)
    "~" + android.icu.text.MeasureFormat.getInstance(locale, android.icu.text.MeasureFormat.FormatWidth.NARROW).format(measure)
}

@Composable
private fun Total(value: String, label: String) {
    Column {
        Text(value, style = MaterialTheme.typography.headlineMedium, color = NuvioTheme.colors.TextPrimary, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelMedium, color = NuvioTheme.colors.TextSecondary, maxLines = 1)
    }
}

/** Shows against movies, by the time spent on each. */
@Composable
private fun KindSplit(stats: DiscoverStats, modifier: Modifier) {
    val percent = percentFormat()
    val shows = stats.showMinutes.toFloat() / stats.minutes
    val showPercent = Math.round(shows * 100)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)) {
        Row(Modifier.fillMaxWidth().height(SPLIT).clip(RoundedCornerShape(NuvioTheme.radii.full)), horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)) {
            if (shows > 0f) Box(Modifier.weight(shows).fillMaxHeight().background(NuvioTheme.colors.Secondary))
            if (shows < 1f) Box(Modifier.weight(1f - shows).fillMaxHeight().background(NuvioTheme.colors.Secondary.copy(alpha = .45f)))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Kind(R.string.trakt_stat_shows, percent.format(showPercent / 100.0))
            Kind(R.string.trakt_stat_movies, percent.format((100 - showPercent) / 100.0))
        }
    }
}

@Composable
private fun Kind(@StringRes name: Int, percent: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)) {
        Text(stringResource(name), style = MaterialTheme.typography.labelMedium, color = NuvioTheme.colors.TextPrimary, maxLines = 1)
        Text(percent, style = MaterialTheme.typography.labelMedium, color = NuvioTheme.colors.TextSecondary, maxLines = 1)
    }
}

@Composable
private fun percentFormat(): NumberFormat {
    val locale = locale()
    return remember(locale) { NumberFormat.getPercentInstance(locale) }
}

/** How often one thumb was given, its name [under] the count or beside it. Opens Your Thumbs once there is one. */
@Composable
private fun ThumbTile(rating: DiscoverRating, count: Int, @StringRes label: Int, modifier: Modifier, under: Boolean, focus: (String) -> Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(NuvioTheme.radii.md)
    val inside: @Composable () -> Unit = {
        val counted: @Composable () -> Unit = {
            DiscoverRatingIcon(rating, NuvioTheme.spacing.lg)
            Text(count.toString(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        val name: @Composable () -> Unit = { Text(stringResource(label), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        val gap = Arrangement.spacedBy(NuvioTheme.spacing.xs)
        if (under) Column(Modifier.fillMaxWidth().padding(horizontal = NuvioTheme.spacing.xs, vertical = NuvioTheme.spacing.sm), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(horizontalArrangement = gap, verticalAlignment = Alignment.CenterVertically) { counted() }
            name()
        } else Row(Modifier.padding(NuvioTheme.spacing.sm), horizontalArrangement = gap, verticalAlignment = Alignment.CenterVertically) {
            counted()
            name()
        }
    }
    val rest = NuvioTheme.colors.TextPrimary.copy(alpha = .07f)
    if (count == 0) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.tv.material3.LocalContentColor provides NuvioTheme.colors.TextSecondary) {
            Box(modifier.background(rest, shape)) { inside() }
        }
    } else Card(
        onClick = onClick,
        modifier = modifier.then(focus(THUMB_KEY + rating.name)),
        shape = CardDefaults.shape(shape),
        scale = CardDefaults.scale(focusedScale = 1f),
        colors = discoverCardColors(rest, NuvioTheme.colors.TextPrimary),
        border = discoverCardBorder(shape)
    ) { inside() }
}

@Composable
private fun GenreStrip(genres: List<DiscoverStatsGenre>) {
    Row(Modifier.fillMaxWidth().height(STRIP).clip(RoundedCornerShape(NuvioTheme.radii.sm)), horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)) {
        genres.forEachIndexed { index, genre -> Box(Modifier.weight(genre.share).fillMaxHeight().background(genreShade(index, genre.genre == null))) }
    }
}

@Composable
private fun DiscoverStatsGenre.name(): String =
    genre?.let { genreName(it.toString()) } ?: stringResource(R.string.discover_stats_else)

@Composable
private fun GenreList(
    genres: List<DiscoverStatsGenre>,
    shown: DiscoverStatsGenre?,
    modifier: Modifier,
    phone: Boolean,
    rowHeight: Dp,
    up: FocusRequester,
    focus: (String) -> Modifier,
    onChoose: (DiscoverStatsGenre) -> Unit,
    onPress: (DiscoverStatsGenre) -> Unit
) {
    val percent = percentFormat()
    val shape = RoundedCornerShape(NuvioTheme.radii.sm)
    Column(modifier) {
        genres.forEachIndexed { index, genre ->
            var focused by remember { mutableStateOf(false) }
            Card(
                onClick = { onPress(genre) },
                // Never taller than a seventh, so two genres don't stretch over the whole card.
                modifier = (if (phone) Modifier.height(rowHeight) else Modifier.weight(1f, fill = false).height(rowHeight))
                    .fillMaxWidth()
                    .then(if (index == 0) Modifier.focusProperties { this.up = up } else Modifier)
                    .onFocusChanged {
                        focused = it.isFocused
                        if (it.isFocused) onChoose(genre)
                    }
                    .then(focus(genre.key())),
                shape = CardDefaults.shape(shape),
                scale = CardDefaults.scale(focusedScale = 1f),
                // The one the panel beside describes stays marked while the highlight is on its buttons.
                colors = discoverCardColors(if (genre == shown) NuvioTheme.colors.TextPrimary.copy(alpha = .1f) else Color.Transparent, NuvioTheme.colors.TextPrimary),
                border = discoverCardBorder(shape)
            ) {
                Row(Modifier.fillMaxSize().padding(horizontal = NuvioTheme.spacing.sm), horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                    val shade = genreShade(index, genre.genre == null)
                    Box(Modifier.size(NuvioTheme.spacing.sm).background(if (focused) NuvioTheme.colors.Background else shade, RoundedCornerShape(NuvioTheme.radii.xs)))
                    Text(genre.name(), style = discoverCentredStyle(MaterialTheme.typography.labelMedium), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Track(genre.share / genres.maxOf { it.share }, if (focused) NuvioTheme.colors.Background else shade, focused, Modifier.width(GENRE_BAR))
                    Text(percent.format(genre.percent / 100.0), style = discoverCentredStyle(MaterialTheme.typography.labelMedium), maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.width(GENRE_PERCENT))
                }
            }
        }
    }
}

@Composable
private fun Track(share: Float, color: Color, onWhite: Boolean, modifier: Modifier) {
    val shape = RoundedCornerShape(NuvioTheme.radii.full)
    val rest = if (onWhite) NuvioTheme.colors.Background else NuvioTheme.colors.TextPrimary
    Box(modifier.height(NuvioTheme.spacing.xs).background(rest.copy(alpha = .14f), shape)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(share.coerceIn(0f, 1f)).background(color, shape))
    }
}

/** The genre highlighted in the list: how much of it there is, some of its titles, and what can be done with it. */
@Composable
private fun GenrePanel(
    genre: DiscoverStatsGenre,
    modifier: Modifier,
    leftOut: Boolean,
    back: FocusRequester,
    seeMore: Modifier,
    onSeeMore: (Int) -> Unit,
    onLeaveOut: (Int) -> Unit
) {
    Column(
        modifier.background(NuvioTheme.colors.TextPrimary.copy(alpha = .05f), RoundedCornerShape(NuvioTheme.radii.md)).padding(NuvioTheme.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
            Text(genre.name(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = NuvioTheme.colors.TextPrimary, maxLines = 1, modifier = Modifier.alignByBaseline())
            Text(
                pluralStringResource(R.plurals.home_rows_vod_titles_count, genre.titles, genre.titles),
                style = MaterialTheme.typography.labelMedium, color = NuvioTheme.colors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.alignByBaseline()
            )
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            genre.examples.forEach { Picture(it.poster, it.name, Modifier.weight(1f, fill = false).aspectRatio(2f / 3f)) }
            repeat(DISCOVER_STATS_GENRE_TITLES - genre.examples.size) { Spacer(Modifier.weight(1f)) }
        }
        val id = genre.genre ?: return@Column
        Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
            NuvioSubTab(stringResource(R.string.discover_stats_see_more), false, { onSeeMore(id) }, seeMore.focusProperties { left = back }, lift = false)
            NuvioTabSurface(leftOut, { onLeaveOut(id) }, Modifier.height(NUVIO_SUB_TAB_HEIGHT), lift = false, contentPadding = PaddingValues(horizontal = NuvioTheme.spacing.lg)) {
                if (leftOut) {
                    Icon(Icons.Default.Check, null, Modifier.size(NuvioTheme.spacing.md))
                    Spacer(Modifier.width(NuvioTheme.spacing.xs))
                }
                Text(stringResource(R.string.discover_leave_out), style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Picture(url: String?, name: String?, modifier: Modifier) {
    AsyncImage(
        model = url?.let { sizedHomeArtworkUrl(it, PICTURE_WIDTH) },
        contentDescription = name,
        contentScale = ContentScale.Crop,
        modifier = modifier.skinCard(RoundedCornerShape(NuvioTheme.radii.sm), NuvioTheme.colors.BackgroundElevated)
    )
}

/** This month as a calendar, stronger for each day with more finished on it, and today ringed. */
@Composable
private fun MonthCard(month: DiscoverStatsMonth, modifier: Modifier) {
    val locale = locale()
    val name = remember(month.first, locale) { month.first.format(DateTimeFormatter.ofPattern("LLLL", locale)).replaceFirstChar { it.titlecase(locale) } }
    StatsCard(stringResource(R.string.discover_stats_rhythm, name), modifier, null) {
        val lead = (month.first.dayOfWeek.value - month.weekStart.value + DAYS) % DAYS
        val weeks = (lead + month.first.lengthOfMonth() + DAYS - 1) / DAYS
        val gap = Arrangement.spacedBy(NuvioTheme.spacing.xs)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = gap) {
            repeat(DAYS) { day ->
                Text(
                    month.weekStart.plus(day.toLong()).getDisplayName(TextStyle.NARROW_STANDALONE, locale),
                    style = MaterialTheme.typography.labelSmall, color = NuvioTheme.colors.TextSecondary, textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.weight(1f)
                )
            }
        }
        val most = month.plays.max().coerceAtLeast(1)
        Column(Modifier.weight(1f), verticalArrangement = gap) {
            repeat(weeks) { week ->
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = gap) {
                    repeat(DAYS) { column ->
                        val day = week * DAYS + column - lead
                        if (day in 0 until month.first.lengthOfMonth()) Day(month.first.plusDays(day.toLong()), month, most) else Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        Column {
            Text(stringResource(R.string.discover_stats_active, month.activeDays, month.plays.size), style = MaterialTheme.typography.labelMedium, color = NuvioTheme.colors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            month.busiest?.let {
                val date = remember(it, locale) { it.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEEMMMd"), locale)) }
                Text(stringResource(R.string.discover_stats_busiest, date), style = MaterialTheme.typography.labelSmall, color = NuvioTheme.colors.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun RowScope.Day(date: LocalDate, month: DiscoverStatsMonth, most: Int) {
    val shape = RoundedCornerShape(NuvioTheme.radii.xs)
    val plays = month.plays.getOrNull(date.dayOfMonth - 1)
    val base = Modifier.weight(1f).fillMaxHeight()
    val edge = NuvioTheme.colors.TextPrimary
    Box(
        when {
            plays == null -> base.border(NuvioTheme.spacing.hairline, edge.copy(alpha = .1f), shape)
            plays == 0 -> base.background(edge.copy(alpha = .1f), shape)
            else -> base.background(NuvioTheme.colors.Secondary.copy(alpha = if (plays * 3 <= most) .4f else if (plays * 3 <= most * 2) .7f else 1f), shape)
        }.then(if (date == month.today) Modifier.border(NuvioTheme.spacing.xxs, edge, shape) else Modifier)
    )
}

/** The shows with the most episodes seen, [across] of them on a line. */
@Composable
private fun MostWatched(shows: List<DiscoverStatsTitle>, across: Int, picture: Dp) {
    val gap = Arrangement.spacedBy(NuvioTheme.spacing.sm)
    Column(Modifier.fillMaxSize(), verticalArrangement = gap) {
        shows.chunked(across).let { it + List(SHOWS / across - it.size) { emptyList() } }.forEach { pair ->
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
                pair.forEach { show ->
                    Row(Modifier.weight(1f).fillMaxHeight(), horizontalArrangement = gap, verticalAlignment = Alignment.CenterVertically) {
                        Picture(show.backdrop ?: show.poster, null, Modifier.widthIn(max = picture).aspectRatio(16f / 9f))
                        Column(Modifier.weight(1f)) {
                            Text(show.name, style = MaterialTheme.typography.labelMedium, color = NuvioTheme.colors.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(pluralStringResource(R.plurals.iptv_recui_episodes, show.episodes, show.episodes), style = MaterialTheme.typography.labelSmall, color = NuvioTheme.colors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                repeat(across - pair.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Six places, newest on the right, so the bars keep their width however many decades there are. */
@Composable
private fun DecadeBars(decades: List<DiscoverTasteBar>) {
    val shown = decades.takeLast(DECADE_SLOTS)
    val peak = shown.maxOfOrNull { it.share } ?: 1f
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            repeat(DECADE_SLOTS - shown.size) { Spacer(Modifier.weight(1f)) }
            shown.forEach { bar ->
                Box(
                    Modifier
                        .weight(1f)
                        .padding(horizontal = NuvioTheme.spacing.xxs)
                        .fillMaxHeight((bar.share / peak.coerceAtLeast(.01f)).coerceIn(.04f, 1f))
                        .alpha(if (bar.share == peak) 1f else SOFTER_BAR)
                        .background(NuvioTheme.colors.Secondary, RoundedCornerShape(topStart = NuvioTheme.radii.xs, topEnd = NuvioTheme.radii.xs))
                )
            }
        }
        val style = MaterialTheme.typography.labelSmall
        val names = shown.map { decadeName(it.key) }
        val measurer = rememberTextMeasurer()
        val widest = remember(names, style) { names.maxOfOrNull { measurer.measure(it, style, maxLines = 1).size.width } ?: 0 }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = NuvioTheme.spacing.xxs)) {
            // "Années 1980" and the like don't fit under a bar: just the year then.
            val whole = widest + with(LocalDensity.current) { NuvioTheme.spacing.xxs.roundToPx() } <= constraints.maxWidth / DECADE_SLOTS
            Row {
                repeat(DECADE_SLOTS - shown.size) { Spacer(Modifier.weight(1f)) }
                shown.forEachIndexed { index, bar ->
                    Text(if (whole) names[index] else bar.key, style = style, color = NuvioTheme.colors.TextSecondary, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun CountryBars(countries: List<DiscoverTasteBar>, spread: Boolean) {
    Column(Modifier.fillMaxSize(), verticalArrangement = if (spread) Arrangement.SpaceEvenly else Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
        val most = countries.maxOfOrNull { it.share }?.coerceAtLeast(.01f) ?: 1f
        countries.forEachIndexed { index, country ->
            Column(verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)) {
                Text(countryName(country.key), style = MaterialTheme.typography.labelMedium, color = NuvioTheme.colors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Track(country.share / most, NuvioTheme.colors.Secondary.copy(alpha = if (index == 0) 1f else SOFTER_BAR), false, Modifier.fillMaxWidth())
            }
        }
    }
}
