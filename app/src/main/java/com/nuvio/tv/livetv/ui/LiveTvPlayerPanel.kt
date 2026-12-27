package com.nuvio.tv.livetv.ui

import androidx.compose.ui.draw.alpha
import com.nuvio.tv.ui.components.nuvioTileLook
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.SolidColor
import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading

/** What the bottom panel is showing. */
internal enum class PanelMode { LIVE, CATCHUP, SHIFT }

/**
 * The panel's controls, in the order the highlight moves through them. The bar itself only has
 * the timeline, back 30, play/pause, forward 30 and the gear; the rest are kept for the keys
 * that still name them, and live in the gear panel.
 */
internal enum class PanelControl { TIMELINE, BACK, PLAY, FORWARD, LIVE, CC, AUDIO, SIZE, SLEEP, GAME, PIN, SOURCES, BELL, BACKUPS, SPORTS, PIP, MORE,
    /** Modern bar only: the channel list over the video, the TV guide, favorite, record. */
    CHANNELS, GUIDE, FAVORITE, RECORD,
    /** Modern bar, videos (highlights, trailers): the picture quality. */
    QUALITY }

/** Timeline: everything in wall-clock milliseconds. */
internal data class PanelTimeline(
    val startMs: Long,
    val endMs: Long,
    val positionMs: Long,
    /** Where "live" is on the line (pause and rewind), or null. */
    val liveMs: Long? = null,
    /** The recorded stretch ends here (pause and rewind; in catch-up, how far is saved or loaded), or null. */
    val recordedUntilMs: Long? = null,
    val leftLabel: String,
    val rightLabel: String,
    /** The ends as words ("From 8:15", "Live 9:02"), for when the bar itself is off; null: the labels as they are. */
    val leftWords: String? = null,
    val rightWords: String? = null,
    val status: String,
    val statusLive: Boolean = false,
    /** Commercial breaks found in a recording (start to end, same clock as the rest), marked on the bar. */
    val breaks: List<Pair<Long, Long>> = emptyList()
)

/** The parts of the bar you can switch off (⚙ → Play bar layout). Saved by these names. */
internal object BarPart {
    const val POSTER = "poster"
    const val CHANNEL = "channel"
    const val GROUP = "group"
    const val TAGS = "tags"
    const val DESCRIPTION = "description"
    const val PROGRESS = "progress"
    const val CLOCK = "clock"
    const val NEXT = "next"
    const val RECENT = "recent"
    const val BELL = "bell"

    /** In the order the toggles show, with what each is called there. */
    val ALL: List<Triple<String, Int, Int?>> = listOf(
        Triple(POSTER, R.string.iptv_bar_poster, null),
        Triple(CHANNEL, R.string.iptv_bar_channel, null),
        Triple(GROUP, R.string.iptv_bar_group, R.string.iptv_bar_group_hint),
        Triple(TAGS, R.string.iptv_bar_tags, R.string.iptv_bar_tags_hint),
        Triple(DESCRIPTION, R.string.iptv_bar_description, null),
        Triple(PROGRESS, R.string.iptv_bar_progress, R.string.iptv_bar_progress_hint),
        Triple(CLOCK, R.string.iptv_bar_clock, null),
        Triple(NEXT, R.string.iptv_bar_up_next, null),
        Triple(RECENT, R.string.iptv_bar_quick_tab, R.string.iptv_bar_quick_tab_hint),
        Triple(BELL, R.string.iptv_bar_bell, R.string.iptv_bar_bell_hint)
    )

    fun parse(raw: String): Set<String> = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    /** Parts that start switched off: they're saved as "+name" once switched on (so older saved layouts keep them off). */
    private val OFF_BY_DEFAULT = setOf(GROUP)

    /** The parts that are off for this saved layout (use this, not [parse], for the full-screen bar). */
    fun hiddenOf(raw: String): Set<String> {
        val saved = parse(raw)
        return saved.filterNot { it.startsWith("+") }.toSet() + OFF_BY_DEFAULT.filter { "+$it" !in saved }
    }

    /** The saved layout after switching [part] on or off. */
    fun toggled(raw: String, part: String): String {
        val cur = parse(raw)
        val key = if (part in OFF_BY_DEFAULT) "+$part" else part
        return join(if (key in cur) cur - key else cur + key)
    }
    fun join(set: Set<String>): String = set.sorted().joinToString(",")
}

/** Which controls the bar offers: back 30 / forward 30 only where you can skip, and the gear. */
internal fun panelControls(mode: PanelMode, paused: Boolean, canSkip: Boolean, bell: Boolean = false, pin: Boolean = false, backups: Boolean = false, sports: Boolean = false, game: Boolean = false, recording: Boolean = false, video: Boolean = false, quality: Boolean = false, sources: Boolean = false, pip: Boolean = false): List<PanelControl> = buildList {
    // Modern Interface: Up to seek whenever the buffer can be moved through, a Go live button while behind
    // live, and no 30-second skip buttons; the rest of the bar is the same as the classic one.
    if (video) {
        // A highlight or trailer: no channel buttons; its language and picture quality.
        if (canSkip) add(PanelControl.TIMELINE)
        add(PanelControl.PLAY)
        add(PanelControl.AUDIO)
        if (quality) add(PanelControl.QUALITY)
        if (pip) add(PanelControl.PIP)
        add(PanelControl.MORE)
        return@buildList
    }
    // Go live, TV Guide, Channels, Game, Backups, Favorite, language, Record,
    // Multiview, More; plus play/pause (remotes without a play key) and the pin and bell when they apply.
    if (canSkip) add(PanelControl.TIMELINE)
    if (mode != PanelMode.LIVE && !recording) add(PanelControl.LIVE)
    add(PanelControl.PLAY)
    add(PanelControl.GUIDE)
    if (!recording) add(PanelControl.CHANNELS)
    if (game) add(PanelControl.GAME)
    if (sources) add(PanelControl.SOURCES)
    if (backups) add(PanelControl.BACKUPS)
    if (!recording) add(PanelControl.FAVORITE)
    add(PanelControl.AUDIO)
    if (mode != PanelMode.CATCHUP) add(PanelControl.RECORD)
    if (sports) add(PanelControl.SPORTS)
    if (pin) add(PanelControl.PIN)
    if (bell) add(PanelControl.BELL)
    if (pip) add(PanelControl.PIP)
    add(PanelControl.MORE)
}

/** The glass behind the bar and the gear panel: the theme's background, see-through. */
@Composable
internal fun glassColor(level: String): Color {
    val base = NuvioTheme.colors.Background
    return base.copy(alpha = when (level) { "solid" -> 0.97f; "darker" -> 0.86f; else -> 0.74f })
}

/** The info bar above the guide: "Standard" is exactly as dark as the guide's own tiles. */
@Composable
internal fun guideInfoGlass(level: String): Color {
    return GuideColors.infoGlass(NuvioTheme.colors, level)
}

internal val GLASS_SHAPE = RoundedCornerShape(22.dp)

/** A glass panel: rounded, see-through, with a faint edge (the bar, the gear panel). */
@Composable
internal fun Modifier.glass(
    color: Color,
    shape: androidx.compose.ui.graphics.Shape = GLASS_SHAPE,
    /** false: same look, but things inside may reach past the edge (the seek picture over the bar). */
    clipContent: Boolean = true,
): Modifier =
    (if (clipContent) this.clip(shape) else this)
        .background(Brush.verticalGradient(listOf(color.copy(alpha = (color.alpha - 0.06f).coerceAtLeast(0f)), color)), shape)
        .border(1.dp, NuvioTheme.skin.panel?.rim ?: SolidColor(LiveLook.Tint.copy(alpha = 0.12f)), shape)

/**
 * The full-screen player's bar: a floating glass card at the bottom. Poster (or the channel's
 * logo), the channel line with its tags, the title, the description, then ⟲30 · ⏯ · 30⟳, the
 * progress bar and ⚙ on one line; the clock and what's next on the right.
 *  - compact ([full] = false): changing channels and channel surfing (no buttons);
 *  - full (OK, or paused): the buttons too, and the Recent row underneath.
 * Parts in [hidden] are left out and the rest closes up (⚙ → Play bar layout).
 */
@Composable
internal fun LiveTvPlayerPanel(
    channel: LiveChannel,
    mode: PanelMode,
    full: Boolean,
    title: String,
    meta: String,
    description: String?,
    poster: String?,
    showPosters: Boolean,
    timeline: PanelTimeline?,
    paused: Boolean,
    controls: List<PanelControl>,
    focused: PanelControl?,
    touch: com.nuvio.tv.mobile.PlayBarTouch? = null, // A finger on the Modern bar (phone)
    onControl: ((PanelControl) -> Unit)? = null, // A finger on a bar button (phone)
    onSeekBy: ((Long) -> Unit)? = null, // A finger on the timeline (phone): move by this many milliseconds
    captionsOn: Boolean,
    audioLabel: String,
    sizeLabel: String,
    sleepLabel: String?,
    clock: String,
    resolution: String?,
    showNumber: Boolean,
    /** What's on next ("World Tonight") and when ("7:00 – 8:00 PM"), shown on the right. */
    nextTitle: String? = null,
    nextTime: String? = null,
    /** The channel offers catch-up (a tag beside the channel). */
    catchupAvailable: Boolean = false,
    /** The channels in the Channel Row's list that's showing, or null for no row. */
    recent: List<PanelRecent>? = null,
    /** The highlighted tile in the Channel Row: 0 TV Guide, 1… the channels, then Clear. */
    recentFocus: Int? = null,
    /** The row's Games list is showing (watching a game): its games, in place of channels. */
    games: List<PanelGame>? = null,
    hideScores: Boolean = false,
    use24h: Boolean = false,
    /** A Clear tile at the end of the row (Recently watched only). */
    recentClear: Boolean = true,
    /** The Channel Row's lists that are switched on (empty: no row). */
    rowLists: List<PanelRowTab> = emptyList(),
    /** The list the row is showing. */
    rowSelected: String? = null,
    /** The highlight is on the row's list buttons (Up from the channels). */
    rowPillsFocused: Boolean = false,
    /** The channel playing, marked "Watching" in the row. */
    playingKey: String? = null,
    /** Channel surfing: this is a channel you're looking at, not the one playing. */
    browsing: Boolean = false,
    modifier: Modifier = Modifier,
    /** The sound of what's playing, next to the picture size ("5.1", "DD+ 5.1", "STEREO"). */
    audioBadge: String? = null,
    /** How see-through the glass is: "standard", "darker" or "solid" (Live TV settings). */
    background: String = "standard",
    /** Parts switched off (see [BarPart]). */
    hidden: Set<String> = emptySet(),
    /** The Calendar's bell is on for what's playing. */
    bellOn: Boolean = false,
    /** The game on this channel is pinned to the corner (the pin button shows filled). */
    pinOn: Boolean = false,
    /** Where the backup button is on screen (bounds in the window), so its list can open right above it. */
    onBackupsBounds: (androidx.compose.ui.geometry.Rect) -> Unit = {},
    /** Opens the Sports games, streams and layout controls from the Now Playing bar. */
    onMultiview: () -> Unit = {},
    /** What was on at a moment of the timeline (the Modern bar's seek preview card). */
    programAt: (Long) -> String? = { null },
    /** Modern bar: the channel is a favorite / being recorded (its buttons show filled). */
    favoriteOn: Boolean = false,
    recordingOn: Boolean = false,
    playingRecording: Boolean = false,
) {
    ModernPlayBar(
        channel = channel, mode = mode, full = full, title = title, meta = meta, description = description,
        poster = poster, showPosters = showPosters, timeline = timeline, paused = paused, controls = controls,
        focused = focused, clock = clock, resolution = resolution, showNumber = showNumber,
        nextTitle = nextTitle, nextTime = nextTime, catchupAvailable = catchupAvailable,
        recent = recent, recentFocus = recentFocus, games = games, hideScores = hideScores, use24h = use24h,
        recentClear = recentClear, rowLists = rowLists, rowSelected = rowSelected, rowPillsFocused = rowPillsFocused,
        playingKey = playingKey, browsing = browsing, modifier = modifier, audioBadge = audioBadge,
        background = background, hidden = hidden, bellOn = bellOn, pinOn = pinOn,
        onBackupsBounds = onBackupsBounds, programAt = programAt,
        audioLabel = audioLabel, favoriteOn = favoriteOn, recordingOn = recordingOn, playingRecording = playingRecording, touch = touch,
    )
}

/** A channel in the info panel's Recent row: what's on now and how far into it. */
internal data class PanelRecent(
    val channel: LiveChannel,
    val title: String?,
    val progress: Float?
)

/** One of the Channel Row's lists, as its button shows it. */
internal data class PanelRowTab(val id: String, val title: String, val kind: Kind) {
    enum class Kind { RECENT, FAVORITES, GROUP, GAMES }
}

/** A game in the Channel Row's Games list (only while the channel is showing a game). */
internal data class PanelGame(val event: com.nuvio.tv.livetv.sports.SportsEvent, val watching: Boolean)

@Composable
private fun rowIcon(kind: PanelRowTab.Kind): ImageVector = when (kind) {
    PanelRowTab.Kind.RECENT -> Icons.Default.History
    PanelRowTab.Kind.FAVORITES -> Icons.Default.Star
    PanelRowTab.Kind.GROUP -> Icons.Outlined.Folder
    PanelRowTab.Kind.GAMES -> Icons.Default.EmojiEvents
}

/**
 * Above the open row: a button per list (Up from the channels, then ◀ ▶ switch list), or just the
 * list's name when there's only one; what the buttons do on the right.
 */
@Composable
internal fun RowHeader(lists: List<PanelRowTab>, selected: PanelRowTab, pillsFocused: Boolean) {
    val colors = NuvioTheme.colors
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    val sel = lists.indexOf(selected).coerceAtLeast(0)
    LaunchedEffect(sel) {
        val info = state.layoutInfo
        val visible = info.visibleItemsInfo.filter { it.offset >= info.viewportStartOffset && it.offset + it.size <= info.viewportEndOffset }
        if (visible.none { it.index == sel }) state.animateScrollToItem(sel)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (lists.size == 1) {
            Icon(rowIcon(selected.kind), contentDescription = null, tint = colors.TextSecondary, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(6.dp))
            LiveText(selected.title, size = LiveType.Small, weight = FontWeight.Bold, color = colors.TextPrimary, modifier = Modifier.spokenHeading().weight(1f))
        } else {
            androidx.compose.foundation.lazy.LazyRow(
                state = state,
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 2.dp, vertical = 2.dp),
                userScrollEnabled = false
            ) {
                lists.forEach { t ->
                    item(key = t.id) {
                        val isSel = t.id == selected.id
                        val focused = isSel && pillsFocused
                        val shape = RoundedCornerShape(12.dp)
                        val cell = liveCellColors(focused, if (isSel) colors.Secondary.copy(alpha = 0.28f) else LiveLook.Tint.copy(alpha = 0.08f))
                        val fg = if (focused) focusedTextColor(true) else if (isSel) colors.TextPrimary else colors.TextSecondary
                        Row(
                            Modifier
                                .height(24.dp)
                                .nuvioTileLook( // theme-check: ok: a pill in the player
                                    focused, shape, cell.background,
                                    if (isSel) androidx.compose.foundation.BorderStroke(2.dp, colors.Secondary) else androidx.compose.foundation.BorderStroke(1.dp, LiveLook.Tint.copy(alpha = 0.10f))
                                )
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(rowIcon(t.kind), contentDescription = null, tint = fg, modifier = Modifier.size(11.dp))
                            Spacer(Modifier.width(5.dp))
                            // A long name is cut short; highlighted, it scrolls.
                            LiveText(
                                t.title, size = LiveType.Small, weight = FontWeight.SemiBold, color = fg,
                                marquee = focused, modifier = Modifier.widthIn(max = 170.dp)
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        val games = selected.kind == PanelRowTab.Kind.GAMES
        val back = stringResource(R.string.iptv_gt_key_back) to stringResource(R.string.iptv_gt_key_close_row)
        val items = stringResource(if (games) R.string.iptv_gt_key_games else R.string.iptv_gt_key_channels)
        val keys = if (pillsFocused) listOf("◀ ▶" to stringResource(R.string.iptv_gt_key_switch_list), "▼" to items, back)
        else listOfNotNull(
            if (lists.size > 1) "▲" to stringResource(R.string.iptv_gt_key_pick_list) else null,
            if (lists.size > 1) "▼" to stringResource(R.string.iptv_gt_key_next_list) else null,
            "◀ ▶" to items,
            "OK" to stringResource(if (games) R.string.iptv_gt_key_game_info else R.string.iptv_gt_key_watch),
            back
        )
        keys.forEach { (k, what) ->
            LiveText(
                k, size = LiveType.Tiny, weight = FontWeight.Bold, color = colors.TextSecondary,
                modifier = Modifier.clip(RoundedCornerShape(4.dp)).border(1.dp, LiveLook.Tint.copy(alpha = 0.22f), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp)
            )
            Spacer(Modifier.width(4.dp))
            LiveText(what, size = LiveType.Tiny, color = colors.TextTertiary)
            Spacer(Modifier.width(10.dp))
        }
    }
}

/**
 * The Skip commercials pop-up over a recording (like YouTube's Skip ad): bottom right for the whole
 * break, white when highlighted (as the bar's buttons are) so OK skips straight away.
 */
@Composable
internal fun SkipCommercialsPopup(visible: Boolean, highlighted: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.slideInHorizontally { it / 3 },
        exit = androidx.compose.animation.fadeOut()
    ) {
        val shape = RoundedCornerShape(12.dp)
        val foreground = if (highlighted) LiveLook.HighlightInk else LiveLook.OnImage
        Row(
            modifier = Modifier
                .graphicsLayer { val s = if (highlighted) 1.04f else 1f; scaleX = s; scaleY = s }
                .clip(shape)
                .background(if (highlighted) LiveLook.Highlight else LiveLook.Shade.copy(alpha = 0.62f))
                .border(if (highlighted) 2.dp else 1.dp, LiveLook.Tint.copy(alpha = if (highlighted) 0.9f else 0.35f), shape)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LiveText(
                androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_skip_commercials),
                size = LiveType.Title, weight = FontWeight.Bold, color = foreground
            )
            Icon(Icons.Default.SkipNext, contentDescription = null, tint = foreground, modifier = Modifier.size(22.dp))
        }
    }
}
