package com.nuvio.tv.livetv.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay

/**
 * Launcher: a [ScrollingDescription] that is as tall as the text needs, up to [maxLines] lines, instead of a fixed
 * number of lines. Longer text still scrolls inside the cap. Used by the channel list / EPG overlay's details card
 * and its "Channel info" dialog. Fork file.
 */
@Composable
internal fun ExpandingDescription(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = NuvioTheme.colors.TextSecondary,
    size: TextUnit = 14.sp,
    minLines: Int = 2,
    maxLines: Int = 14
) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val width = constraints.maxWidth
        val lines = remember(text, size, width) {
            if (width <= 0 || width == Constraints.Infinity) minLines
            else measurer.measure(
                text = AnnotatedString(text),
                style = TextStyle(fontSize = size, lineHeight = size * 1.3f),
                constraints = Constraints(maxWidth = width)
            ).lineCount
        }
        ScrollingDescription(text, color = color, size = size, maxLines = lines.coerceIn(minLines, maxLines))
    }
}

/**
 * Launcher: "Channel info" in the overlay's hold-OK menu, like the guide's "Program info": the channel, the show's time
 * and its whole description. Own file; LiveTvOverlayMode makes the calls.
 */
@Composable
internal fun OverlayChannelInfoDialog(
    channel: LiveChannel,
    program: EpgProgram,
    now: Long,
    use24h: Boolean,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val details = rememberShowDetails(channel.key, program) ?: program
    val about = rememberChannelAbout(channel, details)
    val close = remember { FocusRequester() }
    val day = if (DateUtils.isToday(details.startMs)) null
        else DateUtils.formatDateTime(context, details.startMs, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL)
    val meta = listOfNotNull(
        "${channel.number}  ${channel.name}",
        (day?.let { "$it, " }.orEmpty()) + formatRange(details.startMs, details.stopMs, use24h),
        details.episode,
        details.category
    ).joinToString("  ·  ")
    val description = details.description?.takeIf { it.isNotBlank() }
        ?: about?.description?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.iptv_guide_no_description)
    LiveDialog(onDismiss = onDismiss, width = 640.dp) {
        Column(Modifier.fillMaxWidth()) {
            LiveText(programDisplayTitle(details), size = 24.sp, weight = FontWeight.Bold, maxLines = 2)
            Spacer(Modifier.height(6.dp))
            LiveText(meta, color = NuvioTheme.colors.TextSecondary, size = 14.sp, maxLines = 2)
            about?.let { aboutLine(it).takeIf { line -> line.isNotBlank() } }?.let {
                Spacer(Modifier.height(4.dp))
                LiveText(it, color = NuvioTheme.colors.TextSecondary, size = 14.sp)
            }
            Spacer(Modifier.height(12.dp))
            ExpandingDescription(description, size = 16.sp, color = NuvioTheme.colors.TextSecondary, maxLines = 12)
            Spacer(Modifier.height(18.dp))
            MenuItem(stringResource(R.string.action_close), Modifier.focusRequester(close), onDismiss)
        }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { close.requestFocus() } }
}
