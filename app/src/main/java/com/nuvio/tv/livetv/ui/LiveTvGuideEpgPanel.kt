package com.nuvio.tv.livetv.ui

import com.nuvio.tv.ui.theme.faded
import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.ui.theme.NuvioPrimitives
import com.nuvio.tv.ui.components.SkinPanelKind
import com.nuvio.tv.ui.components.skinPanel
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading
import dev.chrisbanes.haze.hazeEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.collectAsState
import com.nuvio.tv.livetv.model.ChannelPlacement

private data class EpgRow(
    val source: com.nuvio.tv.livetv.model.EpgSourceChannels,
    val entry: com.nuvio.tv.livetv.model.EpgChannelEntry
)

/**
 * "Assign EPG" panel. Styled like Nuvio's own side menu (floating rounded panel, pill-shaped
 * items, accent for the current choice) and laid out like TiviMate's: every loaded guide's
 * channels in one alphabetical list with the source underneath, opened at the current pick or
 * where this channel's name would be. Buttons: Search, Filter by guide, Find, Automatic.
 */
@Composable
internal fun EpgSidePanel(
    channel: LiveChannel,
    sources: List<com.nuvio.tv.livetv.model.EpgSourceChannels>,
    current: com.nuvio.tv.livetv.model.EpgAssignment?,
    automatic: com.nuvio.tv.livetv.model.EpgAssignment?,
    loading: Boolean,
    statusMessage: String?,
    unassignedOnly: Boolean,
    onToggleUnassigned: () -> Unit,
    onFullScan: () -> Unit,
    style: LiveMenuStyle,
    hazeState: dev.chrisbanes.haze.HazeState,
    modifier: Modifier,
    onPick: (com.nuvio.tv.livetv.model.EpgSourceChannels, com.nuvio.tv.livetv.model.EpgChannelEntry) -> Unit,
    onUnassign: () -> Unit,
    /** Left from the list: back to the guide's channels (the panel stays open). */
    onLeft: () -> Unit = {},
    /** Goes up when the guide asks the panel to take the highlight (Right from the channels). */
    focusTick: Int = 0
) {
    var query by remember { mutableStateOf("") }
    var sourceFilter by remember { mutableStateOf<String?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var filterOpen by remember { mutableStateOf(false) }
    val seed = remember(channel.key) { epgSearchSeed(channel.name) }

    // The list is put together away from the screen: with big guides (tens of thousands of
    // channels) filtering and sorting it here made Assign EPG slow to open and to search. The
    // previous list stays up while a new search is worked out; null until the first one is ready.
    var rowsReady by remember { mutableStateOf<List<EpgRow>?>(null) }
    LaunchedEffect(sources, query, sourceFilter, unassignedOnly, current) {
        rowsReady = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val words = query.lowercase().split(Regex("""\s+""")).filter { it.isNotBlank() }
        sources.asSequence()
            .filter { sourceFilter == null || it.sourceId == sourceFilter }
            .flatMap { src ->
                src.channels.asSequence()
                    .filter { e ->
                        // Unassigned: guide channels not feeding any playlist channel yet
                        // (this channel's own pick stays visible).
                        !unassignedOnly || e.id !in src.usedIds ||
                            (current != null && current.sourceId == src.sourceId && current.xmltvId == e.id)
                    }
                    .map { EpgRow(src, it) }
            }
            .filter { r ->
                words.isEmpty() || (r.entry.names + r.entry.id).joinToString(" ").lowercase().let { h -> words.all { it in h } }
            }
            // Each name lowered once, not on every comparison.
            .map { it to it.entry.displayName.lowercase() }
            .sortedWith(compareBy<Pair<EpgRow, String>>({ it.second }, { it.first.source.label }))
            .map { it.first }
            .toList()
        }
    }
    val rows = rowsReady ?: emptyList()

    fun anchorIndex(): Int {
        if (rows.isEmpty()) return 0
        (current ?: automatic)?.let { a ->
            val i = rows.indexOfFirst { it.source.sourceId == a.sourceId && it.entry.id == a.xmltvId }
            if (i >= 0) return i
        }
        // The closest name (or id): the same name ignoring case, spaces, symbols, "BR:", "HD"
        // and ".br" first, then the longest shared start. Only then alphabetical.
        epgClosestRow(rows.map { it.entry }, channel.name, channel.tvgName)?.let { return it }
        val key = seed.lowercase()
        val i = rows.indexOfFirst { it.entry.displayName.lowercase() >= key }
        return if (i >= 0) i else rows.lastIndex
    }

    val listState = rememberLazyListState()
    var focusIndex by remember { mutableIntStateOf(-1) }
    val itemFocus = remember { FocusRequester() }
    val buttonsFocus = remember { FocusRequester() }
    val chipsFocus = remember { FocusRequester() }
    val panelScope = rememberCoroutineScope()
    // Where the highlight is: in this panel, or back on the guide's channels.
    var panelFocused by remember { mutableStateOf(false) }
    var initialFocusDone by remember { mutableStateOf(false) }

    /** Into the list: the remembered row if it's on screen, otherwise the first one showing. */
    fun focusList() {
        if (rows.isEmpty()) return
        panelScope.launch {
            val visible = listState.layoutInfo.visibleItemsInfo.map { it.index }
            if (focusIndex !in visible) {
                if (visible.isEmpty()) listState.scrollToItem(0)
                focusIndex = visible.firstOrNull() ?: 0
            }
            repeat(2) { androidx.compose.runtime.withFrameNanos { } }
            runCatching { itemFocus.requestFocus() }
        }
    }
    LaunchedEffect(focusTick) {
        if (focusTick == 0) return@LaunchedEffect
        delay(40)
        runCatching { itemFocus.requestFocus() }.onFailure { runCatching { buttonsFocus.requestFocus() } }
    }
    var jumpToken by remember { mutableIntStateOf(0) }

    LaunchedEffect(rowsReady, jumpToken) {
        // Not put together yet: wait (focus goes in once the list is there).
        if (rowsReady == null) return@LaunchedEffect
        // Worked out away from the screen: with a big guide, finding the closest name went through
        // every guide channel and froze the app until Android closed it.
        val idx = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { anchorIndex() }
        focusIndex = idx
        // Only takes the highlight when it opens, or while you're already in the panel: picking
        // a guide channel changes this list too, and that used to pull the highlight back in
        // here right after it had gone back to the guide.
        val takeFocus = panelFocused || !initialFocusDone
        initialFocusDone = true
        if (rows.isNotEmpty()) {
            listState.scrollToItem((idx - 4).coerceAtLeast(0))
            repeat(2) { androidx.compose.runtime.withFrameNanos { } }
            if (takeFocus) runCatching { itemFocus.requestFocus() }
        } else if (takeFocus) {
            runCatching { buttonsFocus.requestFocus() }
        }
    }

    // Opens like Nuvio's menu: a quick fade and scale from its corner.
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val progress by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = androidx.compose.animation.core.tween(260),
        label = "epgPanel"
    )

    // Panel surface, matching Nuvio's side menu for the chosen menu appearance.
    val amoled = NuvioTheme.colors.BackgroundElevated == NuvioPrimitives.black
    val classic = style == LiveMenuStyle.CLASSIC
    val panelShape = if (classic) androidx.compose.ui.graphics.RectangleShape
    else RoundedCornerShape(com.nuvio.tv.ui.theme.NuvioComponents.tokens.sidebar.panelRadius)
    // The theme's own surfaces (they carry its tint), like the rest of the guide.
    val panelBackground = when {
        classic -> NuvioTheme.colors.Background
        amoled -> NuvioPrimitives.black
        style == LiveMenuStyle.MODERN_BLUR -> NuvioTheme.colors.BackgroundElevated.copy(alpha = 0.65f)
        else -> NuvioTheme.colors.BackgroundElevated.copy(alpha = 0.97f)
    }
    val panelBlur = NuvioTheme.effects.blurPanel

    Column(
        modifier = modifier
            .onFocusChanged { panelFocused = it.hasFocus }
            .fillMaxHeight()
            .width(if (classic) 440.dp else 480.dp)
            .then(if (classic) Modifier else Modifier.padding(top = 24.dp, bottom = 16.dp, end = 20.dp))
            .graphicsLayer {
                alpha = progress
                val sc = 0.92f + 0.08f * progress
                scaleX = sc
                scaleY = sc
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0f)
            }
            .then(
                if (!classic && NuvioTheme.skin.panel != null) Modifier.skinPanel(panelShape, kind = SkinPanelKind.OVER_VIDEO) else Modifier
                    .clip(panelShape)
                    .then(
                        if (style == LiveMenuStyle.MODERN_BLUR) {
                            Modifier.hazeEffect(state = hazeState) {
                                blurRadius = panelBlur
                                noiseFactor = 0.04f
                                inputScale = dev.chrisbanes.haze.HazeInputScale.Fixed(0.66f)
                            }
                        } else Modifier
                    )
                    .background(panelBackground, panelShape)
                    .then(
                        if (!classic) {
                            Modifier.border(1.dp, NuvioTheme.colors.Border.faded(0.9f), panelShape)
                        } else Modifier
                    )
            )
            .padding(
                horizontal = if (classic) NuvioTheme.spacing.card.outer else 16.dp,
                vertical = 20.dp
            )
    ) {
        // Header
        LiveText(stringResource(R.string.iptv_guide_assign_epg), modifier = Modifier.spokenHeading().padding(start = 12.dp), size = LiveType.Headline, weight = FontWeight.ExtraBold)
        val filterName = sources.firstOrNull { it.sourceId == sourceFilter }?.name
        // What the channel uses now: your pick, or the automatic match (handy when a channel shows
        // the wrong listings, e.g. a guide's "Programming" placeholder).
        val using = if (current?.isNone == true) stringResource(R.string.iptv_guide_unassigned_no_guide) else (current ?: automatic)?.let { a ->
            val src = sources.firstOrNull { it.sourceId == a.sourceId }
            val name = src?.channels?.firstOrNull { it.id == a.xmltvId }?.displayName
            stringResource(
                if (current != null) R.string.iptv_gx_assigned else R.string.iptv_gx_automatic_is,
                (if (name != null && name != a.xmltvId) "$name · ${a.xmltvId}" else a.xmltvId) +
                    (src?.let { " · ${it.label}" } ?: "")
            )
        } ?: stringResource(R.string.iptv_gx_automatic_none)
        val sub = statusMessage ?: listOfNotNull(
            channel.name,
            using,
            if (unassignedOnly) stringResource(R.string.iptv_guide_unassigned_channels) else null,
            filterName,
            query.takeIf { it.isNotBlank() }?.let { "\"$it\"" }
        ).joinToString("  ·  ")
        LiveText(sub, modifier = Modifier.padding(start = 12.dp, top = 2.dp), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body, marquee = true)
        Spacer(Modifier.height(14.dp))

        // Buttons, as pills like Nuvio's menu items
        val buttons = listOf<Triple<androidx.compose.ui.graphics.vector.ImageVector, String, () -> Unit>>(
            Triple(Icons.Default.Search, stringResource(R.string.iptv_guide_assign_search)) { searchOpen = true },
            // Toggles the guide's channel list and this list between everything and unassigned only.
            Triple(Icons.Default.FilterAlt, androidx.compose.ui.res.stringResource(if (unassignedOnly) com.nuvio.tv.R.string.iptv_settings_all_channels else com.nuvio.tv.R.string.iptv_guide_unassigned)) { onToggleUnassigned() },
            Triple(Icons.Default.Refresh, androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_full_scan)) { onFullScan() },
            Triple(Icons.Default.LinkOff, androidx.compose.ui.res.stringResource(if (current?.isNone == true) com.nuvio.tv.R.string.iptv_settings_automatic else com.nuvio.tv.R.string.iptv_guide_unassign)) { onUnassign() }
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            buttons.forEachIndexed { i, (icon, label, action) ->
                EpgPanelButton(
                    icon = icon,
                    label = label,
                    style = style,
                    modifier = Modifier
                        .weight(1f)
                        .then(if (i == 0) Modifier.focusRequester(buttonsFocus) else Modifier)
                        .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when {
                                // Keep the highlight inside the panel.
                                e.key == Key.DirectionLeft && i == 0 -> true
                                e.key == Key.DirectionRight && i == buttons.lastIndex -> true
                                e.key == Key.DirectionUp -> true
                                // Down: to the guide choices, or straight to the list. (Left to
                                // itself, Down could land on the guide behind the panel.)
                                e.key == Key.DirectionDown -> {
                                    if (sources.size > 1) runCatching { chipsFocus.requestFocus() } else focusList()
                                    true
                                }
                                else -> false
                            }
                        },
                    onClick = action
                )
            }
        }
        // Which guide to pick from: one tap per guide (with how many channels each has).
        if (sources.size > 1) {
            Spacer(Modifier.height(8.dp))
            val chips = listOf<Pair<String?, String>>(null to stringResource(R.string.iptv_gx_all_guides)) +
                sources.map { it.sourceId to "${it.name} (${it.channels.size})" }
            // clip-check: ok: its buttons keep their size when highlighted
            androidx.compose.foundation.lazy.LazyRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(chips, key = { _, c -> c.first ?: "__all__" }) { i, (id, label) ->
                    EpgPanelButton(
                        icon = if (id == sourceFilter) Icons.Default.Check else Icons.Default.Tv,
                        label = label,
                        style = style,
                        modifier = Modifier
                            .widthIn(min = 104.dp)
                            .then(if (i == 0) Modifier.focusRequester(chipsFocus) else Modifier)
                            .onPreviewKeyEvent { e ->
                                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when {
                                    e.key == Key.DirectionLeft && i == 0 -> true
                                    e.key == Key.DirectionRight && i == chips.lastIndex -> true
                                    e.key == Key.DirectionUp -> { runCatching { buttonsFocus.requestFocus() }; true }
                                    e.key == Key.DirectionDown -> { focusList(); true }
                                    else -> false
                                }
                            },
                        onClick = { sourceFilter = id }
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(NuvioTheme.colors.Border.faded(0.5f))
        )
        Spacer(Modifier.height(8.dp))

        if (rows.isEmpty()) {
            LiveText(
                androidx.compose.ui.res.stringResource(when {
                    loading && sources.isEmpty() -> com.nuvio.tv.R.string.iptv_guide_guides_loading
                    rowsReady == null && sources.isNotEmpty() -> com.nuvio.tv.R.string.iptv_guide_loading_guide_channels
                    sources.isEmpty() -> com.nuvio.tv.R.string.iptv_guide_no_guides_loaded
                    else -> com.nuvio.tv.R.string.iptv_guide_no_guide_channels_match
                }),
                modifier = Modifier.padding(12.dp),
                color = NuvioTheme.colors.TextSecondary,
                maxLines = 3
            )
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        // Up from the top row: back to the guide choices / buttons (not the guide).
                        Key.DirectionUp -> if (focusIndex <= 0) {
                            runCatching { if (sources.size > 1) chipsFocus.requestFocus() else buttonsFocus.requestFocus() }
                            true
                        } else false
                        // Left: back to the guide's channels, to pick the next one.
                        Key.DirectionLeft -> { onLeft(); true }
                        // Right: up to the buttons (Search first).
                        Key.DirectionRight -> { runCatching { buttonsFocus.requestFocus() }; true }
                        else -> false
                    }
                },
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(vertical = 4.dp)
        ) {
            // Some guides list the same channel id twice: index keeps the keys unique.
            itemsIndexed(rows, key = { i, r -> r.source.sourceId + "|" + r.entry.id + "|" + i }) { index, r ->
                val selected = current != null && current.sourceId == r.source.sourceId && current.xmltvId == r.entry.id
                // No pick of your own: the guide channel found automatically gets its own tag.
                val autoMatch = current == null && automatic != null &&
                    automatic.sourceId == r.source.sourceId && automatic.xmltvId == r.entry.id
                EpgPanelRow(
                    row = r,
                    selected = selected,
                    autoMatch = autoMatch,
                    style = style,
                    modifier = (if (index == focusIndex) Modifier.focusRequester(itemFocus) else Modifier)
                        .onFocusChanged { if (it.isFocused) focusIndex = index },
                    onClick = { onPick(r.source, r.entry) }
                )
            }
        }
    }

    if (searchOpen) {
        TextInputDialog(
            title = stringResource(R.string.iptv_guide_search_guide_channels),
            initial = query.ifBlank { seed },
            hint = stringResource(R.string.iptv_guide_channel_name_or_id),
            confirmLabel = stringResource(R.string.iptv_gx_search),
            onDismiss = { searchOpen = false },
            onConfirm = { q -> query = q.trim(); searchOpen = false }
        )
    }
    if (filterOpen) {
        val allGuidesText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_all_guides)
        ActionMenuDialog(
            title = stringResource(R.string.iptv_guide_show_channels_from),
            actions = buildList<Pair<String, () -> Unit>> {
                add((allGuidesText + if (sourceFilter == null) "  ✓" else "") to { sourceFilter = null; filterOpen = false })
                sources.forEach { src ->
                    add(("${src.name} · ${src.label} (${src.channels.size})" + if (sourceFilter == src.sourceId) "  ✓" else "") to {
                        sourceFilter = src.sourceId
                        filterOpen = false
                    })
                }
            },
            onDismiss = { filterOpen = false }
        )
    }
}


/** Assign EPG tiles: the guide's own look (theme surface, focus fill and ring). */
@Composable
internal fun epgTileColors(focused: Boolean, selected: Boolean): LiveCellColors = liveCellColors(
    focused = focused,
    idle = if (selected) NuvioTheme.colors.FocusBackground else guideSurface(),
    idleText = NuvioTheme.colors.TextPrimary
)

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun EpgPanelRow(row: EpgRow, selected: Boolean, autoMatch: Boolean = false, style: LiveMenuStyle, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val marked = selected || autoMatch
    val colors = epgTileColors(focused, marked)
    val shape = RoundedCornerShape(liveCorner())
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.background)
            .border(
                if (focused) 2.dp else 1.dp,
                when {
                    focused -> colors.border
                    marked -> NuvioTheme.colors.Secondary.copy(alpha = 0.8f)
                    else -> Color.Transparent
                },
                shape
            )
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(
                role = Role.Button,
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // The guide channel's logo first (or an empty space, so names line up).
        Box(Modifier.width(52.dp), contentAlignment = Alignment.Center) {
            if (!row.entry.icon.isNullOrBlank()) ChannelLogo(row.entry.icon, 26.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            LiveText(
                row.entry.displayName,
                color = colors.text,
                size = LiveType.Title,
                weight = if (marked) FontWeight.Bold else FontWeight.SemiBold,
                marquee = focused
            )
            // The guide's channel id (e.g. "cnbc.us") and where the guide comes from, like the phone.
            LiveText(
                if (row.entry.id.isNotBlank()) row.entry.id + "  ·  " + row.source.label else row.source.label,
                color = focusedSecondaryTextColor(focused),
                size = LiveType.Small,
                marquee = focused
            )
        }
        // The guide channel in use: your pick, or the automatic match.
        if (marked) {
            Spacer(Modifier.width(8.dp))
            LiveTag(
                androidx.compose.ui.res.stringResource(
                    if (selected) com.nuvio.tv.R.string.iptv_assign_epg_tag_in_use else com.nuvio.tv.R.string.iptv_assign_epg_tag_auto
                ),
                NuvioTheme.colors.Secondary,
                NuvioTheme.colors.OnSecondary
            )
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun EpgPanelButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    style: LiveMenuStyle,
    modifier: Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val colors = epgTileColors(focused, selected = false)
    val shape = RoundedCornerShape(liveCorner())
    Column(
        modifier = modifier
            .clip(shape)
            .background(colors.background)
            .border(if (focused) 2.dp else 1.dp, if (focused) colors.border else NuvioTheme.colors.Border, shape)
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(
                role = Role.Button,
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = null, tint = colors.text, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(4.dp))
        LiveText(label, color = colors.text, size = LiveType.Small)
    }
}

// Made once: making a pattern is slow, and these run for every guide channel.
private val EPG_KEY_PREFIX = Regex("""^[a-z]{2,3}\s*[:|]\s*""")
private val EPG_KEY_BRACKETS = Regex("""\[.*?]|\(.*?\)""")
private val EPG_KEY_QUALITY = Regex("""\b(fhd|uhd|hd|sd|4k|8k|hevc|h265|h264|1080p|720p|backup|raw)\b""")
private val EPG_KEY_COUNTRY = Regex("""(\.(com|co|net|tv))?\.[a-z]{2}$""")

/** A name or guide id reduced for comparing: "BR: Globo SP FHD" and "GloboSP.br" -> "globosp". */
private fun epgKey(s: String): String = s.lowercase().trim()
    .replace(EPG_KEY_PREFIX, "")
    .replace(EPG_KEY_BRACKETS, " ")
    .replace(EPG_KEY_QUALITY, " ")
    .replace(EPG_KEY_COUNTRY, "")
    .filter { it.isLetterOrDigit() }

/** The guide channel whose name or id is closest to the playlist channel's, or null if none is close. */
internal fun epgClosestRow(entries: List<com.nuvio.tv.livetv.model.EpgChannelEntry>, name: String, tvgName: String?): Int? {
    val keys = listOfNotNull(name, tvgName).map { epgKey(it) }.filter { it.isNotEmpty() }.distinct()
    if (keys.isEmpty()) return null
    var best = -1
    var bestScore = 0
    entries.forEachIndexed { i, e ->
        for (c in (e.names + e.id).map { epgKey(it) }) {
            if (c.isEmpty()) continue
            for (k in keys) {
                val score = if (c == k) 100_000 else {
                    val common = c.commonPrefixWith(k).length
                    if (common < minOf(3, k.length)) 0 else common * 100 - kotlin.math.abs(c.length - k.length)
                }
                if (score > bestScore) { bestScore = score; best = i }
            }
        }
    }
    return best.takeIf { it >= 0 }
}

internal fun epgSearchSeed(name: String): String = com.nuvio.tv.livetv.data.ChannelNameCleaner.clean(name)
