package com.nuvio.tv.ui.screens.settings

import android.content.Context
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.R
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.size
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.livetv.model.PlaylistSource
import com.nuvio.tv.ui.theme.NuvioTheme
import java.text.DateFormat
import java.util.Date

/**
 * Live TV settings are one place in Settings with a row of tabs across the top of it (Setup,
 * Guide, Playback, Recordings, Integration): [HUB] is that tabbed page. [ALL] is the old single
 * long list, kept for the guide's long-press menu. The others are the tabs themselves.
 */
internal enum class LiveTvPage(
    @androidx.annotation.StringRes val title: Int,
    @androidx.annotation.StringRes val subtitle: Int,
    @androidx.annotation.StringRes val tab: Int = 0
) {
    HUB(R.string.iptv_settings_live_tv, R.string.iptv_settings_playlists_tv_guide_and_channel_options),
    MAIN(R.string.iptv_settings_live_tv, R.string.iptv_settings_your_playlists_guides_channels_groups_and_parental_controls, R.string.iptv_settings_setup),
    GUIDE(R.string.iptv_settings_live_tv, R.string.iptv_settings_how_the_guide_looks_and_behaves_while_you, R.string.iptv_settings_guide),
    PLAYBACK(R.string.iptv_settings_live_tv, R.string.iptv_settings_picture_sound_and_pausing, R.string.iptv_settings_playback),
    RECORDINGS(R.string.iptv_settings_live_tv, R.string.iptv_settings_recordings_tab_subtitle, R.string.iptv_settings_recordings),
    ON_DEMAND(R.string.iptv_settings_on_demand, R.string.iptv_settings_movies_and_shows_from_your_provider, R.string.iptv_settings_on_demand),
    INTEGRATION(R.string.iptv_settings_live_tv, R.string.iptv_settings_how_live_tv_shows_up_in_the_rest, R.string.iptv_settings_integration)
}

private val LIVE_TABS = listOf(LiveTvPage.MAIN, LiveTvPage.GUIDE, LiveTvPage.PLAYBACK, LiveTvPage.RECORDINGS, LiveTvPage.INTEGRATION)

/** The row of tabs across the top of Live TV settings; moving onto one shows it. */
@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun LiveTabRow(selected: LiveTvPage, first: FocusRequester?, onSelect: (LiveTvPage) -> Unit) {
    val context = LocalContext.current
    // Coming up from the page below lands on the tab you're on, not whichever one is nearest.
    // Only the tab you're on can take focus from outside the row; once focus is in the row, all can.
    var rowHasFocus by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth()
            .horizontalScroll(androidx.compose.foundation.rememberScrollState())
            .onFocusChanged { rowHasFocus = it.hasFocus }
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        LIVE_TABS.forEach { tab ->
            var focused by remember { mutableStateOf(false) }
            val on = tab == selected
            val shape = androidx.compose.foundation.shape.RoundedCornerShape(50)
            Text(
                context.getString(tab.tab),
                color = if (focused) NuvioTheme.colors.OnSecondary else if (on) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextSecondary,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .then(if (on && first != null) Modifier.focusRequester(first) else Modifier)
                    .focusProperties { canFocus = on || rowHasFocus }
                    .clip(shape)
                    .background(
                        when {
                            focused -> NuvioTheme.colors.Secondary
                            on -> androidx.compose.ui.graphics.Color.White.copy(alpha = 0.14f)
                            else -> androidx.compose.ui.graphics.Color.White.copy(alpha = 0.06f)
                        }
                    )
                    .onFocusChanged { focused = it.isFocused; if (it.isFocused) onSelect(tab) }
                    .clickable { onSelect(tab) }
                    .padding(horizontal = 18.dp, vertical = 9.dp)
            )
        }
    }
}


/** On the sub-tabs the sections sit open (there are only a few per tab), not folded. */
internal val LocalLiveFlat = androidx.compose.runtime.compositionLocalOf { false }

/** Match Frame Rate's choices, worded as in Nuvio's own Playback settings. */
internal fun frameRateModes(context: Context) = listOf(
    Triple("OFF", context.getString(R.string.playback_afr_off), context.getString(R.string.playback_afr_off_sub)),
    Triple("START", context.getString(R.string.playback_afr_on_start), context.getString(R.string.playback_afr_on_start_sub)),
    Triple("START_STOP", context.getString(R.string.playback_afr_on_start_stop), context.getString(R.string.playback_afr_on_start_stop_sub))
)

internal fun clockModes(context: Context) = listOf(
    "always" to context.getString(R.string.iptv_settings_always),
    "panel" to context.getString(R.string.iptv_settings_with_player_controls),
    "never" to context.getString(R.string.iptv_settings_never)
)
internal fun clockPositions(context: Context) = listOf(
    "top_left" to context.getString(R.string.iptv_settings_top_left),
    "top_right" to context.getString(R.string.iptv_settings_top_right),
    "bottom_left" to context.getString(R.string.iptv_settings_bottom_left),
    "bottom_right" to context.getString(R.string.iptv_settings_bottom_right)
)
internal fun padLabel(context: Context, minutes: Int): String = if (minutes <= 0) context.getString(R.string.playback_afr_off) else context.resources.getQuantityString(R.plurals.iptv_settings_minutes_short, minutes, minutes)

internal fun clockSizes(context: Context) = listOf("small" to context.getString(R.string.iptv_settings_small), "medium" to context.getString(R.string.iptv_settings_medium), "large" to context.getString(R.string.iptv_settings_large))

internal val EPG_OFFSETS = (-48..48).map { it * 30 }

internal fun dnsLabel(context: Context, value: com.nuvio.tv.livetv.data.DnsChoice) = when (value) {
    com.nuvio.tv.livetv.data.DnsChoice.SYSTEM -> context.getString(R.string.iptv_settings_dns_system)
    com.nuvio.tv.livetv.data.DnsChoice.CLOUDFLARE -> context.getString(R.string.iptv_settings_dns_cloudflare)
    com.nuvio.tv.livetv.data.DnsChoice.GOOGLE -> context.getString(R.string.iptv_settings_dns_google)
}

internal fun dnsDescription(context: Context, value: com.nuvio.tv.livetv.data.DnsChoice) = when (value) {
    com.nuvio.tv.livetv.data.DnsChoice.SYSTEM -> context.getString(R.string.iptv_settings_dns_system_desc)
    else -> context.getString(R.string.iptv_settings_dns_service_desc)
}
internal val REFRESH_HOURS = listOf(3, 6, 12, 24, 48, 72, 168)
internal val BANNER_SECONDS = listOf(3, 5, 8, 10, 15)
internal val FUTURE_DAYS = listOf(1, 2, 3, 5, 7, 10, 14)
internal val PAST_HOURS = listOf(6, 12, 24, 48, 72, 168, 336)

/** Time zones offered for a playlist's catch-up (the common ones IPTV servers run on). */
internal fun catchupZones(context: Context) = listOf(
    "UTC" to "UTC",
    "Europe/London" to context.getString(R.string.iptv_settings_uk_ireland_london),
    "Europe/Amsterdam" to context.getString(R.string.iptv_settings_central_europe_amsterdam_paris_berlin),
    "Europe/Athens" to context.getString(R.string.iptv_settings_eastern_europe_athens_bucharest),
    "Europe/Istanbul" to context.getString(R.string.iptv_settings_turkey_istanbul),
    "Europe/Moscow" to context.getString(R.string.iptv_settings_moscow),
    "Asia/Dubai" to context.getString(R.string.iptv_settings_gulf_dubai),
    "Asia/Kolkata" to context.getString(R.string.iptv_settings_india),
    "America/New_York" to context.getString(R.string.iptv_settings_us_eastern_new_york),
    "America/Chicago" to context.getString(R.string.iptv_settings_us_central_chicago),
    "America/Denver" to context.getString(R.string.iptv_settings_us_mountain_denver),
    "America/Los_Angeles" to context.getString(R.string.iptv_settings_us_pacific_los_angeles)
)

/** A zone id in words: one of the list's names, else as found (e.g. "GMT+01:00"). */
internal fun zoneName(context: Context, id: String): String =
    catchupZones(context).firstOrNull { it.first == id }?.second ?: id

/** The time on that zone's clock now, to match against the provider's. */
internal fun zoneClock(context: Context, id: String): String =
    java.text.SimpleDateFormat("HH:mm", context.settingsLocale)
        .apply { timeZone = java.util.TimeZone.getTimeZone(id) }
        .format(java.util.Date())

internal fun catchupZoneLabel(context: Context, p: PlaylistSource): String = when {
    p.catchupTimezone.isNotBlank() -> zoneName(context, p.catchupTimezone)
    p.serverTimezone.isNotBlank() -> context.getString(R.string.iptv_settings_automatic_1_s, zoneName(context, p.serverTimezone))
    else -> context.getString(R.string.iptv_settings_automatic)
}

internal fun offsetLabel(context: Context, min: Int): String {
    if (min == 0) return context.getString(R.string.iptv_settings_none)
    val sign = if (min > 0) "+" else "−"
    val a = kotlin.math.abs(min)
    return if (a % 60 == 0) context.getString(R.string.iptv_settings_1_s_2_s_h, sign, a / 60) else context.getString(R.string.iptv_settings_1_s_2_s_h_3_s_min, sign, a / 60, a % 60)
}

internal fun hoursLabel(context: Context, h: Int): String = when {
    h >= 24 && h % 24 == 0 -> context.resources.getQuantityString(R.plurals.iptv_settings_days, h / 24, h / 24)
    else -> context.resources.getQuantityString(R.plurals.iptv_settings_hours, h, h)
}

/** Typed into the channel name editor, this turns the hidden developer tools on or off. */
internal const val DEVELOPER_WORD = "#nuviodev"

internal fun sourceStatus(context: Context, enabled: Boolean, updated: Long, error: String?, count: String): String {
    if (!enabled) return context.getString(R.string.iptv_settings_disabled)
    val parts = mutableListOf<String>()
    if (error != null) parts += context.getString(R.string.iptv_settings_error_1_s, error)
    if (updated > 0) {
        parts += count
        parts += context.getString(R.string.iptv_settings_updated_at, DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, context.settingsLocale).format(Date(updated)))
    } else if (error == null) {
        parts += context.getString(R.string.iptv_settings_not_downloaded_yet)
    }
    return parts.joinToString(" · ")
}

/**
 * One folding section of Live TV settings, in Nuvio's own settings style: a header row with the
 * section's icon, name and a one-line summary; OK opens or closes it.
 */
@Composable
internal fun LiveSection(
    title: String,
    summary: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    open: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    /** Flat tabs: the first section takes the focus coming in (its first row). */
    focusFirst: FocusRequester? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    if (LocalLiveFlat.current) {
        // A sub-tab: sections sit open under a plain heading (nothing to fold, only a few per tab).
        Column(
            if (focusFirst != null) Modifier.focusRequester(focusFirst).focusGroup() else Modifier
        ) {
            SettingsGroupCard {
                androidx.compose.foundation.layout.Row(
                    modifier = Modifier.padding(start = NuvioTheme.spacing.lg, top = NuvioTheme.spacing.sm, end = NuvioTheme.spacing.lg, bottom = NuvioTheme.spacing.xxs),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    androidx.tv.material3.Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = NuvioTheme.colors.TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(text = title, style = MaterialTheme.typography.titleMedium, color = NuvioTheme.colors.TextPrimary)
                        Text(text = summary, style = MaterialTheme.typography.bodySmall, color = NuvioTheme.colors.TextSecondary)
                    }
                }
                content()
            }
        }
        return
    }
    SettingsGroupCard {
        SettingsActionRow(
            title = title,
            subtitle = summary,
            leadingIcon = icon,
            trailingIcon = if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            onClick = onToggle,
            modifier = modifier
        )
        if (open) content()
    }
}

@Composable
internal fun SubHeading(text: String) {
    val context = LocalContext.current
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = NuvioTheme.colors.TextTertiary,
        modifier = Modifier.padding(start = NuvioTheme.spacing.lg, top = NuvioTheme.spacing.sm, bottom = NuvioTheme.spacing.xxs)
    )
}

internal fun streamsPositionLabel(context: Context, v: String): String = when (v) {
    "FIRST" -> context.getString(R.string.iptv_settings_first)
    "AFTER_FIRST" -> context.getString(R.string.iptv_settings_after_the_first_addon)
    else -> context.getString(R.string.iptv_settings_last)
}

private fun searchSectionLabel(context: Context, kind: String): String = when (kind) {
    "live" -> context.getString(R.string.iptv_settings_live_tv_channels)
    "ondemand" -> context.getString(R.string.iptv_settings_on_demand_your_provider)
    else -> context.getString(R.string.iptv_settings_nuvio_catalogs_addons)
}

/**
 * The search sections in order. OK picks one up (it's marked), Up and Down move it, OK again
 * puts it down: the same way Reorder groups works in the guide.
 */
@Composable
internal fun SearchOrderList(order: List<String>, onChange: (List<String>) -> Unit) {
    val context = LocalContext.current
    var moving by remember { mutableStateOf<String?>(null) }
    val requesters = remember { order.associateWith { FocusRequester() } }
    order.forEachIndexed { i, kind -> androidx.compose.runtime.key(kind) {
        val isMoving = moving == kind
        SettingsActionRow(
            title = "${i + 1}   ${searchSectionLabel(context, kind)}",
            subtitle = if (isMoving) context.getString(R.string.iptv_settings_up_down_to_move_it_ok_to_put) else null,
            value = if (isMoving) context.getString(R.string.iptv_settings_moving) else null,
            onClick = { moving = if (isMoving) null else kind },
            modifier = Modifier
                .focusRequester(requesters.getValue(kind))
                .onPreviewKeyEvent { e ->
                    if (!isMoving || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val step = when (e.key) {
                        Key.DirectionUp -> -1
                        Key.DirectionDown -> 1
                        else -> return@onPreviewKeyEvent false
                    }
                    val to = i + step
                    if (to in order.indices) {
                        onChange(order.toMutableList().apply { add(to, removeAt(i)) })
                    }
                    true // stays on the row being moved
                }
        )
    } }
    // The moved row keeps the highlight in its new place.
    LaunchedEffect(order, moving) {
        moving?.let { runCatching { requesters.getValue(it).requestFocus() } }
    }
}



/** Translate display labels without changing stored theme or sync identifiers. */
internal fun guideBackdropLabel(context: Context, id: String): String = context.getString(
    when (com.nuvio.tv.livetv.ui.GuideBackdrops.normalize(id)) {
        "onyx" -> R.string.iptv_settings_backdrop_onyx
        "original" -> R.string.iptv_settings_backdrop_original
        "arctic" -> R.string.iptv_settings_backdrop_arctic
        "emerald" -> R.string.iptv_settings_backdrop_emerald
        "rose" -> R.string.iptv_settings_backdrop_rose
        "copper" -> R.string.iptv_settings_backdrop_copper
        "graphite" -> R.string.iptv_settings_backdrop_graphite
        else -> R.string.iptv_settings_backdrop_match_theme
    }
)

internal fun syncPartLabels(context: Context, part: com.nuvio.tv.livetv.sync.SyncPart): Pair<String, String> {
    val (title, description) = when (part) {
        com.nuvio.tv.livetv.sync.SyncPart.LOGINS -> R.string.iptv_settings_sync_logins to R.string.iptv_settings_sync_logins_description
        com.nuvio.tv.livetv.sync.SyncPart.VPN -> R.string.iptv_settings_sync_vpn to R.string.iptv_settings_sync_vpn_description
        com.nuvio.tv.livetv.sync.SyncPart.FAVORITES -> R.string.iptv_settings_sync_favorites to R.string.iptv_settings_sync_favorites_description
        com.nuvio.tv.livetv.sync.SyncPart.HOME_ROWS -> R.string.iptv_settings_sync_home_rows to R.string.iptv_settings_sync_home_rows_description
        com.nuvio.tv.livetv.sync.SyncPart.SPORTS -> R.string.iptv_settings_sports to R.string.iptv_settings_sync_sports_description
        com.nuvio.tv.livetv.sync.SyncPart.CALENDAR -> R.string.iptv_settings_sync_calendar to R.string.iptv_settings_sync_calendar_description
        com.nuvio.tv.livetv.sync.SyncPart.BEHAVIOR -> R.string.iptv_settings_sync_behavior to R.string.iptv_settings_sync_behavior_description
        com.nuvio.tv.livetv.sync.SyncPart.LOOK -> R.string.iptv_settings_sync_look to R.string.iptv_settings_sync_look_description
        com.nuvio.tv.livetv.sync.SyncPart.LAUNCHER -> R.string.launcher_settings_sync_part to R.string.launcher_settings_sync_part_description
    }
    return context.getString(title) to context.getString(description)
}

internal fun expiryLabel(context: Context, account: com.nuvio.tv.livetv.model.PlaylistAccount): String? =
    account.expiryLabel(locale = context.settingsLocale) { days, expired ->
        when {
            expired -> context.getString(R.string.iptv_settings_expiry_expired)
            days <= 0 -> context.getString(R.string.iptv_settings_today)
            else -> context.resources.getQuantityString(R.plurals.iptv_settings_days, days.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), days)
        }
    }
