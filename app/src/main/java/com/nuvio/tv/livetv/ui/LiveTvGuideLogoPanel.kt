package com.nuvio.tv.livetv.ui

import com.nuvio.tv.ui.components.openLinkLabel
import com.nuvio.tv.ui.components.openLink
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Tune
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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

/**
 * "Change Logo" (channel menu): a side panel like Assign EPG with logos for the channel, closest
 * first: the same channel in your other playlists, your guides, then the tv-logos and iptv-org
 * libraries (only their lists are fetched, when this opens; the logos load as you scroll).
 * Search, a logo's address sent from your phone, or back to the channel's own.
 */
@Composable
internal fun LogoSidePanel(
    channel: LiveChannel,
    viewModel: LiveTvViewModel,
    style: LiveMenuStyle,
    hazeState: dev.chrisbanes.haze.HazeState,
    modifier: Modifier,
    onDone: () -> Unit,
    /** Left: back to the guide's channels (the panel stays open and follows the highlight). */
    onLeft: () -> Unit = {},
    /** Goes up when the guide asks the panel to take the highlight (Right from the channels). */
    focusTick: Int = 0
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var query by remember(channel.key) { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var phoneOpen by remember { mutableStateOf(false) }
    var sourcesOpen by remember { mutableStateOf(false) }
    val logoSourcesOff = viewModel.settings.collectAsStateWithLifecycle().value.logoSourcesOff
    var choices by remember { mutableStateOf<List<com.nuvio.tv.livetv.data.LogoChoice>?>(null) }
    var libraryLoading by remember { mutableStateOf(false) }
    val picked = viewModel.hasPickedLogo(channel)
    // Your guides' logos come with their channel lists, read when the panel opens.
    val guideLists by viewModel.epgSources.collectAsStateWithLifecycle()
    LaunchedEffect(channel.key, query, logoSourcesOff, guideLists.isEmpty()) {
        // Your playlists and guides straight away; the libraries' lists may need fetching first.
        choices = null
        choices = viewModel.logoChoices(context, channel, query, withLibrary = false)
        libraryLoading = true
        choices = viewModel.logoChoices(context, channel, query, withLibrary = true)
        libraryLoading = false
    }
    LaunchedEffect(Unit) { viewModel.ensureEpgLists() }

    val listState = rememberLazyListState()
    val buttonsFocus = remember { FocusRequester() }
    val firstFocus = remember { FocusRequester() }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val panelScope = rememberCoroutineScope()
    var listHasFocus by remember { mutableStateOf(false) }
    // Each logo's own highlight handle, and which one has it. Up and Down in the list are moved
    // here, one row at a time: left to Android, holding Up raced ahead of the rows being drawn
    // and the highlight jumped out of the panel into the guide behind it.
    val rowFocus = remember { HashMap<Int, FocusRequester>() }
    fun rowRequester(i: Int): FocusRequester = if (i == 0) firstFocus else rowFocus.getOrPut(i) { FocusRequester() }
    var focusIndex by remember { mutableIntStateOf(0) }
    // Came into the list and haven't moved yet: when more logos arrive (the libraries come a
    // moment after your playlists'), the top one stays highlighted. Without this the highlight
    // was left on whichever row it had been on, often the one in use far down the list.
    var holdTop by remember { mutableStateOf(false) }
    /** Where each logo is in the list (headings take places too). */
    val lazyIndexOf = remember(choices) {
        val out = ArrayList<Int>()
        var at = 0
        var last = -1
        choices.orEmpty().forEach { c ->
            if (c.group != last) { last = c.group; at++ }
            out += at
            at++
        }
        out
    }
    fun moveInList(delta: Int) {
        val n = choices?.size ?: 0
        if (n == 0) return
        val target = focusIndex + delta
        if (target < 0) { runCatching { buttonsFocus.requestFocus() }; return }
        if (target >= n) return
        holdTop = false
        focusIndex = target
        panelScope.launch {
            val li = lazyIndexOf.getOrNull(target) ?: return@launch
            val visible = listState.layoutInfo.visibleItemsInfo
            val shown = visible.firstOrNull { it.index == li }
            val fully = shown != null && shown.offset >= listState.layoutInfo.viewportStartOffset &&
                shown.offset + shown.size <= listState.layoutInfo.viewportEndOffset
            if (!fully) {
                // Off screen (or half): bring it in, a row of room above it going up, below going down.
                val firstVisible = visible.firstOrNull()?.index ?: 0
                val lastVisible = visible.lastOrNull()?.index ?: 0
                val rows = (lastVisible - firstVisible).coerceAtLeast(1)
                listState.scrollToItem(if (delta < 0) (li - 1).coerceAtLeast(0) else (li - rows + 2).coerceAtLeast(0))
                androidx.compose.runtime.withFrameNanos { }
            }
            runCatching { rowRequester(target).requestFocus() }
        }
    }
    /**
     * Into the list of logos, on its first one: scrolled to the top first and given a moment to
     * be laid out (asking a row that wasn't laid out yet did nothing, and the highlight stayed
     * stuck on the buttons); then, if that still didn't take, the normal move down.
     */
    fun focusList() {
        if (choices.isNullOrEmpty()) return
        holdTop = true
        focusIndex = 0
        panelScope.launch {
            runCatching { listState.scrollToItem(0) }
            repeat(2) { androidx.compose.runtime.withFrameNanos { } }
            runCatching { firstFocus.requestFocus() }
            androidx.compose.runtime.withFrameNanos { }
            if (!listHasFocus) focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)
        }
    }
    var initialFocusDone by remember { mutableStateOf(false) }
    LaunchedEffect(choices != null) {
        if (choices == null || initialFocusDone) return@LaunchedEffect
        initialFocusDone = true
        delay(60)
        if (!choices.isNullOrEmpty()) focusList() else runCatching { buttonsFocus.requestFocus() }
    }
    // Another channel picked in the guide: its logos from the top.
    LaunchedEffect(channel.key) { focusIndex = 0; runCatching { listState.scrollToItem(0) } }
    LaunchedEffect(choices) {
        if (holdTop && listHasFocus && !choices.isNullOrEmpty()) focusList()
    }
    // Right from the guide's channels: into the panel (once its logos are there).
    LaunchedEffect(focusTick) {
        if (focusTick == 0) return@LaunchedEffect
        delay(40)
        androidx.compose.runtime.snapshotFlow { choices }.first { it != null }
        if (!choices.isNullOrEmpty()) focusList() else runCatching { buttonsFocus.requestFocus() }
    }

    val amoled = NuvioTheme.colors.BackgroundElevated == NuvioPrimitives.black
    val classic = style == LiveMenuStyle.CLASSIC
    val panelShape = if (classic) androidx.compose.ui.graphics.RectangleShape
    else RoundedCornerShape(com.nuvio.tv.ui.theme.NuvioComponents.tokens.sidebar.panelRadius)
    val panelBackground = when {
        classic -> NuvioTheme.colors.Background
        amoled -> NuvioPrimitives.black
        style == LiveMenuStyle.MODERN_BLUR -> NuvioTheme.colors.BackgroundElevated.copy(alpha = 0.65f)
        else -> NuvioTheme.colors.BackgroundElevated.copy(alpha = 0.97f)
    }
    val panelBlur = NuvioTheme.effects.blurPanel

    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(if (classic) 460.dp else 500.dp)
            .then(if (classic) Modifier else Modifier.padding(top = 24.dp, bottom = 16.dp, end = 20.dp))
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
                    .then(if (!classic) Modifier.border(1.dp, NuvioTheme.colors.Border.faded(0.9f), panelShape) else Modifier)
            )
            .padding(horizontal = if (classic) NuvioTheme.spacing.card.outer else 16.dp, vertical = 20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp)) {
            Column(Modifier.weight(1f)) {
                LiveText(stringResource(R.string.iptv_guide_change_logo), size = LiveType.Headline, weight = FontWeight.ExtraBold, modifier = Modifier.spokenHeading())
                val sub = listOfNotNull(
                    channel.name,
                    androidx.compose.ui.res.stringResource(if (picked) com.nuvio.tv.R.string.iptv_guide_using_your_pick else com.nuvio.tv.R.string.iptv_guide_using_own_logo),
                    query.takeIf { it.isNotBlank() }?.let { "\"$it\"" }
                ).joinToString("  ·  ")
                LiveText(sub, color = NuvioTheme.colors.TextSecondary, size = LiveType.Body, marquee = true)
            }
            // The logo it has now.
            Box(
                Modifier.clip(RoundedCornerShape(10.dp)).background(guideSurface()).padding(horizontal = 8.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) { ChannelLogo(channel.logo, backup = channel.logoBackup, size = 34.dp) }
        }
        Spacer(Modifier.height(14.dp))
        val buttons = listOf<Triple<androidx.compose.ui.graphics.vector.ImageVector, String, () -> Unit>>(
            Triple(Icons.Default.Search, stringResource(R.string.iptv_guide_assign_search)) { searchOpen = true },
            Triple(Icons.Default.PhoneAndroid, stringResource(R.string.iptv_gx_logo_from_phone)) { phoneOpen = true },
            Triple(Icons.Default.Refresh, stringResource(R.string.iptv_gx_logo_its_own)) { viewModel.setChannelLogo(channel, null) },
            Triple(Icons.Default.Tune, stringResource(R.string.iptv_gx_logo_sources)) { sourcesOpen = true }
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                e.key == Key.DirectionLeft && i == 0 -> true
                                e.key == Key.DirectionRight && i == buttons.lastIndex -> true
                                e.key == Key.DirectionUp -> true
                                e.key == Key.DirectionDown -> { focusList(); true }
                                else -> false
                            }
                        },
                    onClick = action
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(NuvioTheme.colors.Border.faded(0.5f)))
        Spacer(Modifier.height(8.dp))

        val list = choices.orEmpty()
        // Headings for the groups of logos (read here: the list below is built outside composition).
        val headPlaylists = stringResource(R.string.iptv_gx_logo_h_playlists)
        val headGuides = stringResource(R.string.iptv_gx_logo_h_guides)
        val headTmdb = stringResource(R.string.iptv_gx_logo_tmdb)
        val headLibraries = stringResource(R.string.iptv_gx_logo_h_libraries)
        if (choices == null) {
            LiveText(stringResource(R.string.iptv_guide_finding_logos), modifier = Modifier.padding(12.dp), color = NuvioTheme.colors.TextSecondary)
        } else if (list.isEmpty() && !libraryLoading) {
            LiveText(
                if (query.isBlank()) stringResource(R.string.iptv_gx_logo_none) else stringResource(R.string.iptv_gx_logo_no_match, query),
                modifier = Modifier.padding(12.dp), color = NuvioTheme.colors.TextSecondary, maxLines = 3
            )
        }
        // Group headings, resolved here (the list's own scope below isn't composable).
        val fromPlaylistsText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_from_playlists)
        val fromGuidesText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_from_guides)
        val tmdbLogosText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_tmdb_logos)
        val logoLibrariesText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_logo_libraries)
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .onFocusChanged { listHasFocus = it.hasFocus }
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        // Left: back to the guide's channels, to pick the next one (the panel follows).
                        Key.DirectionLeft -> { holdTop = false; onLeft(); true }
                        Key.DirectionRight -> true
                        Key.DirectionUp -> { moveInList(-1); true }
                        Key.DirectionDown -> { moveInList(1); true }
                        else -> false
                    }
                },
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(vertical = 4.dp)
        ) {
            var lastGroup = -1
            list.forEachIndexed { index, choice ->
                if (choice.group != lastGroup) {
                    lastGroup = choice.group
                    val heading = when (choice.group) {
                        com.nuvio.tv.livetv.data.LogoChoice.PLAYLISTS -> headPlaylists
                        com.nuvio.tv.livetv.data.LogoChoice.GUIDES -> headGuides
                        com.nuvio.tv.livetv.data.LogoChoice.TMDB -> headTmdb
                        else -> headLibraries
                    }
                    item(key = "h$heading") {
                        LiveText(heading, modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 2.dp),
                            color = NuvioTheme.colors.TextSecondary, size = LiveType.Small, weight = FontWeight.Bold)
                    }
                }
                item(key = "l" + choice.url) {
                    LogoChoiceRow(
                        choice = choice,
                        inUse = choice.url == channel.logo,
                        modifier = Modifier.focusRequester(rowRequester(index))
                            .onFocusChanged { if (it.isFocused) focusIndex = index },
                        onClick = { viewModel.setChannelLogo(channel, choice.url) }
                    )
                }
            }
            if (libraryLoading) item(key = "loading") {
                LiveText(stringResource(R.string.iptv_guide_looking_in_the_logo_libraries_and_tmdb), modifier = Modifier.padding(12.dp), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
            }
        }
    }

    if (searchOpen) {
        TextInputDialog(
            title = stringResource(R.string.iptv_guide_search_logos),
            initial = query.ifBlank { epgSearchSeed(channel.name) },
            hint = stringResource(R.string.iptv_guide_channel_name),
            confirmLabel = stringResource(R.string.iptv_gx_search),
            onDismiss = { searchOpen = false },
            onConfirm = { q -> query = q.trim(); searchOpen = false }
        )
    }
    if (sourcesOpen) {
        LogoSourcesDialog(
            off = logoSourcesOff.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
            onToggle = { key ->
                viewModel.updateSettings { s ->
                    val now = s.logoSourcesOff.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                    s.copy(logoSourcesOff = (if (key in now) now - key else now + key).sorted().joinToString(","))
                }
            },
            onDismiss = { sourcesOpen = false }
        )
    }
    if (phoneOpen) {
        LogoFromPhoneDialog(
            channelName = channel.name,
            onDismiss = { phoneOpen = false },
            onUrl = { url -> viewModel.setChannelLogo(channel, url); phoneOpen = false }
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
/** Where Change Logo looks: each source on or off (saved, and synced like other settings). */
@Composable
internal fun LogoSourcesDialog(off: Set<String>, onToggle: (String) -> Unit, onDismiss: () -> Unit) {
    val sources = listOf(
        "tv-logos" to stringResource(R.string.iptv_gx_logo_src_library, "tv-logos"),
        "iptv-org" to stringResource(R.string.iptv_gx_logo_src_library, "iptv-org"),
        "tmdb" to stringResource(R.string.iptv_gx_logo_tmdb),
        "playlists" to stringResource(R.string.iptv_gx_logo_src_playlists),
        "guides" to stringResource(R.string.iptv_gx_logo_src_guides)
    )
    val first = remember { FocusRequester() }
    LiveDialog(onDismiss = onDismiss, width = 520.dp) {
        LiveText(stringResource(R.string.iptv_guide_logo_sources), size = LiveType.Large, weight = FontWeight.Bold, modifier = Modifier.spokenHeading())
        LiveText(stringResource(R.string.iptv_guide_where_change_logo_looks_turn_off_the_ones), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body, maxLines = 2)
        Spacer(Modifier.height(10.dp))
        sources.forEachIndexed { i, (key, label) ->
            val on = key !in off
            LiveFocusRow(
                modifier = Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(first) else Modifier),
                onClick = { onToggle(key) }
            ) { f ->
                LiveText(label, color = focusedTextColor(f), size = LiveType.Title, modifier = Modifier.weight(1f))
                LiveText(if (on) stringResource(R.string.iptv_gx_on) else stringResource(R.string.iptv_gx_off), color = if (on) NuvioTheme.colors.Secondary else focusedSecondaryTextColor(f), size = LiveType.Title, weight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(6.dp))
        MenuItem(stringResource(R.string.iptv_menu_done), onClick = onDismiss)
    }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
}

@Composable
private fun LogoChoiceRow(choice: com.nuvio.tv.livetv.data.LogoChoice, inUse: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val colors = epgTileColors(focused, inUse)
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
                    inUse -> NuvioTheme.colors.Secondary.copy(alpha = 0.8f)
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
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // The logo as the guide shows it: on the guide's own dark background (loads as you scroll).
        Box(
            Modifier.width(112.dp).height(60.dp).clip(RoundedCornerShape(8.dp)).background(guideSurface()),
            contentAlignment = Alignment.Center
        ) { ChannelLogo(choice.url, 40.dp) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            LiveText(choice.name, color = colors.text, size = LiveType.Title, weight = FontWeight.SemiBold, marquee = focused)
            LiveText(choice.from, color = focusedSecondaryTextColor(focused), size = LiveType.Small)
        }
        if (inUse) {
            Spacer(Modifier.width(8.dp))
            LiveTag(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_assign_epg_tag_in_use), NuvioTheme.colors.Secondary, NuvioTheme.colors.OnSecondary)
        }
    }
}

/** A logo's address typed on a phone: a QR code opens a small page on the home network. */
@Composable
internal fun LogoFromPhoneDialog(channelName: String, onDismiss: () -> Unit, onUrl: (String) -> Unit) {
    var received by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var handle by remember { mutableStateOf<com.nuvio.tv.livetv.crash.PhoneInputServer.Handle?>(null) }
    var noNetwork by remember { mutableStateOf(false) }
    // For the phone page's text and the problem message (set from effects below).
    val context = androidx.compose.ui.platform.LocalContext.current
    val phoneTitle = stringResource(R.string.iptv_gx_logo_phone_title, channelName)
    val phonePrompt = stringResource(R.string.iptv_gx_logo_phone_prompt)
    val notAddress = stringResource(R.string.iptv_gx_logo_not_address)
    androidx.compose.runtime.DisposableEffect(Unit) {
        val h = com.nuvio.tv.livetv.crash.PhoneInputServer.start(
            title = phoneTitle,
            prompt = phonePrompt,
            placeholder = "https://…/logo.png", // theme-check: ok (an example address on the phone's web page)
            sendLabel = context.getString(R.string.iptv_phone_send),
            sentMessage = context.getString(R.string.iptv_phone_sent),
            nothingMessage = context.getString(R.string.iptv_phone_nothing_to_send)
        ) { v -> received = v }
        handle = h
        noNetwork = h == null
        onDispose { h?.stop() }
    }
    LaunchedEffect(received) {
        val v = received ?: return@LaunchedEffect
        if (v.startsWith("http://", true) || v.startsWith("https://", true)) onUrl(v)
        else problem = notAddress
    }
    val qr = remember(handle?.url) {
        handle?.url?.let { runCatching { com.nuvio.tv.core.qr.QrCodeGenerator.generate(it, 360) }.getOrNull() }
    }
    LiveDialog(onDismiss = onDismiss, width = 620.dp) {
        LiveText(stringResource(R.string.iptv_guide_logo_from_your_phone), size = LiveType.Large, weight = FontWeight.Bold, modifier = Modifier.spokenHeading())
        Spacer(Modifier.height(8.dp))
        if (noNetwork) {
            LiveText(stringResource(R.string.iptv_guide_connect_this_tv_to_wi_fi_to_send), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body, maxLines = 3)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                qr?.let {
                    androidx.compose.foundation.Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.size(170.dp).background(Color.White).padding(6.dp) // theme-check: ok (a QR code's white)
                    )
                }
                Column(Modifier.weight(1f)) {
                    LiveText(
                        stringResource(R.string.iptv_gt_logo_phone_steps),
                        color = NuvioTheme.colors.TextSecondary, size = LiveType.Body, maxLines = 6
                    )
                    handle?.url?.let { LiveText(it.removePrefix("http://"), size = LiveType.Body, modifier = Modifier.padding(top = 8.dp)) }
                    problem?.let { LiveText(it, color = LIVE_RED, size = LiveType.Body, maxLines = 3, modifier = Modifier.padding(top = 8.dp)) }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        handle?.url?.let { link -> MenuItem(openLinkLabel(link)) { context.openLink(link) } }
        MenuItem(stringResource(R.string.iptv_menu_close), onClick = onDismiss)
    }
}
