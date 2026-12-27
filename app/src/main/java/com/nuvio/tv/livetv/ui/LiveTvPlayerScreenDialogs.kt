package com.nuvio.tv.livetv.ui

import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.player.LiveTrackOption
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading
import kotlinx.coroutines.delay
import android.content.Context
import androidx.compose.runtime.SideEffect
import androidx.lifecycle.repeatOnLifecycle

@Composable
internal fun TrackDialog(
    title: String,
    options: List<LiveTrackOption>,
    allowOff: Boolean,
    /** Extra caption tracks, behind "More caption tracks" (hidden when there are none). */
    more: List<LiveTrackOption> = emptyList(),
    /** Shown above the list when it has nothing to pick ("No captions on this channel"). */
    note: String? = null,
    onPick: (LiveTrackOption?) -> Unit,
    onDismiss: () -> Unit
) {
    val first = remember { FocusRequester() }
    // Opened already when one of the extra tracks is the one on.
    var showMore by remember { mutableStateOf(more.any { it.selected }) }
    LiveDialog(onDismiss = onDismiss, width = com.nuvio.tv.ui.components.NuvioMenuWidth) {
        LiveText(title, size = LiveType.Large, weight = FontWeight.Bold, modifier = Modifier.spokenHeading())
        Spacer(Modifier.height(12.dp))
        if (options.isEmpty() && !allowOff) {
            LiveText(stringResource(R.string.iptv_player_no_tracks_available), color = NuvioTheme.colors.TextSecondary)
        }
        note?.let {
            LiveText(it, color = NuvioTheme.colors.TextSecondary)
            Spacer(Modifier.height(8.dp))
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (allowOff) {
                item {
                    LiveFocusRow(modifier = Modifier.fillMaxWidth().focusRequester(first), onClick = { onPick(null) }) { f ->
                        LiveText(stringResource(R.string.iptv_player_off), color = focusedTextColor(f))
                    }
                }
            }
            items(options) { o ->
                val isFirst = !allowOff && o == options.first()
                LiveFocusRow(
                    modifier = Modifier.fillMaxWidth().then(if (isFirst) Modifier.focusRequester(first) else Modifier),
                    selected = o.selected,
                    onClick = { onPick(o) }
                ) { f ->
                    LiveText((if (o.selected) "✓  " else "") + o.label, color = if (o.selected && !f) NuvioTheme.colors.OnSecondary else focusedTextColor(f))
                }
            }
            if (more.isNotEmpty()) {
                item {
                    LiveFocusRow(modifier = Modifier.fillMaxWidth(), onClick = { showMore = !showMore }) { f ->
                        LiveText(
                            (if (showMore) "▾  " else "▸  ") + stringResource(R.string.iptv_gp_more_captions),
                            color = focusedTextColor(f).copy(alpha = 0.85f)
                        )
                    }
                }
                if (showMore) {
                    items(more) { o ->
                        LiveFocusRow(
                            modifier = Modifier.fillMaxWidth().padding(start = 18.dp),
                            selected = o.selected,
                            onClick = { onPick(o) }
                        ) { f ->
                            LiveText((if (o.selected) "✓  " else "") + o.label, color = if (o.selected && !f) NuvioTheme.colors.OnSecondary else focusedTextColor(f))
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
}

/**
 * The bar's backup button: this channel's other copies (same name, any quality, any playlist,
 * hidden ones too). The one playing is marked; OK on another switches to it; holding OK opens
 * that copy's options ([onLongPress]). [focusKey] is the copy highlighted on opening, if set.
 */
@Composable
internal fun BackupChannelsDialog(
    viewModel: LiveTvViewModel,
    channels: List<LiveChannel>,
    playingKey: String?,
    gameTitle: String = "",
    gameChannels: List<LiveChannel> = emptyList(),
    /** What a game channel's guide says about the game, for its line. */
    gameGuide: (LiveChannel) -> com.nuvio.tv.livetv.sports.GuideLine? = { null },
    nowTitle: (String) -> String?,
    onPick: (LiveChannel) -> Unit,
    onDismiss: () -> Unit,
    anchor: androidx.compose.ui.geometry.Rect? = null,
    onLongPress: (LiveChannel) -> Unit = {},
    startKey: String? = null,
    showGroup: Boolean = true,
    settings: com.nuvio.tv.livetv.model.LiveTvSettings,
    playlistNames: Map<String, String>
) {
    val first = remember { FocusRequester() }
    val colors = NuvioTheme.colors
    // A game's other channels and this channel's copies together, under the headings chosen in
    // Channel Order (playlist / add-on, quality or none).
    val checks = if (settings.groupDuplicateChannels) stationChecks(viewModel, playingKey, channels, showResults = true) else emptyMap()
    val copies = channels
    val sections = rememberBackupSections(copies, gameChannels, settings, playlistNames)
    val all = remember(sections) { sections.flatMap { it.channels } }
    val guideList = androidx.compose.foundation.lazy.rememberLazyListState()
    val guideBlock by remember(guideList) { androidx.compose.runtime.derivedStateOf { guideList.firstVisibleItemIndex / 8 } }
    val time by viewModel.now.collectAsStateWithLifecycle()
    ChannelGuideWindow(viewModel, all, guideBlock * 8, time, settings.epgOffsetMinutes)
    val headed = sections.any { it.title.isNotBlank() }
    val gameKeys = remember(gameChannels) { gameChannels.mapTo(HashSet()) { it.key } }
    val sameKeys = remember(copies, gameChannels, playingKey) { sameChannelKeys(copies, gameChannels, playingKey) }
    val firstOfSection = remember(sections) {
        var i = 0
        sections.associate { sec -> (i to sec).also { i += sec.channels.size } }
    }
    val focusKey = startKey?.takeIf { k -> all.any { it.key == k } }
        ?: all.firstOrNull { it.key != playingKey }?.key ?: all.first().key
    // A small flyout above the button (a centered panel if the button's spot isn't known yet).
    LiveDialog(onDismiss = onDismiss, width = 260.dp, anchor = anchor, minWidth = 240.dp, corner = 12.dp, pad = 10.dp) {
        LiveText(stringResource(R.string.iptv_player_backups), size = LiveType.Body, weight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp))
        if (gameTitle.isNotBlank() && gameChannels.isNotEmpty()) LiveText(
            androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_also_showing, gameTitle),
            size = LiveType.Tiny, color = colors.TextSecondary, maxLines = 1, modifier = Modifier.padding(horizontal = 4.dp)
        )
        Spacer(Modifier.height(6.dp))
        androidx.compose.foundation.lazy.LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = 190.dp),
            state = guideList,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            items(all.size, key = { all[it].key }) { i ->
                Column(Modifier.fillMaxWidth()) {
                    if (headed) firstOfSection[i]?.let { sec -> BackupsHeading(sec.title, sec.addon, sec.channels.size) }
                    val ch = all[i]
                    val guide = if (ch.key in gameKeys) gameGuide(ch) else null
                    val playing = ch.key == playingKey
                    LiveFocusRow(
                        modifier = Modifier.fillMaxWidth().then(if (ch.key == focusKey) Modifier.focusRequester(first) else Modifier),
                        selected = playing,
                        onClick = { onPick(ch) },
                        onLongClick = { onLongPress(ch) },
                        horizontalPadding = 10.dp,
                        verticalPadding = 6.dp
                    ) { f ->
                        Column(Modifier.fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                LiveText(ch.name, size = LiveType.Small, color = focusedTextColor(f), weight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f))
                                backupQuality(ch.name)?.let { q ->
                                    Spacer(Modifier.width(6.dp))
                                    LiveText(q, size = LiveType.Tiny, weight = FontWeight.Bold, color = focusedTextColor(f))
                                }
                                if (playing) {
                                    Spacer(Modifier.width(6.dp))
                                    LiveText(stringResource(R.string.iptv_player_watching), size = LiveType.Tiny, color = focusedTextColor(f))
                                }
                                if (ch.key in sameKeys) {
                                    Spacer(Modifier.width(6.dp))
                                    LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_same_channel), size = LiveType.Tiny, color = focusedTextColor(f))
                                }
                            }
                            // A game channel: what its guide says about the game, coloured.
                            checks[ch.key]?.let { com.nuvio.tv.livetv.sports.probe.SportsProbeStatusLine(it, System.currentTimeMillis()) }
                            if (guide != null) {
                                val gc = if (f) focusedTextColor(f) else com.nuvio.tv.livetv.sports.guideColor(guide.kind, colors.Secondary)
                                LiveText("● " + guide.text, size = LiveType.Tiny, color = gc, weight = FontWeight.Bold, maxLines = 1)
                            }
                            // Only the highlighted copy shows where it comes from and what's on.
                            if (f) {
                                val line = listOf(ch.sourceName, ch.group.takeIf { showGroup }.orEmpty(), nowTitle(ch.key)?.let { stringResource(R.string.iptv_backup_menu_now, it) }.orEmpty())
                                    .filter { it.isNotBlank() }.joinToString(" · ")
                                if (line.isNotBlank()) LiveText(line, size = LiveType.Tiny, color = focusedTextColor(f), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
}

/** A heading in the bar's backups list: a playlist, an add-on ([addon]) or a quality, and how many. */
@Composable
private fun BackupsHeading(text: String, addon: Boolean, count: Int) {
    val dim = NuvioTheme.colors.TextSecondary
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        LiveText(text.uppercase(), size = LiveType.Tiny, weight = FontWeight.SemiBold, color = dim, maxLines = 1, modifier = Modifier.spokenHeading().weight(1f, fill = false))
        if (addon) {
            Spacer(Modifier.width(5.dp))
            LiveText(
                androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_addon_tag), size = LiveType.Tiny, weight = FontWeight.Bold, color = dim,
                modifier = Modifier.border(1.dp, dim.copy(alpha = 0.4f), androidx.compose.foundation.shape.RoundedCornerShape(3.dp)).padding(horizontal = 4.dp)
            )
        }
        Spacer(Modifier.weight(1f))
        LiveText("$count", size = LiveType.Tiny, color = dim)
    }
}

/** Picture size, with the same choices as Nuvio's movie player (Fit, Crop, Stretch, Cinema Zoom, …). */
@Composable
internal fun ScreenSizeDialog(
    selected: com.nuvio.tv.ui.screens.player.AspectMode,
    label: (com.nuvio.tv.ui.screens.player.AspectMode) -> String,
    onPick: (com.nuvio.tv.ui.screens.player.AspectMode) -> Unit,
    onDismiss: () -> Unit
) {
    val first = remember { FocusRequester() }
    LiveDialog(onDismiss = onDismiss, width = com.nuvio.tv.ui.components.NuvioMenuWidth) {
        LiveText(stringResource(R.string.iptv_gear_screen_size), size = LiveType.Large, weight = FontWeight.Bold, modifier = Modifier.spokenHeading())
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            com.nuvio.tv.ui.screens.player.AspectMode.entries.forEach { mode ->
                val isSelected = mode == selected
                LiveFocusRow(
                    modifier = Modifier.fillMaxWidth().then(if (isSelected) Modifier.focusRequester(first) else Modifier),
                    selected = isSelected,
                    onClick = { onPick(mode) }
                ) { f ->
                    LiveText((if (isSelected) "✓  " else "") + label(mode), color = focusedTextColor(f))
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
}

internal fun formatDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val sec = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** Resolution, frame rate, codecs and bitrate of what's playing. */
@Composable
internal fun StreamInfoDialog(
    player: androidx.media3.common.Player?,
    channel: LiveChannel,
    shape: com.nuvio.tv.livetv.player.PictureShape = com.nuvio.tv.livetv.player.PictureShape.AUTO,
    captions: String? = null,
    onDismiss: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val textContext = remember(context) { context.withAppLocale() }
    val rows = streamInfoRows(textContext, player, channel, shape, captions)
    val first = remember { FocusRequester() }
    LiveDialog(onDismiss = onDismiss, width = 520.dp) {
        LiveText(stringResource(R.string.iptv_gear_stream_info), size = LiveType.Large, weight = FontWeight.Bold, modifier = Modifier.spokenHeading())
        Spacer(Modifier.height(12.dp))
        rows.forEach { (k, value) ->
            Row(modifier = Modifier.padding(vertical = 3.dp)) {
                LiveText(k, color = NuvioTheme.colors.TextSecondary, size = LiveType.Body, modifier = Modifier.width(130.dp))
                LiveText(value, size = LiveType.Body, maxLines = 2, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(12.dp))
        MenuItem(stringResource(R.string.iptv_menu_close), Modifier.focusRequester(first), onDismiss)
    }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
}

internal fun streamInfoRows(
    c: android.content.Context,
    player: androidx.media3.common.Player?,
    channel: LiveChannel,
    shape: com.nuvio.tv.livetv.player.PictureShape,
    captions: String?
): List<Pair<String, String>> {
    val exo = player as? androidx.media3.exoplayer.ExoPlayer
    val v = exo?.videoFormat
    val a = exo?.audioFormat
    return buildList {
        add(c.getString(R.string.iptv_recui_info_channel) to "${channel.number}  ${channel.name}")
        v?.let { f ->
            if (f.width > 0) add(c.getString(R.string.iptv_pl_si_resolution) to "${f.width} × ${f.height}" + qualityName(c, f.height)?.let { "  ($it)" }.orEmpty())
            val size = exo?.videoSize ?: androidx.media3.common.VideoSize.UNKNOWN
            val par = if (size.width > 0) size.pixelWidthHeightRatio else f.pixelWidthHeightRatio
            val w = if (size.width > 0) size.width else f.width
            val h = if (size.height > 0) size.height else f.height
            com.nuvio.tv.livetv.player.LivePictureShape.aspect(w, h, par, shape)?.let { aspect ->
                val pic = com.nuvio.tv.livetv.player.LivePictureShape
                val note = when {
                    pic.ignoresFlag(w, par, shape) -> "  " + c.getString(R.string.iptv_pl_si_shape_ignored, pic.ratioText(w * par / h))
                    pic.hasFlag(par) -> "  " + c.getString(R.string.iptv_pl_si_shape_stream)
                    else -> ""
                }
                add(c.getString(R.string.iptv_pl_si_shape) to "${pic.ratioText(aspect)}$note")
            }
            if (f.frameRate > 0f) add(c.getString(R.string.iptv_pl_si_frame_rate) to "%.2f fps".format(f.frameRate).replace(".00", ""))
            add(c.getString(R.string.iptv_pl_si_video) to listOfNotNull(f.sampleMimeType?.substringAfter('/'), f.codecs).joinToString(" · ").ifBlank { c.getString(R.string.iptv_pl_si_unknown) })
            val br = if (f.bitrate > 0) f.bitrate else f.averageBitrate
            if (br > 0) add(c.getString(R.string.iptv_pl_si_video_bitrate) to "%.1f Mbps".format(br / 1_000_000f))
        } ?: add(c.getString(R.string.iptv_pl_si_video) to c.getString(R.string.iptv_pl_si_not_known))
        a?.let { f ->
            add(
                c.getString(R.string.iptv_pl_si_audio) to listOfNotNull(
                    f.sampleMimeType?.substringAfter('/'),
                    f.channelCount.takeIf { it > 0 }?.let { n -> when (n) { 1 -> c.getString(R.string.iptv_gt_mono); 2 -> c.getString(R.string.iptv_gt_stereo); 6 -> "5.1"; 8 -> "7.1"; else -> c.getString(R.string.iptv_gt_sound_channels, n) } },
                    f.sampleRate.takeIf { it > 0 }?.let { r -> "${r / 1000} kHz" },
                    f.language
                ).joinToString(" · ")
            )
        }
        captions?.let { add(c.getString(R.string.iptv_pl_si_captions) to it) }
        exo?.let { p -> add(c.getString(R.string.iptv_pl_si_buffered) to "${p.totalBufferedDuration / 1000} s") }
        add(c.getString(R.string.iptv_pl_si_source) to (runCatching { android.net.Uri.parse(channel.url).host }.getOrNull() ?: "—"))
    }
}

private fun qualityName(c: android.content.Context, height: Int): String? = when {
    height >= 1800 -> "4K"
    height >= 1000 -> c.getString(R.string.iptv_pl_si_full_hd)
    height >= 700 -> "HD"
    height > 0 -> "SD"
    else -> null
}

/** A sleep timer's length: "45 minutes", "1 hour", "1.5 hours". */
@Composable
internal fun sleepLengthLabel(minutes: Int): String = when {
    minutes < 60 -> pluralStringResource(R.plurals.profile_idle_minutes, minutes, minutes)
    minutes % 60 == 0 -> pluralStringResource(R.plurals.iptv_settings_hours, minutes / 60, minutes / 60)
    else -> stringResource(R.string.iptv_gt_hours_part, (minutes / 60.0).toString())
}

@Composable
internal fun SleepTimerDialog(onPick: (Int?) -> Unit, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    LiveDialog(onDismiss = onDismiss, width = com.nuvio.tv.ui.components.NuvioMenuWidth) {
        LiveText(stringResource(R.string.iptv_gear_sleep_timer), size = LiveType.Large, weight = FontWeight.Bold, modifier = Modifier.spokenHeading())
        LiveText(stringResource(R.string.iptv_player_stops_playback_after), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            MenuItem(stringResource(R.string.iptv_menu_off), Modifier.focusRequester(first)) { onPick(null) }
            com.nuvio.tv.core.media.SleepTimer.OPTIONS.forEach { m ->
                MenuItem(sleepLengthLabel(m)) { onPick(m) }
            }
        }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
}

/** The order backups are tried in, opened from the player (the same choices as in Settings). */
@Composable
internal fun BackupOrderFromPlayer(onDismiss: () -> Unit) {
    val vm: LiveTvSettingsViewModel = hiltViewModel()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    com.nuvio.tv.ui.screens.settings.BackupOrderDialog(
        settings = settings, playlists = playlists,
        addonNames = { vm.liveStreamAddonNames() },
        groupNames = vm::groupNames,
        onUpdate = vm::update,
        onDismiss = onDismiss
    )
}
