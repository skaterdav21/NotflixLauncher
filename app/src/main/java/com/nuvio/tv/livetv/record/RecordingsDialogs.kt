@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.record

import com.nuvio.tv.livetv.ui.LiveType
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ui.plainProblem
import com.nuvio.tv.ui.util.datePattern
import kotlinx.coroutines.flow.first
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.nuvio.tv.livetv.mui.muiScreenBackground
import com.nuvio.tv.livetv.mui.muiPageFrame

/** At the end of an action's name: the choice in use, shown as a tick at the row's end. */
internal const val ACTION_TICK = "  ✓"

@Composable
internal fun RecordingActionDialog(
    title: String,
    detail: String?,
    actions: List<Pair<String, () -> Unit>>,
    onDismiss: () -> Unit
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(80); runCatching { first.requestFocus() } }
    // The launcher menu (docs/THEME.md); it scrolls when the choices don't all fit.
    com.nuvio.tv.ui.components.NuvioMenuDialog(
        title = title,
        onDismiss = onDismiss,
        details = if (detail.isNullOrBlank()) null else ({
            LiveText(detail, size = LiveType.Body, color = NuvioTheme.colors.TextSecondary, maxLines = 6)
        })
    ) {
        actions.forEachIndexed { i, (label, action) ->
            com.nuvio.tv.ui.components.NuvioMenuRow(label.removeSuffix(ACTION_TICK), onClick = action, value = if (label.endsWith(ACTION_TICK)) "✓" else null, modifier = if (i == 0) Modifier.focusRequester(first) else Modifier)
        }
    }
}

/** Hold OK → Information: what a recording is, how big it is and where it's kept. */
@Composable
internal fun RecordingInfoDialog(rec: LiveTvRecording, savedOn: String, playlist: String?, about: String?, onDismiss: () -> Unit) {
    val commercials = commercialStatusLabel(rec)
    val commercialsTitle = androidx.compose.ui.res.stringResource(R.string.iptv_dvr_status_title)
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(80); runCatching { first.requestFocus() } }
    val day = SimpleDateFormat(datePattern("EEEdMMM"), Locale.getDefault())
    val time = SimpleDateFormat(com.nuvio.tv.livetv.ui.LiveClock.timePattern(), Locale.getDefault())
    val aired = if (rec.programStartMs > 0 && rec.programStopMs > rec.programStartMs)
        day.format(Date(rec.programStartMs)) + ", " + time.format(Date(rec.programStartMs)) + " – " + time.format(Date(rec.programStopMs))
    else day.format(Date(rec.startedAtMs)) + ", " + time.format(Date(rec.startedAtMs))
    val c = androidx.compose.ui.platform.LocalContext.current
    fun soFar(v: String) = if (rec.isRecording) c.getString(R.string.iptv_recui_so_far, v) else v
    val rows = buildList {
        add(c.getString(R.string.iptv_recui_info_channel) to rec.channelName)
        playlist?.let { add(c.getString(R.string.iptv_recui_info_playlist) to it) }
        rec.episode?.let { add(c.getString(R.string.iptv_recui_info_episode) to it) }
        add(c.getString(R.string.iptv_recui_info_aired) to aired)
        add(c.getString(R.string.iptv_recui_info_length) to if (rec.durationSec > 0) soFar(durationLabel(c, rec.durationSec)) else "—")
        add(c.getString(R.string.iptv_recui_info_size) to if (rec.sizeBytes > 0) soFar(sizeLabel(rec.sizeBytes)) else "—")
        add(c.getString(R.string.iptv_recui_info_recorded_row) to c.getString(when {
            rec.isRecording && rec.fromCatchup -> R.string.iptv_recui_saving_catchup_now
            rec.isRecording && rec.fromOtherTv -> R.string.iptv_recui_recording_other_tv
            rec.isRecording -> R.string.iptv_recui_recording_now
            rec.fromCatchup -> R.string.iptv_recui_from_catchup
            rec.fromOtherTv -> R.string.iptv_recui_live_other_tv
            else -> R.string.iptv_recui_live_aired
        }))
        add(c.getString(R.string.iptv_recui_info_saved_on) to savedOn)
        if (rec.keepForever) add(c.getString(R.string.iptv_recui_info_kept) to c.getString(R.string.iptv_recui_kept_forever))
        plainProblem(c, rec.problem)?.let { add(c.getString(R.string.iptv_recui_info_note) to it) }
        commercials?.let { add(commercialsTitle to it) }
    }
    com.nuvio.tv.livetv.ui.LiveDialog(onDismiss = onDismiss, width = 520.dp) {
        LiveText(rec.title, size = LiveType.Large, weight = FontWeight.Bold, maxLines = 2, modifier = Modifier.spokenHeading())
        about?.let {
            Spacer(Modifier.height(8.dp))
            LiveText(it, size = LiveType.Body, color = NuvioTheme.colors.TextSecondary, maxLines = 6)
        }
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            rows.forEach { (k, v) ->
                Row(modifier = Modifier.padding(vertical = 3.dp)) {
                    LiveText(k, color = NuvioTheme.colors.TextSecondary, size = LiveType.Body, modifier = Modifier.width(110.dp))
                    LiveText(v, size = LiveType.Body, maxLines = 2, modifier = Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(10.dp))
            com.nuvio.tv.livetv.ui.MenuItem(stringResource(R.string.iptv_menu_close), Modifier.focusRequester(first), onDismiss)
        }
    }
}

/** "This Device" or the drive's name, for the folder a recording is in. */
internal fun savedOnLabel(c: android.content.Context, storage: RecordingsViewModel.Storage, dir: String): String {
    val choice = storage.choiceOf(dir)
    return choice?.label ?: c.getString(if (dir.startsWith("/storage/emulated") || dir.startsWith("/data/")) R.string.iptv_recui_this_device else R.string.iptv_recui_drive_unplugged)
}
