package com.nuvio.tv.livetv.ui

import com.nuvio.tv.ui.components.nuvioFieldLook
import com.nuvio.tv.livetv.data.LiveTvRepository
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.key
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.nuvio.tv.livetv.data.CatchupUrlBuilder
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.descriptionText
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import com.nuvio.tv.ui.util.textBoxKeys

@Composable
internal fun ChannelContextMenu(
    target: MenuTarget,
    /** Copies grouped into this station (Group duplicate channels); 2+ offers Choose stream. */
    streamCount: Int = 0,
    onChooseStream: () -> Unit = {},
    channelName: String,
    englishEvent: Boolean,
    isFavorite: Boolean,
    inFavoritesGroup: Boolean,
    inRecentGroup: Boolean = false,
    onRemoveRecent: () -> Unit = {},
    now: Long,
    onDismiss: () -> Unit,
    onWatch: () -> Unit,
    onCatchup: (EpgProgram) -> Unit,
    onToggleFavorite: () -> Unit,
    onMoveFavorite: (Int) -> Unit,
    customGroupId: String?,
    onMoveInGroup: (String, Int) -> Unit,
    onRemoveFromGroup: (String) -> Unit,
    onRename: () -> Unit,
    onChangeEpg: () -> Unit,
    onChangeLogo: () -> Unit,
    onRenumber: () -> Unit,
    onHide: () -> Unit,
    canReorder: Boolean,
    onReorder: () -> Unit,
    onCopy: () -> Unit,
    /** Copy several channels of this group to another group at once. */
    onCopyMany: () -> Unit,
    isCopyHere: Boolean,
    onRemoveCopy: () -> Unit,
    onManageVisibility: () -> Unit,
    /** Pick favorites in this group (several at once). */
    onPickFavorites: () -> Unit,
    onHideGroup: () -> Unit,
    onProgramInfo: () -> Unit,
    /** Back from Program info: open with Program info highlighted. */
    focusProgramInfo: Boolean = false,
    streamProgram: EpgProgram?,
    onFindInNuvio: (EpgProgram) -> Unit,
    /** Fix match for the show (wrong poster or title); null when it isn't offered (sports). */
    onFixMatch: ((EpgProgram) -> Unit)? = null,
    reminderSet: Boolean = false,
    onRemind: (EpgProgram) -> Unit = {},
    /** "Record" / "Cancel recording" / "Stop recording" / "Save to Recordings", or null. */
    @androidx.annotation.StringRes recordLabel: Int? = null,
    onRecord: (EpgProgram) -> Unit = {},
    /** "Record series" / "Stop recording series", or null. */
    @androidx.annotation.StringRes seriesLabel: Int? = null,
    onSeries: (EpgProgram) -> Unit = {},
    /** "Record new episodes only" (offered next to "Record series"). */
    onSeriesNew: (EpgProgram) -> Unit = {},
    /** The show on now can be restarted (catch-up channel). */
    canRestart: Boolean = false,
    restartLabel: String? = null,
    onRestart: () -> Unit = {},
    /** Record a time you pick (channels with no listings: PPV events…). */
    onScheduleRecording: () -> Unit = {},
    onSearch: () -> Unit,
    onRefresh: () -> Unit,
    onGuideDisplay: () -> Unit,
    onSettings: () -> Unit
) {
    val first = remember { FocusRequester() }
    val infoItem = remember { FocusRequester() }
    val menuContext = androidx.compose.ui.platform.LocalContext.current
    val ch = target.channel
    val program = target.block?.program
    val generated = program?.channelNameSchedule != null
    val canCatchup = program != null && program.stopMs <= now && CatchupUrlBuilder.isAvailable(ch, program, now)
    // The Calendar's bell: follow this show, or put this movie's airing on the Calendar.
    val bell = if (generated) null else com.nuvio.tv.livetv.calendar.rememberLiveBell(program ?: streamProgram, ch)
    val recordSeriesText = stringResource(R.string.iptv_gx_rec_series)
    com.nuvio.tv.ui.components.NuvioMenuDialog(title = "${ch.number}  $channelName", subtitle = ch.group.takeIf { it.isNotBlank() }, onDismiss = onDismiss) {
        MenuHeader(stringResource(R.string.iptv_gx_h_watch), first = true)
        MenuItem(stringResource(R.string.iptv_menu_watch_full_screen), Modifier.focusRequester(first), onClick = onWatch)
        if (streamCount > 1) {
            MenuItem(
                androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_choose_stream) + " · " +
                    androidx.compose.ui.res.pluralStringResource(com.nuvio.tv.R.plurals.iptv_grouped_stream_count, streamCount, streamCount),
                onClick = onChooseStream
            )
        }
        if (com.nuvio.tv.mobile.rememberMultiviewOffered()) MenuItem(stringResource(R.string.iptv_menu_add_to_multiview), onClick = { com.nuvio.tv.livetv.multiview.MultiviewQueue.addAndAnnounce(menuContext, ch.key); onDismiss() })
        // On now, with catch-up or a recording running: start it over (right under Watch).
        if (!generated && canRestart && (program == null || (now >= program.startMs && now < program.stopMs))) {
            MenuItem(restartLabel ?: androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_watch_from_beginning), onClick = onRestart)
        }
        if (canCatchup) MenuItem(stringResource(R.string.iptv_menu_play_from_archive, titleMarks(program!!.titleForGuide(englishEvent)).title), onClick = { onCatchup(program!!) })
        if (program != null || streamProgram != null) {
            MenuHeader(stringResource(R.string.iptv_gx_h_this_show))
            if (program != null) MenuItem(stringResource(R.string.iptv_menu_program_info), Modifier.focusRequester(infoItem), onClick = onProgramInfo)
            if (bell != null) MenuItem(bell.label, onClick = { bell.toggle(); onDismiss() })
            if (streamProgram != null) {
                MenuItem(stringResource(R.string.iptv_menu_find_and_stream_title_in_nuvio, titleMarks(streamProgram.titleForGuide(englishEvent)).title), onClick = { onFindInNuvio(streamProgram) })
                // Wrong poster, or Find & stream opens a different title with the same name: pick the right one.
                if (onFixMatch != null) MenuItem(stringResource(R.string.iptv_od_fix_match), onClick = { onFixMatch(streamProgram) })
            }
            // Upcoming show: Remind me (or Cancel reminder), right in the long-press menu.
            if (!generated && program != null && program.startMs > now) {
                MenuItem(androidx.compose.ui.res.stringResource(if (reminderSet) com.nuvio.tv.R.string.iptv_guide_cancel_reminder else com.nuvio.tv.R.string.iptv_guide_remind_me), onClick = { onRemind(program) })
            }
        }
        MenuHeader(stringResource(R.string.iptv_gx_h_record))
        if (program != null && recordLabel != null) MenuItem(stringResource(recordLabel), onClick = { onRecord(program) })
        if (program != null && seriesLabel != null) MenuItem(stringResource(seriesLabel), onClick = { onSeries(program) })
        if (program != null && seriesLabel == R.string.livetv_backups_record_series) MenuItem(stringResource(R.string.iptv_menu_record_new_episodes_only), onClick = { onSeriesNew(program) })
        MenuItem(stringResource(R.string.iptv_menu_schedule_a_recording), onClick = onScheduleRecording)
        MenuHeader(stringResource(R.string.iptv_gx_h_favorites_groups))
        if (inRecentGroup) MenuItem(stringResource(R.string.iptv_menu_remove_from_recently_watched), onClick = onRemoveRecent)
        MenuItem(if (isFavorite) stringResource(R.string.iptv_gx_remove_favorite) else stringResource(R.string.iptv_gx_add_favorite), onClick = onToggleFavorite)
        if (!inFavoritesGroup) MenuItem(stringResource(R.string.iptv_menu_pick_favorites_in_this_group), onClick = onPickFavorites)
        if (isFavorite && inFavoritesGroup) {
            MenuItem(stringResource(R.string.iptv_menu_move_up_in_favorites), onClick = { onMoveFavorite(-1) })
            MenuItem(stringResource(R.string.iptv_menu_move_down_in_favorites), onClick = { onMoveFavorite(1) })
        }
        if (customGroupId != null) {
            MenuItem(stringResource(R.string.iptv_menu_move_up_in_this_group), onClick = { onMoveInGroup(customGroupId, -1) })
            MenuItem(stringResource(R.string.iptv_menu_move_down_in_this_group), onClick = { onMoveInGroup(customGroupId, 1) })
            MenuItem(stringResource(R.string.iptv_menu_remove_from_this_group), onClick = { onRemoveFromGroup(customGroupId) })
        }
        MenuItem(stringResource(R.string.iptv_menu_copy_to_group), onClick = onCopy)
        MenuItem(stringResource(R.string.iptv_menu_copy_several_to_group), onClick = onCopyMany)
        if (isCopyHere) MenuItem(stringResource(R.string.iptv_menu_remove_copy_from_this_group), onClick = onRemoveCopy)
        MenuHeader(stringResource(R.string.iptv_gx_h_edit_channel))
        MenuItem(stringResource(R.string.iptv_menu_rename_channel), onClick = onRename)
        MenuItem(stringResource(R.string.iptv_menu_change_channel_number), onClick = onRenumber)
        MenuItem(stringResource(R.string.iptv_menu_assign_epg), onClick = onChangeEpg)
        MenuItem(stringResource(R.string.iptv_menu_change_logo), onClick = onChangeLogo)
        MenuHeader(stringResource(R.string.iptv_gx_h_hide_arrange))
        MenuItem(stringResource(R.string.iptv_menu_hide_channel), onClick = onHide)
        MenuItem(stringResource(R.string.iptv_menu_hide_group_name, ch.group), onClick = onHideGroup)
        MenuItem(stringResource(R.string.iptv_menu_manage_visibility), onClick = onManageVisibility)
        if (canReorder) MenuItem(stringResource(R.string.iptv_menu_reorder_channels), onClick = onReorder)
        MenuHeader(stringResource(R.string.iptv_gx_h_guide))
        MenuItem(stringResource(R.string.iptv_gx_search), onClick = onSearch)
        MenuItem(stringResource(R.string.iptv_menu_update_playlists_and_epg), onClick = onRefresh)
        MenuItem(stringResource(R.string.iptv_menu_guide_display_info_panel_preview), onClick = onGuideDisplay)
        MenuItem(stringResource(R.string.iptv_menu_live_tv_settings), onClick = onSettings)
    }
    LaunchedEffect(Unit) {
        delay(60)
        val onInfo = focusProgramInfo && program != null
        runCatching { (if (onInfo) infoItem else first).requestFocus() }.onFailure { runCatching { first.requestFocus() } }
    }
}

internal data class TextPrompt(
    val title: String,
    val initial: String,
    val hint: String,
    val numeric: Boolean = false,
    val onConfirm: (String) -> Unit
)

@Composable
internal fun GroupPickerDialog(
    channel: LiveChannel?,
    groups: List<ChannelGroup>,
    onDismiss: () -> Unit,
    onPick: (ChannelGroup) -> Unit,
    onNewGroup: () -> Unit,
    title: String? = null
) {
    val first = remember { FocusRequester() }
    com.nuvio.tv.ui.components.NuvioMenuDialog(title = title ?: stringResource(R.string.iptv_guide_add_to_group_title, channel?.name.orEmpty()), onDismiss = onDismiss) {
        MenuItem(stringResource(R.string.iptv_menu_new_group), Modifier.focusRequester(first), onClick = onNewGroup)
        groups.forEach { g -> androidx.compose.runtime.key(g.id) { MenuItem(g.title, onClick = { onPick(g) }) } }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
}

@Composable
internal fun ActionMenuDialog(title: String, actions: List<Pair<String, () -> Unit>>, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    com.nuvio.tv.ui.components.NuvioMenuDialog(title = title, onDismiss = onDismiss) {
        actions.forEachIndexed { i, (label, action) ->
            MenuItem(label, if (i == 0) Modifier.focusRequester(first) else Modifier, action)
        }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
}

/** The parts of the guide's info panel that can be switched off (⚙ → Guide display). Saved by these names. */
internal object GuideInfoPart {
    const val CHANNEL = "channel"
    const val TAGS = "tags"
    const val TITLE = "title"
    const val TIME = "time"
    const val LEFT = "left"
    const val CATEGORY = "category"
    const val PROGRESS = "progress"
    const val DESCRIPTION = "description"
}

/** A small heading that groups the items under it in a menu (the launcher menu style, docs/THEME.md). */
@Composable
internal fun MenuHeader(title: String, first: Boolean = false) {
    com.nuvio.tv.ui.components.NuvioMenuHeading(title)
}

/** One action of a Live TV menu or list: a [com.nuvio.tv.ui.components.NuvioMenuRow], as every menu draws them. */
@Composable
internal fun MenuItem(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    com.nuvio.tv.ui.components.NuvioMenuRow(label, onClick = onClick, modifier = modifier)
}

@Composable
internal fun ProgramInfoDialog(
    target: MenuTarget,
    channelName: String,
    englishEvent: Boolean,
    now: Long,
    use24h: Boolean,
    showEpisode: Boolean = true,
    onDismiss: () -> Unit,
    onFind: (EpgProgram) -> Unit,
    onWatch: () -> Unit,
    onCatchup: (EpgProgram) -> Unit,
    reminderSet: Boolean = false,
    onRemind: (EpgProgram) -> Unit = {},
    @androidx.annotation.StringRes recordLabel: Int? = null,
    onRecord: (EpgProgram) -> Unit = {},
    canRestart: Boolean = false,
    onRestart: () -> Unit = {}
) {
    val first = remember { FocusRequester() }
    val block = target.block
    val schedule = block?.program?.channelNameSchedule
    val p = if (schedule == null) rememberShowDetails(target.channel.key, block?.program) else block?.program
    val infoBell = if (schedule == null) com.nuvio.tv.livetv.calendar.rememberLiveBell(p, target.channel) else null
    val scroll = androidx.compose.foundation.rememberScrollState()
    val scope = rememberCoroutineScope()
    val stepPx = with(androidx.compose.ui.platform.LocalDensity.current) { (LiveType.Title * 1.3f).toPx() } * 3
    LiveDialog(onDismiss = onDismiss, width = 640.dp) {
      Column(Modifier.dpadScrollsText(scroll, scope, stepPx)) {
        LiveText(guideTitle(p?.infoTitleForGuide(englishEvent) ?: channelName), size = LiveType.Headline, weight = FontWeight.Bold, maxLines = 2, modifier = Modifier.spokenHeading())
        Spacer(Modifier.height(6.dp))
        if (block != null) {
            val meta = listOfNotNull(
                "${target.channel.number}  $channelName",
                rememberGuideDayLabels().dayClock(block.startMs, now, use24h) + " – " + formatClock(block.stopMs, use24h),
                p?.episode?.takeIf { showEpisode }, p?.category, schedule?.let { channelNameScheduleLabel(it) }
            ).joinToString("  ·  ")
            LiveText(meta, color = NuvioTheme.colors.TextSecondary, size = LiveType.Body, maxLines = 2)
        }
        Spacer(Modifier.height(12.dp))
        // The whole description, read with Up/Down (Left/Right still move between the buttons).
        ReadableDescription(p?.descriptionText?.takeIf { it.isNotBlank() } ?: stringResource(R.string.iptv_gx_no_description), scroll, size = LiveType.Title, maxLines = 12)
        Spacer(Modifier.height(18.dp))
        // Scrolls sideways if the buttons don't all fit.
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            // clip-check: ok: its buttons keep their size when highlighted
            modifier = Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState())
        ) {
            val live = schedule == null && block != null && now >= block.startMs && now < block.stopMs
            val archive = p != null && p.stopMs <= now && CatchupUrlBuilder.isAvailable(target.channel, p, now)
            val upcoming = schedule == null && p != null && block != null && block.startMs > now
            // For a show that hasn't started, streaming it through Nuvio is the main action.
            if (upcoming) {
                LiveFocusRow(modifier = Modifier.focusRequester(first), onClick = { onFind(p!!) }) { f ->
                    LiveText(stringResource(R.string.iptv_guide_find_stream_in_nuvio), color = focusedTextColor(f))
                }
            }
            when {
                live -> LiveFocusRow(modifier = Modifier.focusRequester(first), onClick = onWatch) { f -> LiveText(stringResource(R.string.iptv_guide_watch), color = focusedTextColor(f)) }
                archive -> LiveFocusRow(modifier = Modifier.focusRequester(first), onClick = { onCatchup(p!!) }) { f -> LiveText(stringResource(R.string.iptv_guide_play_from_archive), color = focusedTextColor(f)) }
                upcoming -> LiveFocusRow(onClick = onWatch) { f -> LiveText(stringResource(R.string.iptv_guide_watch_channel_now), color = focusedTextColor(f)) }
                else -> LiveFocusRow(modifier = Modifier.focusRequester(first), onClick = onWatch) { f -> LiveText(stringResource(R.string.iptv_guide_watch_channel_now), color = focusedTextColor(f)) }
            }
            if (schedule == null && p != null && !upcoming) {
                LiveFocusRow(onClick = { onFind(p) }) { f -> LiveText(stringResource(R.string.iptv_guide_find_stream_in_nuvio), color = focusedTextColor(f)) }
            }
            // On now, on a catch-up channel: start it over.
            if (schedule == null && p != null && now >= p.startMs && now < p.stopMs && canRestart) {
                LiveFocusRow(onClick = onRestart) { f -> LiveText(stringResource(R.string.iptv_guide_watch_from_the_beginning), color = focusedTextColor(f)) }
            }
            // Reminders: a message a minute before it starts, wherever you are in Nuvio.
            if (p != null && upcoming) {
                LiveFocusRow(onClick = { onRemind(p) }) { f ->
                    LiveText(androidx.compose.ui.res.stringResource(if (reminderSet) com.nuvio.tv.R.string.iptv_guide_cancel_reminder else com.nuvio.tv.R.string.iptv_guide_remind_me), color = focusedTextColor(f))
                }
            }
            if (p != null && recordLabel != null) {
                LiveFocusRow(onClick = { onRecord(p) }) { f -> LiveText(androidx.compose.ui.res.stringResource(recordLabel), color = focusedTextColor(f)) }
            }
            // The Calendar's bell (follow this show / put this movie on the Calendar).
            infoBell?.let { b ->
                LiveFocusRow(onClick = b.toggle) { f ->
                    androidx.tv.material3.Icon(
                        if (b.on) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone,
                        contentDescription = null, tint = focusedTextColor(f), modifier = Modifier.size(16.dp)
                    )
                    LiveText(androidx.compose.ui.res.stringResource(if (b.on) (if (b.isMovie) com.nuvio.tv.R.string.iptv_guide_on_calendar else com.nuvio.tv.R.string.iptv_guide_bell_on) else com.nuvio.tv.R.string.iptv_settings_bar_bell), color = focusedTextColor(f))
                }
            }
            LiveFocusRow(onClick = onDismiss) { f -> LiveText(stringResource(R.string.iptv_guide_close), color = focusedTextColor(f)) }
        }
      }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
}

@Composable
internal fun SearchDialog(initial: String, onDismiss: () -> Unit, onSearch: (String) -> Unit, onShows: ((String) -> Unit)? = null) {
    if (onShows == null) {
        TextInputDialog(
            title = stringResource(R.string.iptv_guide_search_channels),
            initial = initial,
            hint = stringResource(R.string.iptv_guide_channel_name_or_number),
            confirmLabel = stringResource(R.string.iptv_gx_search),
            onDismiss = onDismiss,
            onConfirm = onSearch
        )
        return
    }
    var text by remember { mutableStateOf(initial) }
    val fieldFocus = remember { FocusRequester() }
    LiveDialog(onDismiss = onDismiss) {
        LiveText(stringResource(R.string.iptv_guide_search), size = LiveType.Large, weight = FontWeight.Bold, modifier = Modifier.spokenHeading())
        Spacer(Modifier.height(12.dp))
        LiveTextField(value = text, onValueChange = { text = it }, hint = stringResource(R.string.iptv_guide_channel_number_or_show), focusRequester = fieldFocus, onDone = { onSearch(text) })
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LiveFocusRow(onClick = { onSearch(text) }) { f -> LiveText(stringResource(R.string.iptv_guide_channels), color = focusedTextColor(f)) }
            LiveFocusRow(onClick = { if (text.trim().length >= 2) onShows(text.trim()) }) { f -> LiveText(stringResource(R.string.iptv_guide_shows_in_the_guide), color = focusedTextColor(f)) }
            LiveFocusRow(onClick = onDismiss) { f -> LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.action_cancel), color = focusedTextColor(f)) }
        }
    }
    LaunchedEffect(Unit) { delay(80); runCatching { fieldFocus.requestFocus() } }
}

/**
 * Every airing of the shows matching [query] in the guide (catch-up and past kept, now, and the
 * days ahead), soonest first. OK opens the show's Information (watch, replay, reminder, record).
 */
@Composable
internal fun GuideShowResults(
    query: String,
    viewModel: LiveTvViewModel,
    channels: List<LiveChannel>,
    now: Long,
    use24h: Boolean,
    onPick: (LiveChannel, EpgProgram) -> Unit,
    onDismiss: () -> Unit
) {
    val dayLabels = rememberGuideDayLabels()
    var results by remember(query) { mutableStateOf<List<Pair<LiveChannel, EpgProgram>>?>(null) }
    LaunchedEffect(query, channels) {
        results = runCatching { viewModel.searchGuideAirings(query, channels, System.currentTimeMillis()) }.getOrDefault(emptyList())
    }
    val firstFocus = remember { FocusRequester() }
    LiveDialog(onDismiss = onDismiss, width = 680.dp) {
        LiveText(stringResource(R.string.iptv_guide_shows_matching, query), size = LiveType.Large, weight = FontWeight.Bold, maxLines = 2, modifier = Modifier.spokenHeading())
        Spacer(Modifier.height(10.dp))
        val list = results
        when {
            list == null -> LiveText(stringResource(R.string.iptv_guide_searching_the_guide), color = NuvioTheme.colors.TextSecondary)
            list.isEmpty() -> LiveText(stringResource(R.string.iptv_guide_nothing_in_the_guide_by_that_name), color = NuvioTheme.colors.TextSecondary)
            else -> androidx.compose.foundation.lazy.LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(list.size) { i ->
                    val (ch, p) = list[i]
                    val tag = when {
                        now >= p.startMs && now < p.stopMs -> stringResource(R.string.iptv_gx_tag_on_now)
                        p.stopMs <= now && CatchupUrlBuilder.isAvailable(ch, p, now) -> stringResource(R.string.iptv_gx_tag_replay)
                        else -> null
                    }
                    LiveFocusRow(
                        modifier = if (i == 0) Modifier.focusRequester(firstFocus) else Modifier,
                        onClick = { onPick(ch, p) }
                    ) { f ->
                        Column(Modifier.weight(1f)) {
                            // The NEW mark comes off the title (it shows as a tag elsewhere),
                            // and a listing with no real show shows the translated placeholder.
                            val shownTitle = titleMarks(p.title).title.let {
                                if (LiveTvRepository.isPlaceholderTitle(it)) androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_no_information) else it
                            }
                            LiveText(shownTitle, color = focusedTextColor(f), weight = FontWeight.SemiBold)
                            LiveText(
                                ch.name + " \u00B7 " + dayLabels.dayClock(p.startMs, now, use24h) + " \u2013 " + formatClock(p.stopMs, use24h),
                                color = focusedSecondaryTextColor(f), size = LiveType.Body
                            )
                        }
                        if (tag != null) LiveText(tag, color = focusedSecondaryTextColor(f), size = LiveType.Small, weight = FontWeight.Bold)
                    }
                }
            }
        }
        if (list != null && list.size >= 150) {
            Spacer(Modifier.height(6.dp))
            LiveText(stringResource(R.string.iptv_guide_showing_the_first_150_type_more_of_the), color = NuvioTheme.colors.TextTertiary, size = LiveType.Small)
        }
    }
    LaunchedEffect(results) { if (!results.isNullOrEmpty()) { delay(80); runCatching { firstFocus.requestFocus() } } }
}

@Composable
internal fun TextInputDialog(
    title: String,
    initial: String,
    hint: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    numeric: Boolean = false
) {
    var text by remember { mutableStateOf(initial) }
    val fieldFocus = remember { FocusRequester() }
    LiveDialog(onDismiss = onDismiss) {
        LiveText(title, size = LiveType.Large, weight = FontWeight.Bold, modifier = Modifier.spokenHeading())
        Spacer(Modifier.height(12.dp))
        LiveTextField(value = text, onValueChange = { text = it }, hint = hint, focusRequester = fieldFocus, numeric = numeric, onDone = { onConfirm(text) })
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LiveFocusRow(onClick = { onConfirm(text) }) { f -> LiveText(confirmLabel, color = focusedTextColor(f)) }
            LiveFocusRow(onClick = onDismiss) { f -> LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.action_cancel), color = focusedTextColor(f)) }
        }
    }
    LaunchedEffect(Unit) { delay(80); runCatching { fieldFocus.requestFocus() } }
}

@Composable
internal fun LiveTextField(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    focusRequester: FocusRequester? = null,
    password: Boolean = false,
    numeric: Boolean = false,
    onDone: () -> Unit = {}
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .nuvioFieldLook(focused)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        if (value.isEmpty()) LiveText(hint, color = NuvioTheme.colors.TextTertiary)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = NuvioTheme.colors.TextPrimary, fontSize = LiveType.Title),
            cursorBrush = SolidColor(NuvioTheme.colors.FocusRing),
            visualTransformation = if (password) androidx.compose.ui.text.input.PasswordVisualTransformation()
            else androidx.compose.ui.text.input.VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                imeAction = ImeAction.Done,
                keyboardType = if (numeric) androidx.compose.ui.text.input.KeyboardType.Number
                else androidx.compose.ui.text.input.KeyboardType.Text
            ),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            modifier = Modifier
                .fillMaxWidth()
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .onFocusChanged { focused = it.isFocused }
                .textBoxKeys()
        )
    }
}
