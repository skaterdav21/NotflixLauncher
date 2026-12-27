package com.nuvio.tv.mobile

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.GetApp
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.tracking.TrackingRatingState
import com.nuvio.tv.domain.model.DiscoverTitle
import com.nuvio.tv.domain.model.MDBListRatings
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.livetv.calendar.CalendarNextLine
import com.nuvio.tv.livetv.calendar.rememberCalendarBell
import com.nuvio.tv.ui.components.MDBListRatingsRow
import com.nuvio.tv.ui.components.SynopsisDescription
import com.nuvio.tv.ui.discover.DiscoverRateRow
import com.nuvio.tv.ui.screens.detail.SourceLine
import com.nuvio.tv.ui.screens.detail.SourceLineRow
import com.nuvio.tv.ui.screens.detail.formatRating
import com.nuvio.tv.ui.screens.detail.rememberDetailRate
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.rememberRawSvgPainter

/** Something to do with a title: a named button under Play, or a row of its More menu. [short]: its name under the button. */
internal class MobileAction(
    val icon: Painter,
    val name: String,
    val short: String = name,
    val on: Boolean = false,
    val enabled: Boolean = true,
    val onLongPress: (() -> Unit)? = null,
    /** Shown in the menu in place of a row. */
    val inMenu: (@Composable (close: (then: () -> Unit) -> Unit) -> Unit)? = null,
    val onClick: () -> Unit,
)

/**
 * What stands under a title's logo on an upright phone, kept short (John, Dec 25): one line of [facts], Play, up to four
 * named buttons (the rest of [actions] behind More), three ratings and three lines of the story. A TV shows it all.
 */
@Composable
internal fun MobileDetailHero(
    meta: Meta,
    facts: List<String>,
    ratings: MDBListRatings,
    ratingOrder: List<String>,
    actions: List<MobileAction>,
    sourceLine: SourceLine?,
    onShowFullDescription: () -> Unit,
    onTruncationChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    play: @Composable () -> Unit,
) {
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (facts.isNotEmpty()) Text(
            facts.joinToString("  •  ") { it.replace(' ', '\u00A0') }, // A line breaks between two of them, not inside a date
            style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextPrimary, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(bottom = NuvioTheme.spacing.lg)
        )
        play()
        ActionRow(actions, Modifier.padding(vertical = NuvioTheme.spacing.sm))
        sourceLine?.let { SourceLineRow(it) }
        CalendarNextLine(meta)
        if (!ratings.isEmpty()) MDBListRatingsRow(ratings, Modifier.padding(vertical = NuvioTheme.spacing.sm), maxItems = 3, order = ratingOrder)
        meta.description?.takeIf { it.isNotBlank() }?.let {
            SynopsisDescription(it, onShowFullDescription, Modifier.fillMaxWidth().padding(vertical = NuvioTheme.spacing.sm), maxLines = 3, onTruncationChanged = onTruncationChanged)
        }
    }
}

@Composable
private fun ActionRow(actions: List<MobileAction>, modifier: Modifier) {
    var more by remember { mutableStateOf(false) }
    val beside = if (actions.size <= BUTTONS) actions else actions.take(BUTTONS - 1)
    Row(modifier.fillMaxWidth()) {
        beside.forEach { ActionButton(it) }
        if (beside.size < actions.size) ActionButton(MobileAction(rememberVectorPainter(Icons.Default.MoreHoriz), stringResource(R.string.mobile_more)) { more = true })
    }
    if (more) MobileSheet(onDismiss = { more = false }) { close ->
        actions.drop(beside.size).forEach { action ->
            action.inMenu?.invoke(close) ?: MobileSheetRow(action.name, action.on, onClick = { close(action.onClick) }) { ActionIcon(action) }
        }
    }
}

@Composable
private fun RowScope.ActionButton(action: MobileAction) {
    Column(
        Modifier.weight(1f).heightIn(min = 56.dp).combinedClickable(enabled = action.enabled, role = Role.Button, onClickLabel = action.name, onLongClick = action.onLongPress, onClick = action.onClick).padding(vertical = NuvioTheme.spacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        ActionIcon(action)
        Text(action.short, style = MaterialTheme.typography.labelMedium, color = NuvioTheme.colors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ActionIcon(action: MobileAction) =
    Icon(action.icon, contentDescription = null, tint = if (action.on) NuvioTheme.colors.Secondary else NuvioTheme.colors.TextPrimary, modifier = Modifier.size(NuvioTheme.spacing.xl))

/** Everything there is to do with [meta] besides playing it, the most used first; the ones that don't apply left out. */
@Composable
internal fun mobileActions(
    meta: Meta, openedWithId: String?,
    inLibrary: Boolean, onLibrary: () -> Unit, onLibraryLongPress: () -> Unit,
    canWatch: Boolean, watched: Boolean, watchedPending: Boolean, onWatched: () -> Unit,
    tracker: TrackingRatingState, onRate: () -> Unit,
    onTrailer: (() -> Unit)?, onDownload: (() -> Unit)?, onShuffle: (() -> Unit)?, shuffling: Boolean,
): List<MobileAction> = buildList {
    add(
        MobileAction(
            if (inLibrary) icon(Icons.Default.Bookmark) else rememberRawSvgPainter(R.raw.library_add_plus),
            stringResource(if (inLibrary) R.string.hero_remove_from_library else R.string.hero_add_to_library), stringResource(R.string.nav_library),
            on = inLibrary, onLongPress = onLibraryLongPress, onClick = onLibrary
        )
    )
    if (canWatch) add(
        MobileAction(
            icon(if (watched) Icons.Default.Visibility else Icons.Default.VisibilityOff), stringResource(if (watched) R.string.hero_mark_unwatched else R.string.hero_mark_watched),
            stringResource(R.string.episodes_cd_watched), on = watched, enabled = !watchedPending, onClick = onWatched
        )
    )
    if (tracker.isAvailable) {
        val stars = tracker.rating
        add(MobileAction(icon(if (stars != null) Icons.Rounded.Star else Icons.Rounded.StarOutline), stringResource(R.string.rating_your_rating), stars?.let(::formatRating) ?: stringResource(R.string.rating_rate), on = stars != null, onClick = onRate))
    }
    onTrailer?.let { add(MobileAction(rememberRawSvgPainter(R.raw.trailer_play_button), stringResource(R.string.hero_play_trailer), stringResource(R.string.detail_tab_trailer), onClick = it)) }
    onDownload?.let { add(MobileAction(icon(Icons.Default.GetApp), stringResource(R.string.home_action_download_movie), stringResource(R.string.iptv_od_download), onClick = it)) }
    onShuffle?.let { add(MobileAction(icon(Icons.Default.Casino), stringResource(if (shuffling) R.string.shuffle_stop else R.string.random_episode_title), on = shuffling, onClick = it)) }
    rememberCalendarBell(meta)?.let { bell ->
        add(MobileAction(icon(if (bell.on) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone), stringResource(if (bell.on) R.string.iptv_calendar_menu_bell_off else R.string.detail_ring_bell_long), on = bell.on, onClick = bell.toggle))
    }
    rememberDetailRate(DiscoverTitle(meta.id, meta.apiType, meta.name, meta.poster), openedWithId)?.let { rate ->
        // Always in the menu, where its three choices have room.
        add(MobileAction(icon(Icons.Rounded.StarOutline), stringResource(R.string.discover_rate), inMenu = { close ->
            DiscoverRateRow(rate.rating, { chosen -> close { rate.set(chosen) } }, Modifier.padding(horizontal = NuvioTheme.spacing.xl, vertical = NuvioTheme.spacing.md))
        }) {})
    }
}

@Composable
private fun icon(vector: ImageVector): Painter = rememberVectorPainter(vector)

/** How many buttons stand under Play, More among them. */
private const val BUTTONS = 4
