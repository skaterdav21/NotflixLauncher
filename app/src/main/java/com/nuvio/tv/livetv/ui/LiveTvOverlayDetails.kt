package com.nuvio.tv.livetv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.FilterNone
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.mobile.OverlayTouch.Part
import com.nuvio.tv.mobile.overlayTap
import com.nuvio.tv.ui.components.SkinPanelKind
import com.nuvio.tv.ui.components.skinPanel
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay

/**
 * Modern Interface: the details card beside the channels. The show's poster (or the channel's logo),
 * "CHANNEL · ON NOW", the title, episode · times · time left, the description, the buttons
 * ([buttons], [focusedButton] where the remote is, -1 none) and the next two shows ([upcoming]).
 * A 24/7 channel with no listing shows what it plays instead.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun ModernDetailsCard(
    viewModel: LiveTvViewModel,
    channel: LiveChannel,
    listed: EpgProgram?,
    now: Long,
    use24h: Boolean,
    dayLabels: GuideDayLabels,
    showEpisodes: Boolean,
    showPosters: Boolean,
    buttons: List<String>,
    focusedButton: Int,
    upcoming: List<EpgProgram>,
    modifier: Modifier = Modifier,
) {
    val mui = com.nuvio.tv.livetv.mui.Mui
    val context = androidx.compose.ui.platform.LocalContext.current
    val p = rememberShowDetails(channel.key, listed)
    val about = rememberChannelAbout(channel, listed)
    val poster by androidx.compose.runtime.produceState<String?>(null, channel.key, listed?.startMs, showPosters, viewModel.matchFixes.collectAsState().value) {
        value = null
        if (!showPosters) return@produceState
        if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isChannelFiller(channel, listed)) {
            delay(250); value = viewModel.channelPoster(channel, listed); return@produceState
        }
        if (listed == null || com.nuvio.tv.livetv.data.LiveTvRepository.isPlaceholderTitle(listed.title)) return@produceState
        value = listed.icon?.takeIf { it.isNotBlank() }
        delay(250) // no lookup for every channel while moving quickly
        runCatching { viewModel.posterFor(listed.title, listed, channel) }.getOrNull()?.let { value = it }
    }
    val live = p != null && now >= p.startMs && now < p.stopMs
    val title = when {
        p != null && !com.nuvio.tv.livetv.data.LiveTvRepository.isPlaceholderTitle(p.title) -> titleMarks(p.title).title
        about != null -> about.name
        else -> channel.name
    }
    val when_ = when {
        p == null -> null
        live -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.mpb_on_now)
        else -> dayLabels.label(p.startMs, now, fullWeekday = true)
    }
    val meta = if (p != null) listOfNotNull(
        p.episode?.takeIf { showEpisodes && it.isNotBlank() },
        formatRange(p.startMs, p.stopMs, use24h),
        if (live) minutesLeftLabel(context, p.stopMs, now) else null
    ).joinToString(" · ") else about?.let { aboutLine(it) }.orEmpty()
    val description = p?.description?.takeIf { it.isNotBlank() } ?: about?.description?.takeIf { it.isNotBlank() }
    Column(
        modifier.padding(start = 20.dp, top = 20.dp, end = 20.dp).widthIn(max = 330.dp)
            .skinPanel(RoundedCornerShape(18.dp), fill = mui.Panel.copy(alpha = 0.92f), border = null, kind = SkinPanelKind.OVER_VIDEO).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.width(odp(70f)).height(odp(105f)).clip(RoundedCornerShape(10.dp)).background(mui.Raised),
                contentAlignment = Alignment.Center
            ) {
                val shown = poster
                if (shown != null) coil3.compose.AsyncImage(
                    model = shown, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                ) else ChannelLogo(channel.logo, backup = channel.logoBackup, size = odp(44f))
            }
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                LiveText(
                    listOfNotNull(channel.name, when_).joinToString(" · ").uppercase(),
                    color = mui.Dim, size = osp(11f), weight = FontWeight.Bold
                )
                LiveText(title, size = osp(18f), weight = FontWeight.Bold, maxLines = 2)
                if (meta.isNotBlank()) LiveText(meta, color = mui.Text.copy(alpha = 0.75f), size = osp(13f), maxLines = 2)
                if (live && p != null) com.nuvio.tv.livetv.mui.MuiProgress(p.progress(now), height = 3.dp, color = mui.Text.copy(alpha = 0.8f))
            }
        }
        if (description != null) ScrollingDescription(description, color = mui.Text.copy(alpha = 0.65f), size = osp(13f), maxLines = 4)
        // The buttons always stay on one line (so Down always means the full schedule): with room, every button shows its
        // name; without, only the highlighted one keeps it and the others shrink to their icon.
        if (buttons.isNotEmpty()) {
            val labelWatch = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.mui_watch_now)
            val labelRecord = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.mpb_record)
            val labelStart = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.mui_from_the_start)
            val labelBackups = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.mpb_backups)
            FitButtonsRow { compact ->
                buttons.forEachIndexed { i, label ->
                    val on = i == focusedButton
                    val iconOnly = compact && !on
                    val shape = RoundedCornerShape(50)
                    val icon = when (label) {
                        labelWatch -> androidx.compose.material.icons.Icons.Filled.PlayArrow
                        labelRecord -> androidx.compose.material.icons.Icons.Filled.FiberManualRecord
                        labelStart -> androidx.compose.material.icons.Icons.Filled.History
                        labelBackups -> androidx.compose.material.icons.Icons.Filled.FilterNone
                        else -> androidx.compose.material.icons.Icons.Filled.Search
                    }
                    Row(
                        Modifier.clip(shape)
                            .background(if (on) NuvioTheme.colors.FocusBackground else mui.Card)
                            .border(2.dp, if (on) NuvioTheme.colors.FocusRing else Color.Transparent, shape).overlayTap(Part.BUTTON, i)
                            .padding(horizontal = if (iconOnly) 11.dp else 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Icon(
                            icon, contentDescription = if (iconOnly) label else null, modifier = Modifier.size(16.dp),
                            tint = if (label == labelRecord) Color(0xFFFF5A5F) else if (on) NuvioTheme.colors.TextPrimary else mui.Text, // theme-check: ok: the record dot's red
                        )
                        if (!iconOnly) LiveText(
                            label, size = osp(13f), weight = FontWeight.SemiBold,
                            color = if (on) NuvioTheme.colors.TextPrimary else mui.Text,
                        )
                    }
                }
            }
        }
        if (upcoming.isNotEmpty()) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(mui.Line))
            upcoming.forEach { u ->
                Row(Modifier.overlayTap(Part.OPEN_SCHEDULE)) {
                    LiveText(formatClock(u.startMs, use24h), color = mui.Dim, size = osp(13f), modifier = Modifier.widthIn(min = odp(if (use24h) 44f else 64f)))
                    Spacer(Modifier.width(10.dp))
                    LiveText(titleMarks(u.title).title, size = osp(13f), modifier = Modifier.weight(1f))
                }
            }
        }
        if (focusedButton >= 0 && com.nuvio.tv.mobile.keyHintsShown) LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.mov_hint_details), color = mui.Dim, size = osp(11f))
    }
}
