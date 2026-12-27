package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.tv.livetv.model.ChannelNameSchedule
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.descriptionText
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading
import kotlinx.coroutines.flow.first
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.collectAsState
import com.nuvio.tv.livetv.model.ChannelPlacement

// Only split numbered feeds. Keep ordinary channel names, times and punctuation intact.
private val numberedFeed = Regex("""^(.{1,48}?\s#?\d{1,5})\s*(?::(?!\d{2}\b)|[-–]\s+)\s*(.+)$""")
private val feedSuffix = Regex("""^(.+?)\s+\(([^()]{1,40})\)$""")

internal fun guideFeedLabel(name: String): Pair<String, String?> {
    val feed = numberedFeed.matchEntire(name.trim()) ?: return name to null
    val (label, title) = feed.destructured
    val suffix = feedSuffix.matchEntire(title) ?: return title to label
    val (game, station) = suffix.destructured
    return game to "$station  ·  $label"
}

internal val LiveTvSettings.detailedNames get() = showChannelNames && detailedGuideRows

internal fun channelColumnWidth(s: LiveTvSettings, gridWidth: Dp): Dp {
    // Wider with a bigger Guide Size, so longer names still fit at the bigger text.
    val k = guideScale(s).coerceAtLeast(1f)
    if (s.detailedNames) {
        // The channel number shares the feed line. Reserve room for the program grid.
        val target = (if (s.showChannelLogos) 370.dp else 318.dp) * k
        return if (gridWidth > 0.dp) minOf(target, gridWidth * 0.56f) else target
    }
    var w = 16.dp
    if (s.showChannelNumbers) w += 52.dp * k
    if (s.showChannelLogos) w += 72.dp * k
    if (s.showChannelNames) w += 150.dp * k
    return w.coerceAtLeast(80.dp)
}

// ==================================================================== header

@Composable
internal fun channelNameScheduleLabel(schedule: ChannelNameSchedule): String =
    androidx.compose.ui.res.stringResource(
        if (schedule == ChannelNameSchedule.ESTIMATED_END) com.nuvio.tv.R.string.livetv_guide_channel_name_estimated
        else com.nuvio.tv.R.string.livetv_guide_channel_name_schedule,
    )

@Composable
internal fun GuideHeader(
    channel: LiveChannel?,
    channelName: String,
    englishEvent: Boolean,
    block: GuideBlock?,
    poster: String?,
    /** Which playlist the channel comes from (setting "Show playlist in info panel"). */
    playlistName: String?,
    settings: LiveTvSettings,
    now: Long,
    showPreview: Boolean,
    player: androidx.media3.common.Player?,
    playingKey: String?,
    playbackBuffering: Boolean,
    playbackError: String?,
    catchupTitle: String?,
    status: String?,
    /** The preview took over the picture (the player checks the picture actually starts). */
    onSurfaceAttached: () -> Unit = {},
    /** Where the preview window is on screen (null when it isn't shown). */
    onPreviewBounds: (androidx.compose.ui.geometry.Rect?) -> Unit = {},
    /** Where the header's glass panel is (the preview sits on it). */
    onGlassBounds: (androidx.compose.ui.geometry.Rect?) -> Unit = {},
    /** The ⚙ that opens the Guide display panel (Up from the first channel reaches it). */
    gearFocus: FocusRequester = FocusRequester(),
    /** The Multiview and Recordings buttons, for Back from those screens. */
    multiviewFocus: FocusRequester = FocusRequester(),
    recordingsFocus: FocusRequester = FocusRequester(),
    onGear: () -> Unit = {},
    onGearDown: () -> Unit = {},
    /** Opens Recordings (the ● beside the ⚙). */
    onRecordings: () -> Unit = {},
    onMultiview: () -> Unit = {}
) {
    if (!settings.showProgramDetails && !showPreview) {
        Row(
            // Info panel and preview both off: just a slim bar with the clock.
            modifier = Modifier.fillMaxWidth().padding(start = com.nuvio.tv.mobile.mobileDp(56.dp, 12.dp), end = 24.dp, top = 8.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LiveText(stringResource(R.string.iptv_guide_live_tv), size = LiveType.Title, weight = FontWeight.Bold, modifier = Modifier.spokenHeading().weight(1f))
            status?.let { LiveText(it, color = NuvioTheme.colors.TextSecondary, size = LiveType.Body) }
            Spacer(Modifier.width(16.dp))
            if (com.nuvio.tv.mobile.rememberMultiviewOffered()) {
                GuideMultiviewButton(Modifier.focusRequester(multiviewFocus), onOpen = onMultiview, onDown = onGearDown)
                Spacer(Modifier.width(6.dp))
            }
            GuideRecordingsButton(Modifier.focusRequester(recordingsFocus), onOpen = onRecordings, onDown = onGearDown)
            Spacer(Modifier.width(6.dp))
            GuideGearButton(Modifier.focusRequester(gearFocus), onOpen = onGear, onDown = onGearDown)
            Spacer(Modifier.width(10.dp))
            Row(
                modifier = Modifier.glass(guideInfoGlass(settings.guideInfoBackground), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiveText(formatClock(now, settings.use24HourClock), size = LiveType.Title, weight = FontWeight.SemiBold)
            }
        }
        return
    }
    // Standard or small ("Small info & preview"): the small one leaves room for more channels.
    val small = settings.smallHeader
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (small) 116.dp else 176.dp)
            .padding(start = com.nuvio.tv.mobile.mobileDp(56.dp, 12.dp), end = 24.dp, top = if (small) 12.dp else 20.dp, bottom = if (small) 4.dp else 6.dp)
            .onGloballyPositioned { onGlassBounds(it.boundsInRoot()) }
            .glass(guideInfoGlass(settings.guideInfoBackground), RoundedCornerShape(if (small) 16.dp else 20.dp))
            .padding(horizontal = 18.dp, vertical = if (small) 8.dp else 14.dp),
        horizontalArrangement = Arrangement.spacedBy(if (small) 16.dp else 20.dp)
    ) {
        // Posters off: just the channel logo, in a logo-shaped space (not a poster box).
        if (settings.showProgramDetails && channel != null && !settings.showPosters) {
            Box(
                modifier = Modifier.width(if (small) 96.dp else 130.dp).fillMaxHeight(),
                contentAlignment = Alignment.Center
            ) {
                ChannelLogo(channel.logo, backup = channel.logoBackup, size = if (small) 46.dp else 64.dp)
            }
        }
        // Poster of the highlighted show (channel logo when there isn't one).
        if (settings.showProgramDetails && channel != null && settings.showPosters) {
            val posterShape = RoundedCornerShape(liveCorner())
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(2f / 3f)
                    .clip(posterShape)
                    .background(guideSurface())
                    .border(1.dp, LiveLook.Tint.copy(alpha = 0.10f), posterShape),
                contentAlignment = Alignment.Center
            ) {
                // A game on now (one the Sports hub knows): a game card in the poster's place.
                val game = com.nuvio.tv.livetv.sports.rememberLiveGameOn(channel.key)
                    ?.takeIf { block != null && now in block.startMs until block.stopMs }
                if (game != null) {
                    com.nuvio.tv.livetv.sports.SportsPosterCard(game, Modifier.fillMaxSize())
                } else if (!poster.isNullOrBlank()) {
                    LivePosterImage(poster, Modifier.fillMaxSize()) {
                        ChannelLogo(channel.logo, backup = channel.logoBackup, size = if (small) 24.dp else 34.dp)
                    }
                } else {
                    ChannelLogo(channel.logo, backup = channel.logoBackup, size = if (small) 24.dp else 34.dp)
                }
            }
        }
        // Each part of the panel can be switched off on its own (⚙ → Guide display).
        val hid = remember(settings.guideInfoHidden) { BarPart.parse(settings.guideInfoHidden) }
        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
            if (settings.showProgramDetails && channel != null) {
                if (!small && (GuideInfoPart.CHANNEL !in hid || GuideInfoPart.TAGS !in hid)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (GuideInfoPart.CHANNEL !in hid) {
                        if (settings.showChannelLogos) {
                            ChannelLogo(channel.logo, backup = channel.logoBackup, size = 28.dp)
                            Spacer(Modifier.width(10.dp))
                        }
                        val label = buildString {
                            if (settings.showChannelNumbers) append("${channel.number}  ")
                            append(channelName)
                            playlistName?.let { append("  ·  $it") }
                        }
                        LiveText(label, color = NuvioTheme.colors.TextSecondary, size = LiveType.Body, weight = FontWeight.Medium, marquee = settings.detailedNames)
                        }
                        // On now (red LIVE tag) and catch-up, as tags beside the channel.
                        if (GuideInfoPart.TAGS !in hid && block != null && block.program?.channelNameSchedule == null &&
                            now in block.startMs until block.stopMs) {
                            Spacer(Modifier.width(10.dp))
                            LiveTag(stringResource(R.string.iptv_gx_tag_live), LIVE_RED, LiveLook.OnImage)
                        }
                        if (GuideInfoPart.TAGS !in hid && channel.catchup != null && block?.program?.channelNameSchedule == null) {
                            Spacer(Modifier.width(6.dp))
                            LiveTag(stringResource(R.string.iptv_bar_tag_catchup), Color.Transparent, NuvioTheme.colors.TextSecondary,
                                Modifier.border(1.dp, NuvioTheme.colors.Border, RoundedCornerShape(5.dp)))
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                val schedule = block?.program?.channelNameSchedule
                val p = if (schedule == null) rememberShowDetails(channel.key, block?.program) else block?.program
                if (GuideInfoPart.TITLE !in hid) {
                    LiveText(
                        text = guideTitle(p?.infoTitleForGuide(englishEvent) ?: channelName),
                        modifier = Modifier.fillMaxWidth(),
                        size = if (small) LiveType.Large else LiveType.Big,
                        weight = FontWeight.ExtraBold,
                        maxLines = 1,
                        marquee = true
                    )
                    Spacer(Modifier.height(if (small) 2.dp else 4.dp))
                }
                if (block != null) {
                    val dayLabels = rememberGuideDayLabels()
                    val sourceLabel = schedule?.let { channelNameScheduleLabel(it) }
                    val catchUpText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_catch_up)
                    val headerContext = androidx.compose.ui.platform.LocalContext.current
                    val meta = buildList {
                        if (GuideInfoPart.TIME !in hid) add(dayLabels.dayClock(block.startMs, now, settings.use24HourClock) + " – " + formatClock(block.stopMs, settings.use24HourClock))
                        if (schedule == null && GuideInfoPart.LEFT !in hid && now in block.startMs until block.stopMs) add(minutesLeftLabel(headerContext, block.stopMs, now))
                        sourceLabel?.let { add(it) }
                        p?.episode?.takeIf { settings.showEpisodeNumbers }?.let { add(it) }
                        if (GuideInfoPart.CATEGORY !in hid) p?.category?.let { add(it) }
                        // The standard panel shows catch-up as a tag; the small one has no room for it.
                        if (small && channel.catchup != null && schedule == null) add(catchUpText)
                        // The small info panel has no channel line, so the playlist goes here.
                        if (small) playlistName?.let { add(it) }
                    }.joinToString("  ·  ")
                    if (meta.isNotBlank()) LiveText(meta, color = NuvioTheme.colors.TextSecondary, size = if (small) LiveType.Small else LiveType.Body)
                    if (schedule == null && GuideInfoPart.PROGRESS !in hid && now in block.startMs until block.stopMs) {
                        Spacer(Modifier.height(if (small) 4.dp else 6.dp))
                        ProgressBar(fraction = ((now - block.startMs).toFloat() / (block.stopMs - block.startMs).coerceAtLeast(1)).coerceIn(0f, 1f))
                    }
                }
                Spacer(Modifier.height(if (small) 4.dp else 6.dp))
                // 24/7 channels (no episode info): what the channel plays, from your addons.
                val about = if (schedule == null) rememberChannelAbout(channel, p) else null
                if (GuideInfoPart.DESCRIPTION !in hid && about != null) {
                    aboutLine(about).takeIf { it.isNotBlank() }?.let {
                        LiveText(it, color = NuvioTheme.colors.TextSecondary, size = if (small) LiveType.Small else LiveType.Body)
                        Spacer(Modifier.height(if (small) 2.dp else 4.dp))
                    }
                }
                // As many lines as fit in the space left (it was one line on the small panel and
                // two on the standard one, however much room there was).
                if (GuideInfoPart.DESCRIPTION in hid) Spacer(Modifier.weight(1f))
                else BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val textSize = if (small) LiveType.Small else LiveType.Body
                    val lineHeight = with(androidx.compose.ui.platform.LocalDensity.current) { textSize.toDp() } * 1.45f
                    val lines = (maxHeight / lineHeight).toInt().coerceIn(1, 8)
                    ScrollingDescription(
                        text = about?.description?.takeIf { it.isNotBlank() }
                            ?: p?.descriptionText ?: if (p == null) stringResource(R.string.iptv_gx_no_program_info) else "",
                        color = NuvioTheme.colors.TextSecondary,
                        size = textSize,
                        maxLines = lines
                    )
                }
            } else if (status != null) {
                LiveText(status, color = NuvioTheme.colors.TextSecondary)
            }
        }
        // Recordings (●) and the ⚙ for the guide's display settings, in the corner of the panel.
        Row {
            if (com.nuvio.tv.mobile.rememberMultiviewOffered()) {
                GuideMultiviewButton(Modifier.focusRequester(multiviewFocus), onOpen = onMultiview, onDown = onGearDown)
                Spacer(Modifier.width(6.dp))
            }
            GuideRecordingsButton(Modifier.focusRequester(recordingsFocus), onOpen = onRecordings, onDown = onGearDown)
            Spacer(Modifier.width(6.dp))
            GuideGearButton(Modifier.focusRequester(gearFocus), onOpen = onGear, onDown = onGearDown)
        }
        // Preview only (info panel off): keep it at the right, as usual.
        if (showPreview) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(liveCorner()))
                    .background(LiveLook.Shade)
            ) {
                // The video itself is drawn by the guide, over this spot (one view for the
                // preview and full screen); this just reports where the preview window is.
                Box(Modifier.fillMaxSize().onGloballyPositioned { onPreviewBounds(it.boundsInRoot()) })
                androidx.compose.runtime.DisposableEffect(Unit) { onDispose { onPreviewBounds(null) } }
                val overlay = when {
                    playingKey == null -> stringResource(R.string.iptv_gx_press_ok_preview)
                    playbackError != null -> null // shown with its reason below
                    playbackBuffering -> stringResource(R.string.iptv_gx_loading)
                    else -> null
                }
                overlay?.let {
                    PreviewHint(it, Modifier.align(Alignment.Center))
                }
                playbackError?.let {
                    PlayerStatusMessage(stringResource(R.string.iptv_gx_reconnecting), it, modifier = Modifier.align(Alignment.Center), compact = true)
                }
                catchupTitle?.let {
                    LiveText(
                        stringResource(R.string.iptv_gx_archive, it),
                        modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                            .background(LiveLook.Shade.copy(alpha = 0.6f)).padding(horizontal = 6.dp, vertical = 2.dp),
                        size = LiveType.Small
                    )
                }
            }
        }
    }
}

@Composable
internal fun ProgressBar(
    fraction: Float,
    modifier: Modifier = Modifier,
    /** Overrides for when the bar sits on a solid highlight (otherwise it'd vanish into it). */
    color: Color? = null,
    trackColor: Color? = null
) {
    Box(
        modifier = modifier
            .width(260.dp)
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(trackColor ?: NuvioTheme.colors.Border)
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction)
                .background(color ?: NuvioTheme.colors.Secondary)
        )
    }
}

// ==================================================================== rows

@Composable
internal fun GuideRow(
    channel: LiveChannel,
    channelName: String,
    englishEvent: Boolean,
    programs: List<EpgProgram>,
    programTextMeasurer: androidx.compose.ui.text.TextMeasurer,
    settings: LiveTvSettings,
    rowHeight: Dp,
    channelColWidth: Dp,
    /** Digits in the longest channel number in this list: the number column is just that wide. */
    numberDigits: Int = 4,
    windowStart: Long,
    now: Long,
    isFavorite: Boolean,
    isPlaying: Boolean,
    focusColumn: GuideColumn?,
    focusedBlock: GuideBlock?,
    /** In Manage visibility: true = shown, false = hidden. Null otherwise. */
    visible: Boolean? = null,
    /** In Copy channels to a group: true = picked, false = not. Null otherwise. */
    picked: Boolean? = null,
    onToggleVisibility: (() -> Unit)? = null,
    /** Picked up to be moved with "Reorder channels". */
    moving: Boolean = false,
    /** "Reorder channels" is on: every channel shows the move marker. */
    reorderMode: Boolean = false,
    /** "Browse by channel name": this row's channel name has the highlight. */
    nameFocused: Boolean = false,
    /** Picture quality seen when this channel last played ("4K", "FHD", "HD", "SD"). */
    quality: String? = null,
    /** Start times of this channel's shows you've set a reminder for. */
    reminderStarts: Set<Long> = emptySet(),
    /** Being recorded: from when to when (shows in this span get a red REC dot). */
    recordingSpan: Pair<Long, Long>? = null,
    /** Start times of shows set to record (a red dot too). */
    scheduledStarts: Set<Long> = emptySet(),
    /** Width of the shows part of the row, measured once for the whole guide (null: measure here). */
    programAreaWidth: Dp? = null
) {
    val windowEnd = windowStart + guideWindowMs(settings)
    val cellShape = RoundedCornerShape(liveCorner())
    val modern = ModernLook.on
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(rowHeight)
            .padding(vertical = 2.dp)
            .graphicsLayer { alpha = if (visible == false) 0.45f else 1f }
            .then(if (onToggleVisibility != null) Modifier.clickable(role = Role.Button, onClick = onToggleVisibility) else Modifier)
    ) {
        // Channel cell
        // The channel cell is never highlighted; the program under the cursor is.
        // …except while it's being moved with Reorder channels.
        val channelFocused = moving || nameFocused
        // The channel that's playing: a red outline around its channel cell (not the shows).
        // (A glow drawn behind the see-through cell showed as darker boxes inside it.)
        val playingMark = isPlaying && settings.markPlayingChannel && !reorderMode && !moving && !nameFocused
        // The channel picked up to move: its own color (gold), apart from the highlight.
        val cell = if (moving) LiveCellColors(NuvioTheme.colors.Rating, NuvioTheme.colors.Rating, LiveLook.HighlightInk)
            else if (modern) com.nuvio.tv.livetv.modern.modernRowColors(nameFocused, isPlaying)
            else liveCellColors(focused = nameFocused, idle = guideSurface())
        Row(
            modifier = Modifier
                .width(channelColWidth)
                .fillMaxHeight()
                .padding(end = 6.dp)
                .glassTile(
                    cell.background,
                    // Modern: the playing channel is the grey row with a LIVE tag, not a red outline.
                    if (playingMark && !modern) NuvioTheme.colors.Error
                    else if (cell.border == Color.Transparent) (if (modern) Color.Transparent else GuideGlassEdge) else cell.border,
                    cellShape,
                    // Same as the group tiles: thin, and thicker only when highlighted (the red
                    // playing outline stays thick so it can still be seen).
                    edgeWidth = if (channelFocused || (playingMark && !modern)) 2.dp else 1.dp
                )
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (settings.detailedNames) {
                if (settings.showChannelLogos) {
                    ChannelLogo(channel.logo, backup = channel.logoBackup, size = gdp(26f))
                    Spacer(Modifier.width(10.dp))
                }
                val label = remember(channelName) { guideFeedLabel(channelName) }
                val subtitle = remember(label, settings.showChannelNumbers, channel.number) {
                    listOfNotNull(label.second, channel.number.takeIf { settings.showChannelNumbers }?.toString())
                        .joinToString("  ·  ")
                }
                Column(Modifier.weight(1f)) {
                    LiveText(label.first, color = cell.text, size = gsp(14f), weight = FontWeight.SemiBold,
                        lineHeight = gsp(17f), marquee = focusColumn != null || nameFocused || moving)
                    if (subtitle.isNotBlank()) {
                        LiveText(subtitle, color = cell.text.copy(alpha = 0.78f), size = gsp(12f),
                            lineHeight = gsp(15f))
                    }
                }
            } else {
            if (settings.showChannelNumbers) {
                LiveText(
                    channel.number.toString(),
                    // Wide enough for this list's longest number, right-aligned so every number
                    // sits the same short distance from the logo regardless of digit count
                    // (previously left-aligned, which pushed short numbers like "7" away from
                    // the logo by the width of the group's longest number, e.g. "1205").
                    modifier = Modifier.width(gdp(9f * numberDigits + 4f)),
                    align = TextAlign.End,
                    color = if (channelFocused) cell.text else NuvioTheme.colors.TextSecondary,
                    size = gsp(14f),
                    weight = FontWeight.Medium
                )
                Spacer(Modifier.width(6.dp))
            }
            if (settings.showChannelLogos) {
                ChannelLogo(channel.logo, backup = channel.logoBackup, size = (rowHeight - 12.dp).coerceAtLeast(18.dp))
                Spacer(Modifier.width(8.dp))
            }
            if (settings.showChannelNames) {
                    val lines = if (settings.twoLineChannelNames) 2 else 1
                LiveText(
                    channelName,
                    modifier = Modifier.weight(1f),
                    color = cell.text,
                    size = gsp(14f),
                    weight = if (isPlaying) FontWeight.Bold else FontWeight.Normal,
                        maxLines = lines,
                        lineHeight = if (lines > 1) gsp(16f) else androidx.compose.ui.unit.TextUnit.Unspecified,
                        marquee = lines == 1 && (focusColumn != null || nameFocused || moving)
                )
            } else {
                Spacer(Modifier.weight(1f))
                }
            }
            if (modern && playingMark) {
                com.nuvio.tv.livetv.modern.ModernLiveTag()
                Spacer(Modifier.width(6.dp))
            }
            // Quality badge, from the last time this channel played. (Not while managing
            // visibility, so the eye at the end always has room.)
            if (quality != null && !reorderMode && !moving && visible == null) {
                LiveText(
                    quality,
                    modifier = Modifier
                        .border(1.dp, if (channelFocused) cell.text else NuvioTheme.colors.TextTertiary, RoundedCornerShape(3.dp))
                        .padding(horizontal = 3.dp),
                    color = if (channelFocused) cell.text else NuvioTheme.colors.TextSecondary,
                    size = gsp(9f),
                    weight = FontWeight.Bold
                )
                Spacer(Modifier.width(4.dp))
            }
            // Catch-up available on this channel (not while managing visibility, like quality).
            if (channel.catchup != null && !reorderMode && !moving && visible == null) {
                Icon(
                    imageVector = Icons.Default.History,
                    contentDescription = stringResource(R.string.iptv_bar_catchup),
                    tint = if (channelFocused) cell.text else NuvioTheme.colors.TextSecondary,
                    modifier = Modifier.size(gdp(14f))
                )
                Spacer(Modifier.width(3.dp))
            }
            if (isFavorite && !reorderMode && !moving) {
                Icon(
                    imageVector = Icons.Default.Star,
                    contentDescription = stringResource(R.string.iptv_calendar_pick_favorite),
                    tint = NuvioTheme.colors.Rating,
                    modifier = Modifier.size(gdp(14f))
                )
            }
            // Reordering: every channel shows the up/down marker; the one picked up in its color.
            if (reorderMode || moving) {
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Default.SwapVert,
                    contentDescription = androidx.compose.ui.res.stringResource(if (moving) com.nuvio.tv.R.string.iptv_settings_moving else com.nuvio.tv.R.string.iptv_guide_can_be_moved),
                    tint = if (moving || nameFocused) cell.text else NuvioTheme.colors.TextSecondary,
                    modifier = Modifier.size(gdp(18f))
                )
            }
            // Copy channels to a group: a tick on the channels picked.
            if (picked == true) {
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = stringResource(R.string.iptv_gx_a11y_picked),
                    tint = if (channelFocused || nameFocused) cell.text else NuvioTheme.colors.Secondary,
                    modifier = Modifier.size(gdp(16f))
                )
            }
            // Manage visibility: an eye for shown channels, a crossed-out eye for hidden ones.
            if (visible != null) {
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = if (visible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                    contentDescription = androidx.compose.ui.res.stringResource(if (visible) com.nuvio.tv.R.string.iptv_guide_shown else com.nuvio.tv.R.string.iptv_guide_hidden),
                    // On the highlight, the highlight's text color (the accent color vanished on it).
                    tint = when {
                        channelFocused || nameFocused -> cell.text.copy(alpha = if (visible) 1f else 0.6f)
                        visible -> NuvioTheme.colors.Secondary
                        else -> NuvioTheme.colors.TextTertiary
                    },
                    modifier = Modifier.size(gdp(18f))
                )
            }
        }

        // Program blocks
        ProgramArea(programAreaWidth, Modifier.weight(1f).fillMaxHeight()) { totalW ->
            fun xOf(t: Long): Dp = totalW * ((t.coerceIn(windowStart, windowEnd) - windowStart) / guideWindowMs(settings).toFloat())

            // Worked out once per change of shows or time window, not on every redraw.
            val laid = remember(programs, windowStart, windowEnd) { layOutRow(programs, windowStart, windowEnd) }
            val visible = laid.visible
            // Highlighted in the program column: the whole empty row lights up, keeping its text
            // (in bold), instead of a small half-hour "No information" block.
            // (Also while the highlight is on the channel itself: a show lights up then too, and
            // the empty row showed a half-hour "No information" block instead.)
            val emptyRowFocused = visible.isEmpty() && focusColumn != null
            if (visible.isEmpty()) {
                val emptyColors = liveCellColors(
                    focused = emptyRowFocused,
                    idle = guideSurface().copy(alpha = 0.55f)
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 3.dp)
                        .clip(cellShape)
                        .background(emptyColors.background)
                        .border(2.dp, if (emptyColors.border == Color.Transparent) LiveLook.Tint.copy(alpha = 0.09f) else emptyColors.border, cellShape)
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    androidx.compose.material3.Text(
                        // The channel's name, so you can see what the row is (24/7 channels'
                        // names also say what's on). Dim and italic: nothing's actually listed.
                        text = channelName,
                        color = if (emptyRowFocused) emptyColors.text else NuvioTheme.colors.TextTertiary,
                        fontSize = gsp(14f),
                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                        fontWeight = if (emptyRowFocused) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            // Every show (and gap) but the highlighted one is painted in one go (see GuideRowStrip);
            // the highlighted show stays a full block, so its title can scroll.
            val gapFill = guideSurface().copy(alpha = 0.55f)
            val idleFill = guideSurface()
            val strip = ArrayList<StripItem>()
            val noInfoText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_no_information)
            if (visible.isNotEmpty()) {
                // Gaps in a channel's listings (nothing listed for a while, then shows again).
                laid.gaps.forEach { (from, to) ->
                    val gx = xOf(from)
                    val gw = xOf(to) - gx
                    if (gw > 4.dp) strip += StripItem(
                        x = gx, width = gw,
                        // Something is on; the guide just doesn't say what.
                        title = if (gw > 90.dp) noInfoText else "",
                        subtitle = null,
                        fill = gapFill, edge = LiveLook.Tint.copy(alpha = 0.09f),
                        text = NuvioTheme.colors.TextTertiary, italic = true
                    )
                }
            }
            var focusedShow: (@Composable () -> Unit)? = null
            visible.forEach { p ->
                val x = xOf(p.startMs)
                val w = (xOf(p.stopMs) - x).coerceAtLeast(2.dp)
                val schedule = p.channelNameSchedule
                val live = schedule == null && now >= p.startMs && now < p.stopMs
                val past = p.stopMs <= now
                val isFocused = focusColumn != null && focusedBlock?.program == p
                val marks = titleMarks(p.titleForGuide(englishEvent))
                // A listing with no real show ("No information", "Programming", …) shows the
                // translated placeholder; the stored title stays English so the
                // placeholder checks keep matching it.
                val shownTitle = if (LiveTvRepository.isPlaceholderTitle(marks.title)) noInfoText else marks.title
                val subtitle = when {
                    schedule != null -> channelNameScheduleLabel(schedule)
                    settings.showProgramTimes && w > 64.dp -> formatRange(p.startMs, p.stopMs, settings.use24HourClock)
                    else -> null
                }
                val episode = p.episode?.takeIf { settings.showEpisodeNumbers && it.length <= 12 }
                val reminder = schedule == null && p.startMs in reminderStarts
                val recording = schedule == null && ((recordingSpan != null && p.stopMs > recordingSpan.first && p.startMs < recordingSpan.second) ||
                    p.startMs in scheduledStarts)
                val catchup = schedule == null && past && channel.catchup != null
                if (isFocused) {
                    val colors = liveCellColors(
                        focused = true,
                        idle = idleFill,
                        idleText = if (past) NuvioTheme.colors.TextSecondary else NuvioTheme.colors.TextPrimary
                    )
                    focusedShow = {
                        ProgramBlock(
                            title = guideTitle(marks.title),
                            // "Show times in the guide": start and end under the title.
                            subtitle = subtitle,
                            x = x, width = w,
                            colors = colors,
                            focused = true,
                            progress = if (live) p.progress(now) else null,
                            continuesLeft = p.startMs < windowStart,
                            liveTag = schedule == null && marks.live && !past,
                            newTag = schedule == null && marks.isNew,
                            episode = episode,
                            reminder = reminder,
                            recording = recording,
                            catchup = catchup
                        )
                    }
                } else {
                    strip += StripItem(
                        x = x, width = w,
                        title = (if (p.startMs < windowStart) "‹ " else "") + guideTitle(marks.title),
                        subtitle = subtitle,
                        // One color for every show (the progress bar already marks what's on now).
                        fill = idleFill, edge = GuideGlassEdge,
                        text = if (past) NuvioTheme.colors.TextSecondary else NuvioTheme.colors.TextPrimary,
                        progress = if (live) p.progress(now) else null,
                        liveTag = schedule == null && marks.live && !past,
                        newTag = schedule == null && marks.isNew,
                        episode = episode,
                        reminder = reminder,
                        catchup = catchup,
                        recording = recording
                    )
                }
            }
            if (strip.isNotEmpty()) GuideRowStrip(
                strip, programTextMeasurer, titleSize = gsp(14f), smallSize = gsp(12f),
                dotSize = gdp(9f), iconSize = gdp(13f)
            )
            focusedShow?.invoke()
            // Highlight for an empty slot under the cursor.
            if (focusColumn != null && focusedBlock != null && focusedBlock.program == null && !emptyRowFocused) {
                val x = xOf(focusedBlock.startMs)
                val w = (xOf(focusedBlock.stopMs) - x).coerceAtLeast(2.dp)
                ProgramBlock(
                    title = noInfoText, subtitle = null, x = x, width = w,
                    colors = liveCellColors(focused = true, idle = guideSurface()),
                    focused = true, progress = null, continuesLeft = false
                )
            }
        }
    }
}

/** A row's shows inside the time window, and the gaps between them (nothing listed). */
private class RowLayout(val visible: List<EpgProgram>, val gaps: List<Pair<Long, Long>>)

private fun layOutRow(programs: List<EpgProgram>, windowStart: Long, windowEnd: Long): RowLayout {
    val visible = programs.filter { it.stopMs > windowStart && it.startMs < windowEnd }
    if (visible.isEmpty()) return RowLayout(visible, emptyList())
    val gaps = ArrayList<Pair<Long, Long>>()
    var cursor = windowStart
    for (p in visible.sortedBy { it.startMs }) {
        if (p.startMs - cursor > 60_000L) gaps += cursor to p.startMs
        cursor = maxOf(cursor, p.stopMs)
    }
    if (windowEnd - cursor > 60_000L) gaps += cursor to windowEnd
    return RowLayout(visible, gaps)
}

/**
 * The shows part of a guide row. The guide measures its width once and hands it to every row;
 * measuring inside each row (BoxWithConstraints) costs an extra layout pass per row, which made
 * scrolling the guide heavier on slower boxes. Measured here only until the guide's width is known.
 */
@Composable
internal fun ProgramArea(width: Dp?, modifier: Modifier, content: @Composable androidx.compose.foundation.layout.BoxScope.(Dp) -> Unit) {
    if (width != null && width > 0.dp) Box(modifier) { content(width) }
    else BoxWithConstraints(modifier) { content(maxWidth) }
}

@Composable
private fun ProgramBlock(
    title: String,
    subtitle: String?,
    x: Dp,
    width: Dp,
    colors: LiveCellColors,
    focused: Boolean,
    progress: Float?,
    continuesLeft: Boolean,
    /** On live (sports, events): a red LIVE tag before the title. */
    liveTag: Boolean = false,
    /** A new episode: a NEW tag after the title. */
    newTag: Boolean = false,
    /** Short episode number ("S2 E14"), shown after the title when there's room. */
    episode: String? = null,
    /** You've set a reminder for it: a bell. */
    reminder: Boolean = false,
    /** Already shown, and the channel has catch-up: a replay symbol. */
    catchup: Boolean = false,
    /** Being recorded: a red dot before the title. */
    recording: Boolean = false
) {
    val shape = RoundedCornerShape(liveCorner())
    Box(
        modifier = Modifier
            .offset(x = x)
            .width(width)
            .fillMaxHeight()
            .padding(horizontal = 3.dp)
            // A soft glass edge on every tile (not focused ones only), to match the bar and header.
            .glassTile(colors.background, if (colors.border == Color.Transparent) GuideGlassEdge else colors.border, shape, clipChildren = progress != null)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (recording && width > 40.dp) {
                    Box(Modifier.size(gdp(9f)).clip(RoundedCornerShape(50)).background(LIVE_RED))
                    Spacer(Modifier.width(6.dp))
                }
                if (liveTag && width > 90.dp) {
                    LiveTag(stringResource(R.string.iptv_gx_tag_live), LIVE_RED, LiveLook.OnImage)
                    Spacer(Modifier.width(6.dp))
                }
                // The focused program scrolls when its title doesn't fit, like TiviMate.
                LiveText(
                    (if (continuesLeft) "‹ " else "") + title,
                    modifier = Modifier.weight(1f, fill = false),
                    color = colors.text,
                    size = gsp(14f),
                    marquee = focused
                )
                // Extras only where there's room, so short shows keep their title.
                if (width > 150.dp) {
                    episode?.let {
                        Spacer(Modifier.width(6.dp))
                        LiveText(it, color = colors.text.copy(alpha = 0.6f), size = gsp(12f))
                    }
                    if (newTag) {
                        Spacer(Modifier.width(6.dp))
                        LiveTag(stringResource(R.string.iptv_gx_tag_new), NuvioTheme.colors.Secondary, NuvioTheme.colors.OnSecondary)
                    }
                }
                if (reminder && width > 60.dp) {
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Default.Notifications, contentDescription = stringResource(R.string.iptv_gx_a11y_reminder_set), tint = colors.text, modifier = Modifier.size(gdp(13f)))
                }
                if (catchup && width > 60.dp) {
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Default.History, contentDescription = stringResource(R.string.iptv_bar_catchup), tint = colors.text.copy(alpha = 0.8f), modifier = Modifier.size(gdp(13f)))
                }
            }
            subtitle?.let {
                LiveText(
                    it,
                    modifier = Modifier.fillMaxWidth(),
                    // Dimmer than the title, so the times sit back; a little brighter on the
                    // highlighted show so they stay readable on a solid highlight.
                    color = colors.text.copy(alpha = if (focused) 0.6f else 0.42f),
                    size = gsp(12f),
                    marquee = focused
                )
            }
        }
        progress?.let {
            // Inside the outline (which is 2 dp wide), not over it; the bottom corners follow the tile's.
            val inner = (liveCorner() - 2.dp).coerceAtLeast(0.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 2.dp, end = 2.dp, bottom = 2.dp)
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(bottomStart = inner, bottomEnd = inner))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(it)
                        .fillMaxHeight()
                        .background(NuvioTheme.colors.Secondary.copy(alpha = 0.9f))
                )
            }
        }
    }
}

/** The empty preview's words. The guide draws them over this spot too, so both use this and wrap alike. */
@Composable
internal fun PreviewHint(text: String, modifier: Modifier = Modifier) {
    LiveText(
        text,
        modifier = modifier.padding(horizontal = 16.dp),
        color = NuvioTheme.colors.TextSecondary,
        size = LiveType.Body,
        maxLines = 3,
        align = TextAlign.Center
    )
}

@Composable
internal fun EmptyGuideMessage(title: String, body: String?, action: String?) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        LiveText(title, size = LiveType.Large, weight = FontWeight.SemiBold, maxLines = 2, align = TextAlign.Center)
        body?.let {
            Spacer(Modifier.height(8.dp))
            LiveText(it, color = NuvioTheme.colors.TextSecondary, maxLines = 3, align = TextAlign.Center)
        }
        if (action != null) {
            Spacer(Modifier.height(18.dp))
            LiveText(action, color = NuvioTheme.colors.Secondary, weight = FontWeight.SemiBold)
        }
    }
}

// ==================================================================== group panel
