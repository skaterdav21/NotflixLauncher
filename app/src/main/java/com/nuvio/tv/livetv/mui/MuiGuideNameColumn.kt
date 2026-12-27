package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings

// The channel column at the left of the guide: how wide it is, and what a row shows in it.

private val NAME_W = 313.dp

/** Room for a channel name in that column: about this much a letter, and never less or more than these. */
private const val NAME_LETTER = 10f
private const val NAME_LEAST = 64f
private const val NAME_MOST = 190f

/** The least the column gets, so the day above it ("Today") still reads. */
private val COLUMN_LEAST = 112.dp

/** What the channels in the list need room for: a mark none of them has takes no space. */
internal data class GuideNameMarks(val star: Boolean, val catchup: Boolean, val digits: Int, val nameRoom: Dp) {
    companion object {
        fun of(channels: List<LiveChannel>, favorites: Set<String>): GuideNameMarks {
            val lengths = channels.map { it.name.length }.sorted()
            return GuideNameMarks(
                star = channels.any { it.key in favorites },
                catchup = channels.any { it.catchup != null },
                digits = channels.maxOfOrNull { it.number.toString().length } ?: 1,
                nameRoom = ((lengths.getOrNull(lengths.size * 9 / 10) ?: 0) * NAME_LETTER).coerceIn(NAME_LEAST, NAME_MOST).dp,
            )
        }
    }
}

/** Names off and numbers on: the badge sits under the number. */
private val LiveTvSettings.badgeUnderNumber get() = !showChannelNames && showChannelNumbers

/** Names off: room for the list's longest number, and the badge under it. Follows Text Size. */
@Composable
private fun numberSlot(s: LiveTvSettings, marks: GuideNameMarks): Dp {
    val number = with(LocalDensity.current) { (marks.digits * 10.5f).sp.toDp() } + 8.dp
    return if (s.showQualityBadges) number.coerceAtLeast(QUALITY_SLOT) else number
}

/** The column's width: only what is switched on, and what this list has. [guideW] is the whole guide's width. */
@Composable
internal fun guideNameWidth(s: LiveTvSettings, marks: GuideNameMarks, guideW: Dp): Dp {
    val detailed = s.showChannelNames && s.detailedGuideRows
    val ends = 30.dp + // padding
        (if (marks.star) 22.dp else 0.dp) +
        (if (marks.catchup) 22.dp else 0.dp) +
        (if (s.showQualityBadges && !s.badgeUnderNumber) QUALITY_SLOT + 6.dp else 0.dp)
    val fitted = marks.nameRoom + ends +
        (if (s.showChannelLogos) 79.dp else 0.dp) +
        (if (s.showChannelNumbers && s.twoLineChannelNames && !detailed) 46.dp else 0.dp)
    return when {
        guideW <= 0.dp -> NAME_W
        !s.showChannelNames -> (ends +
            (if (s.showChannelNumbers) numberSlot(s, marks) else 0.dp) +
            (if (s.showChannelLogos) LOGO_ONLY_H * LOGO_ONLY_WIDE else 0.dp)).coerceAtLeast(COLUMN_LEAST)
        detailed -> minOf(fitted, (guideW * 0.34f).coerceIn(230.dp, 420.dp))
        else -> minOf(fitted, (guideW * 0.26f).coerceIn(190.dp, 330.dp))
    }
}

/**
 * The channel at the start of a guide row, following Live TV's settings: number, logo and name each on or off,
 * long names on two lines, or detailed rows (the matchup above the feed name and number).
 */
@Composable
internal fun GuideNameCell(
    ch: LiveChannel,
    s: LiveTvSettings,
    rowSel: Boolean,
    nameW: Dp,
    marks: GuideNameMarks,
    focused: Boolean = false,
    favorite: Boolean = false,
    playing: Boolean = false,
    quality: String? = null,
) {
    val nameColor = if (rowSel) Mui.Text else Mui.Text.copy(alpha = 0.86f)
    val accent = Mui.accent
    Row(
        Modifier.width(nameW).fillMaxHeight().padding(vertical = 4.dp).padding(end = 12.dp)
            .clip(com.nuvio.tv.ui.components.pageCardShape(14.dp))
            // The channel of the show you are on is marked, so the eye can follow the row. Browsing by channel name,
            // the name under the highlight gets the same look as a highlighted show (lighter fill, accent bar).
            .background(if (focused) Mui.Focus else if (rowSel) Mui.Card else Color.Transparent)
            .drawBehind {
                if (focused) drawRoundRect(
                    accent, Offset(0f, size.height * 0.2f), Size(4.dp.toPx(), size.height * 0.6f),
                    CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                )
                // Settings › Live TV › Mark the playing channel: an outline around the channel that is playing.
                if (playing && s.markPlayingChannel && !focused) drawRoundRect(
                    accent, style = Stroke(2.dp.toPx()),
                    cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                )
            }
            .padding(start = 8.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val numberAside = s.showChannelNumbers && (!s.showChannelNames || (s.twoLineChannelNames && !s.detailedGuideRows))
        // Names off: the quality badge goes under the number, so it takes no width of its own.
        val badgeUnderNumber = s.showQualityBadges && s.badgeUnderNumber
        if (numberAside) Column(Modifier.width(if (s.showChannelNames) 46.dp else numberSlot(s, marks))) {
            MuiText("${ch.number}", size = if (s.showChannelNames) 15 else 17, weight = FontWeight.SemiBold, color = Mui.Dim)
            if (badgeUnderNumber && quality != null) MuiQualityBadge(quality, rowSel)
        }
        if (s.showChannelLogos) {
            // Wider slots so wide logos read at a glance; bigger still when names are off.
            if (s.showChannelNames) MuiLogo(ch.logo, 44.dp, wide = 1.5f, name = ch.name)
            else MuiLogo(ch.logo, LOGO_ONLY_H, wide = LOGO_ONLY_WIDE, name = ch.name)
            if (s.showChannelNames) Spacer(Modifier.width(13.dp))
        }
        if (s.showChannelNames) Column(Modifier.weight(1f)) {
            when {
                s.detailedGuideRows -> {
                    val label = remember(ch.name) { com.nuvio.tv.livetv.ui.guideFeedLabel(ch.name) }
                    MuiText(label.first, size = 16, weight = FontWeight.Bold, color = nameColor, marquee = focused)
                    val sub = listOfNotNull(label.second, ch.number.takeIf { s.showChannelNumbers }?.toString()).joinToString(" · ")
                    if (sub.isNotBlank()) MuiText(sub, size = 13, color = Mui.Dim)
                }
                s.twoLineChannelNames -> MuiText(ch.name, size = 16, weight = FontWeight.Bold, color = nameColor, maxLines = 2)
                else -> {
                    MuiText(ch.name, size = 17, weight = FontWeight.Bold, color = nameColor, marquee = focused)
                    if (s.showChannelNumbers) MuiText("${ch.number}", size = 15, color = Mui.Dim)
                }
            }
        }
        // Names off: the marks sit at the right end of the column.
        if (!s.showChannelNames) Spacer(Modifier.weight(1f))
        // The star, catch-up mark and quality badge each keep a fixed spot, so they line up from row to row
        // whether or not a channel has the others. A mark no channel in the list has takes no room.
        if (marks.star) Box(Modifier.padding(start = 6.dp).size(16.dp)) {
            if (favorite) Icon(Icons.Filled.Star, null, tint = Mui.Star, modifier = Modifier.fillMaxSize())
        }
        // Catch-up on this channel: the same mark as the classic guide and the Channels tab.
        if (marks.catchup) Box(Modifier.padding(start = 6.dp).size(16.dp)) {
            if (ch.catchup != null) Icon(
                Icons.Filled.History,
                stringResource(R.string.iptv_guide_catch_up),
                tint = if (rowSel) Mui.Text else Mui.Dim,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // Quality badge, last so they line up (as in the classic guide and the Channels tab).
        if (s.showQualityBadges && !badgeUnderNumber) Box(Modifier.padding(start = 6.dp).width(QUALITY_SLOT), contentAlignment = Alignment.CenterStart) {
            if (quality != null) MuiQualityBadge(quality, rowSel)
        }
    }
}

/** Logo size in the guide's channel column when channel names are off (height, and width as a multiple of it). */
private val LOGO_ONLY_H = 46.dp
private const val LOGO_ONLY_WIDE = 2f

/** The quality badge's fixed spot at the end of a channel's name cell (fits FHD / UHD), so badges line up. */
private val QUALITY_SLOT = 46.dp
