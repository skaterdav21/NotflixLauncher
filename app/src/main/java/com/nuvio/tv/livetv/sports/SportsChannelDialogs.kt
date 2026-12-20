@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.sports

import com.nuvio.tv.ui.theme.NuvioColors

import com.nuvio.tv.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.ui.ChannelLogo
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.LiveTextField
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import androidx.compose.ui.input.key.key

@Composable
internal fun FixChannelDialog(ev: SportsEvent, matches: List<ChannelMatch>, hideScores: Boolean, viewModel: SportsViewModel, onDismiss: () -> Unit) {
    var picking by remember(ev.id) { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<LiveChannel?>(null) }
    val pick = chosen
    if (pick != null) {
        val networks = ev.broadcasts
        val league = SportsCatalog.league(ev.leagueId)
        val teams = ev.ordered(league?.sport ?: Sport.OTHER).map { it.team }
        if (networks.isEmpty() && teams.isEmpty() && league?.kind != LeagueKind.EVENT) {
            LaunchedEffect(pick.key) {
                viewModel.repo.pickChannel(ev, pick.key)
                LiveTvNotice.show(sportsText(R.string.sportsui_saved_event_on, ev.title, pick.name))
                onDismiss()
            }
            return
        }
        val first = remember { FocusRequester() }
        SportsDialog(onDismiss = onDismiss, width = 520.dp, header = { GameHeaderBands(ev, hideScores) }) {
            LiveText(sportsText(R.string.sportsui_use_for_more, pick.name), size = SportsType.Large, weight = FontWeight.Bold, maxLines = 2)
            LiveText(
                (if (networks.isNotEmpty()) sportsText(R.string.sportsui_is_on, ev.title, networks.joinToString(", ")) + " " else "") +
                    sportsText(R.string.sportsui_pick_network_team, pick.name),
                color = SportsLook.Dim, size = SportsType.Small, maxLines = 3
            )
            Spacer(Modifier.height(10.dp))
            var firstUsed = false
            fun firstMod(): Modifier = if (!firstUsed) { firstUsed = true; Modifier.focusRequester(first) } else Modifier
            networks.distinctBy { SportsMatcher.networkKey(it) }.take(6).forEach { n ->
                SportsMenuRow(sportsText(R.string.sportsui_yes_every_network, n), firstMod()) {
                    viewModel.repo.pickChannel(ev, pick.key, forNetwork = n)
                    LiveTvNotice.show(sportsText(R.string.sportsui_saved_network, n, pick.name))
                    onDismiss()
                }
            }
            // A race series, a golf tour, a fight promotion: every event of it on this channel.
            if (league?.kind == LeagueKind.EVENT) {
                SportsMenuRow(sportsText(R.string.sportsui_yes_every_league, league.name), firstMod()) {
                    viewModel.repo.pickChannel(ev, pick.key, forLeague = true)
                    LiveTvNotice.show(sportsText(R.string.sportsui_saved_league, league.name, pick.name))
                    onDismiss()
                }
            }
            teams.forEach { t ->
                SportsMenuRow(sportsText(R.string.sportsui_yes_every_team, t.name), firstMod()) {
                    viewModel.repo.pickChannel(ev, pick.key, forTeam = t)
                    LiveTvNotice.show(sportsText(R.string.sportsui_saved_team, t.name, pick.name))
                    onDismiss()
                }
            }
            SportsMenuRow(sportsText(R.string.sportsui_just_this_game), firstMod()) {
                viewModel.repo.pickChannel(ev, pick.key)
                LiveTvNotice.show(sportsText(R.string.sportsui_saved_event_on, ev.title, pick.name))
                onDismiss()
            }
        }
        LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
        return
    }
    if (picking) {
        ChannelPickerDialog(
            title = sportsText(R.string.sportsui_pick_channel_for, ev.title),
            initial = "",
            viewModel = viewModel,
            onPick = { chosen = it },
            onDismiss = onDismiss
        )
        return
    }
    val first = remember { FocusRequester() }
    var searching by remember(ev.id) { mutableStateOf(false) }
    var searchMessage by remember(ev.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(ev.id, searching) {
        if (searching) {
            try {
                if (viewModel.repo.findChannelsForGame(ev) > 0) {
                    LiveTvNotice.show(sportsText(R.string.sportsui_channel_list_updated, ev.title))
                    onDismiss()
                } else {
                    searchMessage = sportsText(R.string.sportsui_no_channels_matched)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                searchMessage = sportsText(R.string.sportsui_search_failed)
            } finally {
                searching = false
            }
        }
    }
    SportsDialog(onDismiss = onDismiss, width = 560.dp, header = { GameHeaderBands(ev, hideScores) }) {
        LiveText(sportsText(R.string.sportsui_fix_the_channel), size = SportsType.Large, weight = FontWeight.Bold)
        LiveText(searchMessage ?: sportsText(R.string.sportsui_fix_help), color = SportsLook.Dim, size = SportsType.Small, maxLines = 2)
        Spacer(Modifier.height(8.dp))
        SportsMenuRow(if (searching) sportsText(R.string.sportsui_finding_channels) else sportsText(R.string.sportsui_find_channels), Modifier.focusRequester(first)) {
            searchMessage = null
            searching = true
        }
        LazyColumn(Modifier.heightIn(max = 260.dp).keepFocusWhileHeld(horizontal = false), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(matches.filter { it.channel.sourceId != SportsAddonSource.SOURCE_ID }, key = { it.channel.key }) { m ->
                ChannelLine(
                    channel = m.channel,
                    detail = sportsText(R.string.sportsui_not_this_channel),
                    onClick = {
                        viewModel.repo.blockChannel(ev, m.channel.key)
                        LiveTvNotice.show(sportsText(R.string.sportsui_wont_be_used, m.channel.name))
                    }
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        SportsMenuRow(sportsText(R.string.sportsui_pick_right_channel)) { picking = true }
        SportsMenuRow(sportsText(R.string.sportsui_done)) { onDismiss() }
    }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
}

/** A channel in a Sports pop-up: logo, name, and a note on the right; white when highlighted. */
@Composable
internal fun ChannelLine(
    channel: LiveChannel,
    detail: String,
    modifier: Modifier = Modifier,
    /** A game's replay or highlight: the two teams' colours, split, beside its name. */
    teams: List<Color>? = null,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .clip(SportsLook.SmallShape)
            .background(if (focused) NuvioTheme.colors.FocusBackground.copy(alpha = 0.25f) else Color.Transparent)
            .border(if (focused) NuvioTheme.focusRing.border(2.dp) else androidx.compose.foundation.BorderStroke(0.dp, Color.Transparent), SportsLook.SmallShape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (teams != null && teams.size == 2) {
            Row(Modifier.size(width = 34.dp, height = 22.dp).clip(RoundedCornerShape(5.dp))) {
                Box(Modifier.weight(1f).fillMaxHeight().background(teams[0]))
                Box(Modifier.weight(1f).fillMaxHeight().background(teams[1]))
            }
            Spacer(Modifier.width(10.dp))
        }
        // Highlights and replays have no logo: the team colours stand in, so no empty space for one.
        if (teams == null || !channel.logo.isNullOrBlank()) {
            ChannelLogo(channel.logo, backup = channel.logoBackup, size = 22.dp)
            Spacer(Modifier.width(10.dp))
        }
        // Long names scroll on the highlighted line so the whole thing can be read.
        LiveText(channel.name, color = NuvioColors.TextPrimary, size = SportsType.Body, weight = FontWeight.SemiBold, marquee = focused, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(10.dp))
        LiveText(detail, color = SportsLook.Dim, size = SportsType.Small)
    }
}

/** The user can tune a broadcaster after the game clock ends, including a manual one-off selection. */
@Composable
internal fun EndedGameChannelsDialog(
    event: SportsEvent,
    matches: List<ChannelMatch>,
    viewModel: SportsViewModel,
    onDismiss: () -> Unit,
    onTune: (LiveChannel) -> Unit,
) {
    val access = hiltViewModel<SportsWatchViewModel>()
    val allowed by access.allowedChannels.collectAsStateWithLifecycle()
    var addons by remember(event.id) { mutableStateOf<List<LiveChannel>?>(null) }
    LaunchedEffect(event.id, access) {
        sportsCatching { access.liveAddonsForEndedGame(event).collect { addons = it } }
            .onFailure { addons = emptyList() }
    }
    val sources by androidx.compose.runtime.produceState(
        SportsWatchPolicy.EndedChannels(emptyList(), emptyList()), allowed, matches, addons,
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            SportsWatchPolicy.endedChannels(allowed, matches, addons.orEmpty())
        }
    }
    val hint = when {
        sources.suggested.isNotEmpty() -> sportsText(R.string.sportsui_hint_tune)
        addons == null -> sportsText(R.string.sportsui_hint_looking)
        sources.searchable.isEmpty() -> sportsText(R.string.sportsui_hint_none)
        else -> sportsText(R.string.sportsui_hint_no_match)
    }
    ChannelPickerDialog(
        title = sportsText(R.string.sportsui_watch_live_channel),
        initial = "",
        viewModel = viewModel,
        channels = sources.searchable,
        suggested = sources.suggested,
        hint = hint,
        onPick = { channel ->
            val playable = if (channel.sourceId == SportsAddonSource.SOURCE_ID) {
                channel in addons.orEmpty() && access.mayPlayEndedGameAddon(event, channel)
            } else access.mayPlay(channel)
            if (playable) onTune(channel) else LiveTvNotice.show(sportsText(R.string.sportsui_channel_unavailable))
        },
        onDismiss = onDismiss,
    )
}

/** Type part of a channel's name; OK on one picks it. */
@Composable
internal fun ChannelPickerDialog(
    title: String,
    initial: String,
    viewModel: SportsViewModel,
    onPick: (LiveChannel) -> Unit,
    onDismiss: () -> Unit,
    channels: List<LiveChannel>? = null,
    suggested: List<LiveChannel> = emptyList(),
    hint: String? = null,
) {
    var q by remember { mutableStateOf(initial) }
    val all = channels ?: remember(viewModel.repo) { viewModel.repo.channelsForPicker() }
    var result by remember(all) { mutableStateOf<ChannelPickerSearchResult<LiveChannel>?>(null) }
    LaunchedEffect(all) {
        channelPickerSearchResults(all, snapshotFlow { q }) { it.name }.collect { result = it }
    }
    val list = if (q.isBlank()) suggested else result?.forQuery(q).orEmpty()
    val searching = result?.query != q
    var focusResultsFor by remember { mutableStateOf<String?>(null) }
    val field = remember { FocusRequester() }
    val firstResult = remember { FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    SportsDialog(onDismiss = onDismiss, width = 640.dp) {
        LiveText(title, size = SportsType.Large, weight = FontWeight.Bold, maxLines = 2)
        if (hint != null) LiveText(hint, color = SportsLook.Dim, size = SportsType.Small, maxLines = 3)
        Spacer(Modifier.height(10.dp))
        // ✓ on the keyboard: down to the channels found (no need to press Back first).
        LiveTextField(
            value = q, onValueChange = { q = it; focusResultsFor = null }, hint = sportsText(R.string.sportsui_type_channel_name), focusRequester = field,
            onDone = {
                keyboard?.hide()
                if (list.isNotEmpty()) runCatching { firstResult.requestFocus() }
                else if (searching) focusResultsFor = q
            }
        )
        Spacer(Modifier.height(8.dp))
        if (q.trim().length >= 2 && list.isEmpty() && !searching) {
            LiveText(sportsText(R.string.sportsui_no_channel_names), color = SportsLook.Dim, size = SportsType.Small)
        }
        LazyColumn(Modifier.heightIn(max = 330.dp).keepFocusWhileHeld(horizontal = false), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            itemsIndexed(list, key = { _, ch -> ch.key }) { i, ch ->
                ChannelLine(channel = ch, detail = listOf(ch.sourceName, ch.group).filter { it.isNotBlank() }.joinToString(" · "), modifier = if (i == 0) Modifier.focusRequester(firstResult) else Modifier, onClick = { onPick(ch) })
            }
        }
    }
    LaunchedEffect(q, result, focusResultsFor) {
        if (focusResultsFor == q && !searching) {
            focusResultsFor = null
            if (list.isNotEmpty()) runCatching { firstResult.requestFocus() }
        }
    }
    val hasSuggestions = androidx.compose.runtime.rememberUpdatedState(suggested.isNotEmpty())
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { if (q.isBlank() && hasSuggestions.value) firstResult.requestFocus() else field.requestFocus() }
    }
}
