package com.nuvio.tv.livetv.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay

/**
 * Long-press menu for a copy in the backup channels lists (the bar's Backups button and the
 * Right-twice flyout): the guide's usual channel options that make sense while watching —
 * switch to it, start the show over, record, favorites and groups, rename, renumber, hide.
 *
 * [onSwitch] plays this copy (and closes the lists); [onRestarted] is called after the show was
 * started over on it. [onDismiss] goes back to the list.
 */
@Composable
internal fun BackupChannelMenu(
    channel: LiveChannel,
    viewModel: LiveTvViewModel,
    playing: Boolean,
    onSwitch: () -> Unit,
    onRestarted: () -> Unit,
    onDismiss: () -> Unit
) {
    var step by remember { mutableStateOf("menu") }
    val first = remember { FocusRequester() }
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val user by viewModel.userState.collectAsStateWithLifecycle()
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()
    val schedules by viewModel.schedules.collectAsStateWithLifecycle()
    val series by viewModel.seriesRules.collectAsStateWithLifecycle()
    val playlistNames by viewModel.playlistNames.collectAsStateWithLifecycle()
    val now by viewModel.now.collectAsStateWithLifecycle()
    when (step) {
        "rename" -> TextInputDialog(
            title = stringResource(R.string.iptv_channel_edit_rename_channel),
            initial = channel.name,
            hint = stringResource(R.string.iptv_channel_edit_leave_empty_to_use_the_playlist_name),
            confirmLabel = stringResource(R.string.iptv_gx_save),
            onDismiss = onDismiss,
            onConfirm = { viewModel.renameChannel(channel, it); onDismiss() }
        )
        "number" -> TextInputDialog(
            title = stringResource(R.string.iptv_channel_edit_channel_number),
            initial = channel.number.toString(),
            hint = stringResource(R.string.iptv_channel_edit_leave_empty_to_use_the_playlist_number),
            confirmLabel = stringResource(R.string.iptv_gx_save),
            numeric = true,
            onDismiss = onDismiss,
            onConfirm = { viewModel.setChannelNumber(channel, it.trim().toIntOrNull()); onDismiss() }
        )
        "newgroup" -> TextInputDialog(
            title = stringResource(R.string.iptv_channel_edit_new_group),
            initial = "",
            hint = stringResource(R.string.iptv_channel_edit_group_name),
            confirmLabel = stringResource(R.string.iptv_gx_save),
            onDismiss = onDismiss,
            onConfirm = { name -> viewModel.createGroupWith(name, channel); onDismiss() }
        )
        "copy" -> GroupPickerDialog(
            channel = channel,
            groups = viewModel.copyTargets(channel),
            title = stringResource(R.string.iptv_gx_copy_to, channel.name),
            onDismiss = onDismiss,
            onPick = { g -> viewModel.copyToGroup(g.id, channel); onDismiss() },
            onNewGroup = { step = "newgroup" }
        )
        "manual" -> com.nuvio.tv.livetv.record.ManualRecordingDialog(
            channel = channel,
            use24h = settings.use24HourClock,
            onSchedule = { title, start, stop, days ->
                LiveTvNotice.show(viewModel.scheduler.addManual(channel, title, start, stop, days))
                onDismiss()
            },
            onKeyword = { keyword -> viewModel.scheduler.addKeyword(channel, keyword) },
            onDismiss = onDismiss
        )
        else -> {
            val program = viewModel.currentProgram(channel.key, now)
            val isFavorite = channel.key in user.favorites
            val recordingNow = recordings.any { it.channelKey == channel.key && it.isRecording }
            val scheduled = program != null && schedules.any { it.channel.key == channel.key && it.startMs == program.startMs }
            val recordLabel = when {
                recordingNow -> stringResource(R.string.iptv_gx_rec_stop)
                scheduled -> stringResource(R.string.iptv_gx_rec_cancel)
                else -> stringResource(R.string.iptv_gx_rec_record)
            }
            val seriesLabel = program?.let { p ->
                val n = com.nuvio.tv.livetv.data.LiveTvRepository.normalize(titleMarks(p.title).title)
                if (series.any { !it.matchKeyword && it.channel.key == channel.key && it.norm == n }) stringResource(R.string.iptv_gx_rec_series_stop) else stringResource(R.string.iptv_gx_rec_series)
            }
            val recordSeriesText = stringResource(R.string.iptv_gx_rec_series)
            val canRestart = viewModel.canWatchFromStart(channel)
            val bell = com.nuvio.tv.livetv.calendar.rememberLiveBell(program, channel)
            val from = playlistNames[channel.sourceId] ?: channel.sourceName
            com.nuvio.tv.ui.components.NuvioMenuDialog(
                title = "${channel.number}  ${channel.name}",
                onDismiss = onDismiss,
                details = {
                    LiveText(
                        listOfNotNull(from.takeIf { it.isNotBlank() }, channel.group.takeIf { it.isNotBlank() }, if (playing) stringResource(R.string.iptv_mx_watching) else null)
                            .joinToString(" · "),
                        color = NuvioTheme.colors.TextSecondary, size = 13.sp
                    )
                    program?.let { LiveText(stringResource(R.string.iptv_backup_menu_now, titleMarks(it.title).title), color = NuvioTheme.colors.TextSecondary, size = 13.sp, maxLines = 1) }
                }
            ) {
                if (!playing || canRestart) MenuHeader(stringResource(R.string.iptv_gx_h_watch), first = true)
                if (!playing) MenuItem(stringResource(R.string.iptv_menu_switch_to_this_copy), Modifier.focusRequester(first), onClick = onSwitch)
                if (canRestart) {
                    MenuItem(viewModel.restartLabel(channel), if (playing) Modifier.focusRequester(first) else Modifier) {
                        if (viewModel.watchFromStart(channel)) onRestarted() else onDismiss()
                    }
                }
                if (bell != null) {
                    MenuHeader(stringResource(R.string.iptv_gx_h_this_show))
                    MenuItem(bell.label, onClick = { bell.toggle(); onDismiss() })
                }
                MenuHeader(stringResource(R.string.iptv_gx_h_record), first = playing && !canRestart)
                MenuItem(recordLabel, if (playing && !canRestart) Modifier.focusRequester(first) else Modifier) {
                    when {
                        recordingNow -> viewModel.toggleRecording(channel)
                        program != null -> viewModel.toggleScheduled(channel, program)
                        // No listings: record from now (an hour, as the play bar's Record does).
                        else -> viewModel.toggleRecording(channel)
                    }
                    onDismiss()
                }
                if (program != null && seriesLabel != null) {
                    MenuItem(seriesLabel) {
                        LiveTvNotice.show(viewModel.toggleSeries(channel, program))
                        onDismiss()
                    }
                }
                if (program != null && seriesLabel == recordSeriesText) {
                    MenuItem(stringResource(R.string.iptv_menu_record_new_episodes_only)) {
                        LiveTvNotice.show(viewModel.toggleSeries(channel, program, newOnly = true))
                        onDismiss()
                    }
                }
                MenuItem(stringResource(R.string.iptv_menu_schedule_a_recording), onClick = { step = "manual" })
                MenuHeader(stringResource(R.string.iptv_gx_h_favorites_groups))
                MenuItem(if (isFavorite) stringResource(R.string.iptv_gx_remove_favorite) else stringResource(R.string.iptv_gx_add_favorite)) {
                    viewModel.toggleFavorite(channel)
                    onDismiss()
                }
                MenuItem(stringResource(R.string.iptv_menu_copy_to_group), onClick = { step = "copy" })
                MenuHeader(stringResource(R.string.iptv_gx_h_edit_channel))
                MenuItem(stringResource(R.string.iptv_menu_rename_channel), onClick = { step = "rename" })
                MenuItem(stringResource(R.string.iptv_menu_change_channel_number), onClick = { step = "number" })
                val hiddenNotice = stringResource(R.string.iptv_backup_menu_hidden, channel.name)
                MenuItem(stringResource(R.string.iptv_menu_hide_channel)) {
                    viewModel.hideChannel(channel)
                    LiveTvNotice.show(hiddenNotice)
                    onDismiss()
                }
            }
            LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
        }
    }
}
