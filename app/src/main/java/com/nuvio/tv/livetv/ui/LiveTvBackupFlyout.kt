package com.nuvio.tv.livetv.ui

import androidx.compose.foundation.background
import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.mobile.mobileTap
import com.nuvio.tv.mobile.mobileTapBeside
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Backup channels from the right edge (Right twice in full screen): this channel's other copies,
 * in overlay mode's look and Guide Size, with what's on and where each comes from. OK switches to
 * the highlighted copy; holding OK opens its options ([onLongPress]); Left or Back closes it.
 * [menuOpen]: that menu is up, so the flyout doesn't close itself and takes the remote back after.
 */
@Composable
internal fun LiveTvBackupFlyout(
    viewModel: LiveTvViewModel,
    channels: List<LiveChannel>,
    playingKey: String?,
    onPick: (LiveChannel) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: (LiveChannel) -> Unit = {},
    menuOpen: Boolean = false,
    gameTitle: String = "",
    gameChannels: List<LiveChannel> = emptyList(),
    /** What a game channel's guide says about the game ([EpgProgram]: what's on it now), for its row. */
    gameGuide: (LiveChannel, EpgProgram?) -> com.nuvio.tv.livetv.sports.GuideLine? = { _, _ -> null },
    /** The Modern look's "Edit order" pill opens Channel Order; null leaves the pill out. */
    onEditOrder: (() -> Unit)? = null
) {
    androidx.compose.runtime.CompositionLocalProvider(
        LocalOverlayScale provides 1f,
        LocalOverlayRowScale provides 1f
    ) {
        BackupFlyoutContent(viewModel, channels, gameTitle, gameChannels, playingKey, onPick, onClose, modifier, onLongPress, menuOpen, gameGuide, onEditOrder)
    }
}

@Composable
internal fun BackupFlyoutContent(
    viewModel: LiveTvViewModel,
    copies: List<LiveChannel>,
    gameTitle: String,
    gameChannels: List<LiveChannel>,
    playingKey: String?,
    onPick: (LiveChannel) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier,
    onLongPress: (LiveChannel) -> Unit,
    menuOpen: Boolean,
    gameGuide: (LiveChannel, EpgProgram?) -> com.nuvio.tv.livetv.sports.GuideLine?,
    onEditOrder: (() -> Unit)?
) {
    val modern = ModernLook.on
    val editable = modern && onEditOrder != null
    val programs by viewModel.programs.collectAsStateWithLifecycle()
    val now by viewModel.now.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val playlistNames by viewModel.playlistNames.collectAsStateWithLifecycle()
    val checks = if (settings.groupDuplicateChannels) stationChecks(viewModel, playingKey, copies, showResults = true) else emptyMap()
    // A game's other channels and this channel's copies together, under the headings chosen in
    // Channel Order (playlist / add-on, quality or none); one list to move through.
    val sections = rememberBackupSections(copies, gameChannels, settings, playlistNames)
    val channels = remember(sections) { sections.flatMap { it.channels } }
    val gameKeys = remember(gameChannels) { gameChannels.mapTo(HashSet()) { it.key } }
    val sameKeys = remember(copies, gameChannels, playingKey) { sameChannelKeys(copies, gameChannels, playingKey) }
    val headed = sections.any { it.title.isNotBlank() }
    // The list row of each channel (headings take a row each).
    val rowOf = remember(sections, headed) {
        var r = 0
        val out = IntArray(channels.size)
        var i = 0
        sections.forEach { sec -> if (headed) r++; sec.channels.forEach { _ -> out[i++] = r++ } }
        out
    }
    fun rowAt(i: Int): Int = rowOf.getOrElse(i) { i }
    // Opens on the first copy that isn't the one playing.
    var index by remember { mutableIntStateOf(channels.indexOfFirst { it.key != playingKey }.coerceAtLeast(0)) }
    // The list can gain a row while it stays open ("Keep list open"): the cursor stays on its channel.
    var shownChannels by remember { mutableStateOf(channels) }
    if (shownChannels !== channels) {
        val k = shownChannels.getOrNull(index)?.key
        shownChannels = channels
        channels.indexOfFirst { it.key == k }.takeIf { it >= 0 }?.let { index = it }
    }
    var activity by remember { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (rowAt(index) - 3).coerceAtLeast(0))
    ChannelGuideWindow(viewModel, channels, index, now, settings.epgOffsetMinutes)
    keepVisible(state, rowAt(index))
    // On opening, and again when the long-press menu closes.
    LaunchedEffect(menuOpen) { if (!menuOpen) { delay(60); runCatching { focus.requestFocus() } } }
    // Closes itself after a while without a key press, like overlay mode (not while its menu is up).
    LaunchedEffect(activity, menuOpen) {
        if (menuOpen || com.nuvio.tv.mobile.MobileMode.phoneDevice) return@LaunchedEffect // Touch isn't a key press
        delay(15_000)
        onClose()
    }
    // Holding OK: the highlighted copy's options. By time held, not only by repeats (some
    // HDMI-CEC remotes never repeat), as in the guide.
    val holdScope = rememberCoroutineScope()
    var okHoldJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var longPressFired by remember { mutableStateOf(false) }
    // Only a press that started here counts (not the end of one from before the flyout opened).
    var okDown by remember { mutableStateOf(false) }
    fun openMenu() {
        longPressFired = true
        channels.getOrNull(index)?.let(onLongPress)
    }
    var restingIndex by remember { mutableIntStateOf(-1) }
    LaunchedEffect(index) {
        restingIndex = -1
        delay(900)
        restingIndex = index
    }
    val keys = Modifier
            .focusRequester(focus)
            .onPreviewKeyEvent { e ->
                val isOk = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                if (isOk && e.type == KeyEventType.KeyUp) {
                    okHoldJob?.cancel()
                    if (!okDown) return@onPreviewKeyEvent true
                    okDown = false
                    val heldMs = e.nativeKeyEvent.eventTime - e.nativeKeyEvent.downTime
                    when {
                        longPressFired -> longPressFired = false
                        heldMs >= LONG_PRESS_MS -> { openMenu(); longPressFired = false }
                        index < 0 -> onEditOrder?.invoke()
                        else -> channels.getOrNull(index)?.let(onPick)
                    }
                    return@onPreviewKeyEvent true
                }
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent isOk || e.key == Key.Back
                activity++
                when {
                    e.key == Key.DirectionUp -> index = (index - 1).let {
                        if (it < 0) (if (it == -1 && editable) -1 else channels.lastIndex) else it
                    }.coerceAtLeast(if (editable) -1 else 0)
                    e.key == Key.DirectionDown -> index = (index + 1).let { if (it > channels.lastIndex) 0 else it }
                    isOk -> if (e.nativeKeyEvent.repeatCount == 0) {
                        // A new press: OK is acted on when it's let go, so a hold never switches first.
                        longPressFired = false
                        okDown = true
                        okHoldJob?.cancel()
                        okHoldJob = holdScope.launch {
                            delay(LONG_PRESS_MS)
                            if (!longPressFired) openMenu()
                        }
                    } else if (!longPressFired) {
                        okHoldJob?.cancel()
                        openMenu()
                    }
                    e.key == Key.DirectionLeft || e.key == Key.Back -> onClose()
                }
                true
            }
            .focusable()
    if (modern) {
        val channelName = remember(playingKey, copies) { copies.firstOrNull { it.key == playingKey }?.name ?: viewModel.channelByKey(playingKey)?.name.orEmpty() }
        androidx.activity.compose.BackHandler(enabled = !menuOpen && com.nuvio.tv.mobile.rememberIsPhoneDevice(), onBack = onClose)
        Box(modifier.fillMaxSize().mobileTapBeside(onClose)) { // A tap beside the list closes it
            com.nuvio.tv.livetv.mui.MuiBackupFlyout(
                keys = keys, channelName = channelName, count = channels.size,
                gameTitle = if (gameChannels.isNotEmpty()) gameTitle else "",
                showEdit = editable, editFocused = index < 0, onEdit = { onEditOrder?.invoke() }, state = state,
                list = {
                    var start = 0
                    sections.forEach { sec ->
                        val base = start
                        start += sec.channels.size
                        if (headed) item(key = "head:" + sec.key) { com.nuvio.tv.livetv.mui.MuiBackupHeading(sec.title, sec.addon, sec.channels.size) }
                        itemsIndexed(sec.channels, key = { _, c -> c.key }) { j, ch ->
                            val i = base + j
                            val p = programs[ch.key]?.firstOrNull { now >= it.startMs && now < it.stopMs } ?: viewModel.currentProgram(ch.key)
                            com.nuvio.tv.livetv.mui.MuiBackupRow(
                                modifier = Modifier.mobileTap(onClick = { onPick(ch) }, onLongPress = { onLongPress(ch) })
                                    .spokenTap(androidx.compose.ui.semantics.Role.Button, chosen = ch.key == playingKey, onHold = { onLongPress(ch) }) { onPick(ch) },
                                ch = ch, focused = i == index, playing = ch.key == playingKey, showLogo = settings.showChannelLogos,
                                from = playlistNames[ch.sourceId] ?: ch.sourceName, program = p, now = now,
                                guide = if (ch.key in gameKeys) gameGuide(ch, p) else null,
                                check = checks[ch.key], sameChannel = ch.key in sameKeys
                            )
                        }
                    }
                }
            )
        }
        return
    }
    Column(
        modifier = modifier.width(340.dp).fillMaxHeight().background(PanelDark).then(keys)
    ) {
        PanelHeader {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    LiveText(stringResource(R.string.iptv_player_backups), size = osp(17f), weight = FontWeight.SemiBold)
                    if (gameTitle.isNotBlank() && gameChannels.isNotEmpty()) LiveText(
                        androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_also_showing, gameTitle),
                        color = NuvioTheme.colors.TextSecondary, size = osp(11f), maxLines = 1
                    )
                }
                LiveText("${channels.size}", color = NuvioTheme.colors.TextSecondary, size = osp(12f))
            }
        }
        LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
            var start = 0
            sections.forEach { sec ->
                val base = start
                start += sec.channels.size
                if (headed) item(key = "head:" + sec.key) { FlyoutSection(sec.title, sec.addon, sec.channels.size) }
                itemsIndexed(sec.channels, key = { _, c -> c.key }) { j, ch ->
                    val i = base + j
                    FlyoutRow(
                        viewModel, ch, i == index, i == restingIndex, playingKey, programs, now, settings.showChannelLogos, playlistNames,
                        gameGuide = if (ch.key in gameKeys) gameGuide else null,
                        check = checks[ch.key],
                        sameChannel = ch.key in sameKeys
                    )
                }
            }
        }
    }
}

/** A heading in the backup flyout: a playlist, an add-on ([addon]) or a quality, with how many it holds. */
@Composable
internal fun FlyoutSection(text: String, addon: Boolean, count: Int) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LiveText(
            text.uppercase(),
            color = NuvioTheme.colors.TextSecondary,
            size = osp(11f),
            weight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (addon) {
            Spacer(Modifier.width(6.dp))
            LiveText(
                androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_addon_tag),
                color = NuvioTheme.colors.TextSecondary, size = osp(9f), weight = FontWeight.Bold,
                modifier = Modifier.border(1.dp, NuvioTheme.colors.TextSecondary.copy(alpha = 0.4f), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp)
            )
        }
        Spacer(Modifier.weight(1f))
        LiveText("$count", color = NuvioTheme.colors.TextSecondary, size = osp(11f))
    }
}

@Composable
internal fun FlyoutRow(
    viewModel: LiveTvViewModel,
    ch: LiveChannel,
    isFocused: Boolean,
    resting: Boolean,
    playingKey: String?,
    programs: Map<String, List<EpgProgram>>,
    now: Long,
    showLogos: Boolean,
    playlistNames: Map<String, String>,
    /** A game channel: what its guide says about the game, coloured, before what's on. */
    gameGuide: ((LiveChannel, EpgProgram?) -> com.nuvio.tv.livetv.sports.GuideLine?)? = null,
    /** A copy of the playing channel in a list that also has a game's other channels. */
    check: com.nuvio.tv.livetv.sports.probe.SportsProbeResult? = null,
    sameChannel: Boolean = false
) {
    val p = programs[ch.key]?.firstOrNull { now >= it.startMs && now < it.stopMs }
        ?: viewModel.currentProgram(ch.key)
    val guide = gameGuide?.invoke(ch, p)
    val colors = liveCellColors(focused = isFocused, idle = if (ch.key == playingKey) Color.White.copy(alpha = 0.08f) else Color.Transparent)
    val accent = NuvioTheme.colors.Secondary
    val dim = NuvioTheme.colors.TextSecondary
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(orow(74f))
            .padding(horizontal = 8.dp, vertical = 3.dp)
            .liveCellLook(colors, shape)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showLogos) {
            ChannelLogo(ch.logo, backup = ch.logoBackup, size = 32.dp)
            Spacer(Modifier.width(8.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LiveText(ch.name, color = colors.text, size = osp(15f), modifier = Modifier.weight(1f, fill = false), marquee = isFocused && resting)
                backupQuality(ch.name)?.let { q ->
                    Spacer(Modifier.width(6.dp))
                    LiveText(q, color = dim, size = osp(11f), weight = FontWeight.Bold)
                }
            }
            val from = playlistNames[ch.sourceId] ?: ch.sourceName
            check?.let { com.nuvio.tv.livetv.sports.probe.SportsProbeStatusLine(it, now) }
            // The group always shows here (even when hidden on the play bar): it's what tells
            // same-named copies apart (UK, World, another language).
            LiveText(
                listOfNotNull(
                    from.takeIf { it.isNotBlank() }, ch.group.takeIf { it.isNotBlank() },
                    if (ch.key == playingKey) androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_watching) else null,
                    if (sameChannel) androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_same_channel) else null
                ).joinToString(" · "),
                color = dim, size = osp(12f), maxLines = 1,
                marquee = isFocused && resting
            )
            if (guide != null) {
                // "● Showing it now · Man City v Fulham", in the guide's colour (white on a solid highlight).
                val gc = com.nuvio.tv.livetv.sports.guideColor(guide.kind, NuvioTheme.colors.Secondary)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).clip(androidx.compose.foundation.shape.CircleShape).background(gc))
                    Spacer(Modifier.width(5.dp))
                    LiveText(
                        guide.text + (p?.title?.let { " · " + titleMarks(it).title } ?: ""),
                        color = gc, size = osp(13f), weight = FontWeight.SemiBold,
                        marquee = isFocused && resting,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            } else LiveText(
                p?.title?.let { titleMarks(it).title } ?: androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_no_program_info),
                color = if (p == null) NuvioTheme.colors.TextTertiary else accent,
                size = osp(13f),
                marquee = isFocused && resting
            )
            if (p != null) {
                Spacer(Modifier.height(3.dp))
                ProgressBar(
                    p.progress(now),
                    Modifier.fillMaxWidth(),
                    color = null,
                    trackColor = null
                )
            }
        }
        if (ch.key == playingKey) {
            Icon(Icons.Default.PlayArrow, contentDescription = stringResource(R.string.iptv_mx_a11y_playing), tint = accent, modifier = Modifier.size(odp(20f)))
        }
    }
}
