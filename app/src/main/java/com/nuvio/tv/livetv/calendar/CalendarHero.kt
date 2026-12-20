package com.nuvio.tv.livetv.calendar

import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.livetv.ui.LIVE_RED
import com.nuvio.tv.livetv.ui.LiveTag
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.formatClock
import com.nuvio.tv.ui.theme.NuvioTheme
import java.time.LocalDate

/** "S2 · E5 · Tonight 10:00 PM · FX". */
internal fun entryLine(e: CalendarEntry, use24h: Boolean, c: android.content.Context): String = listOfNotNull(
    e.episodeCode,
    e.league,
    dayWord(e.day, LocalDate.now(), c) + (e.airMs?.takeIf { !e.streaming }?.let { " " + formatClock(it, use24h) } ?: ""),
    e.guide?.channelName ?: e.network
).joinToString(" · ")

// -------------------------------------------------------------------- the big picture at the top

/**
 * The highlighted entry's wide picture, top right, fading into the page on the left and at the
 * bottom (the picture itself fades, so it blends into whatever background the page has, like
 * Nuvio's Home). Never a poster: those cut off heads when stretched wide.
 */
@Composable
internal fun HeroBackdrop(e: CalendarEntry?, use24h: Boolean) {
    val art = when {
        e == null || e.kind == CalendarKind.GAME -> null
        e.spoiler -> e.background
        else -> e.background ?: e.episodeImage
    }
    val phone = com.nuvio.tv.mobile.rememberIsMobileView() // Full-width, dimmed picture that fades out before the tabs
    Box(Modifier.fillMaxWidth().height(if (phone) (HERO_H + 20).dp else (HERO_H + 120).dp)) {
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .fillMaxWidth(if (phone) 1f else 0.74f)
                .fillMaxHeight()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    // Left edge: clear to solid across the first 60%. Bottom: solid to clear over the last 45%.
                    if (!phone) drawRect(
                        Brush.horizontalGradient(
                            0f to Color.Transparent, 0.18f to Color.Black.copy(alpha = 0.25f),
                            0.42f to Color.Black.copy(alpha = 0.75f), 0.62f to Color.Black
                        ),
                        blendMode = BlendMode.DstIn
                    )
                    drawRect(
                        if (phone) Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.5f), 0.45f to Color.Black.copy(alpha = 0.4f), 0.85f to Color.Black.copy(alpha = 0.1f), 1f to Color.Transparent)
                        else Brush.verticalGradient(0f to Color.Black, 0.55f to Color.Black, 0.8f to Color.Black.copy(alpha = 0.45f), 1f to Color.Transparent),
                        blendMode = BlendMode.DstIn
                    )
                }
        ) {
            if (e != null && e.kind == CalendarKind.GAME && e.teams.size == 2) {
                GameArt(e, use24h, big = true, modifier = Modifier.fillMaxSize())
            } else {
                Crossfade(targetState = art, animationSpec = tween(350), label = "calendarHero") { url ->
                    if (url != null) {
                        coil3.compose.AsyncImage(
                            model = url, contentDescription = null, contentScale = ContentScale.Crop,
                            alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun Hero(
    e: CalendarEntry?,
    st: CalendarLiveStatus,
    now: Long,
    use24h: Boolean,
    loading: Boolean
) {
    val ph = com.nuvio.tv.mobile.rememberIsMobileView() // Centred hero on a phone
    val phCenter = if (ph) Alignment.CenterHorizontally else Alignment.Start
    val phText = if (ph) androidx.compose.ui.text.style.TextAlign.Center else null
    val phWide = if (ph) Modifier.fillMaxWidth() else Modifier.width(560.dp)
    Column(
        Modifier.fillMaxWidth().height(HERO_H.dp).padding(start = com.nuvio.tv.mobile.mobileDp(64.dp, 12.dp), top = 26.dp, end = com.nuvio.tv.mobile.mobileDp(40.dp, 12.dp)),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = phCenter
    ) {
        if (e == null) {
            LiveText(stringResource(R.string.iptv_calendar_calendar), size = 30.sp, weight = FontWeight.ExtraBold)
            LiveText(if (loading) stringResource(R.string.iptv_calendar_ui_looking_up_your_shows) else stringResource(R.string.iptv_calendar_ui_nothing_to_show_here_yet), size = 15.sp, color = NuvioTheme.colors.TextSecondary)
            return@Column
        }
        val today = LocalDate.now()
        val airMs = e.airMs
        val onNow = e.live || (airMs != null && now in airMs until airMs + (e.runtimeMin ?: 30) * 60_000L)
        // A followed show with nothing announced: its name and a line about it (no date, no tags).
        val plain = e.key.startsWith("follow|")
        if (!plain) Row(horizontalArrangement = if (ph) Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally) else Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, modifier = if (ph) Modifier.fillMaxWidth() else Modifier) {
            val heroContext = androidx.compose.ui.platform.LocalContext.current
            if (onNow) LiveTag(stringResource(R.string.iptv_calendar_badge_on_now), LIVE_RED, Color.White)
            e.tags.take(2).forEach { TagChip(it) }
            LiveTag(soonText(e, now, today, heroContext).uppercase(), Color.White.copy(alpha = 0.16f), Color.White)
            if (e.watched) LiveTag(stringResource(R.string.iptv_calendar_badge_watched), Color.White.copy(alpha = 0.16f), Color.White)
            LiveBadges(st)
        }
        LiveText(e.title.uppercase(), size = com.nuvio.tv.mobile.mobileSp(28.sp, 24.sp).let { it }, weight = FontWeight.ExtraBold, shadow = true, modifier = phWide, align = phText, maxLines = if (ph) 2 else 1)
        val line = if (plain) e.note.orEmpty() else when (e.kind) {
            CalendarKind.GAME -> listOfNotNull(e.league, e.note, e.score).joinToString(" · ")
            CalendarKind.MOVIE -> e.note ?: if (CalendarTag.AT_HOME in e.tags) stringResource(R.string.iptv_calendar_ui_out_to_watch_at_home) else ""
            else -> listOfNotNull(
                e.episodeCode,
                seasonDrop(e),
                if (e.spoiler) stringResource(R.string.iptv_calendar_title_hidden) else e.episodeTitle
            ).joinToString(" · ")
        }
        if (line.isNotBlank()) LiveText(line, size = 16.sp, weight = FontWeight.SemiBold, shadow = true, modifier = phWide, align = phText)
        val whenText = dayWord(e.day, today, androidx.compose.ui.platform.LocalContext.current) + when {
            airMs != null && !e.streaming -> " " + formatClock(airMs, use24h)
            e.streaming && e.kind == CalendarKind.EPISODE -> " · " + stringResource(R.string.iptv_calendar_streaming)
            else -> ""
        }
        if (!plain) LiveText(
            listOfNotNull(whenText, e.guide?.channelName ?: e.network, e.runtimeMin?.let { stringResource(R.string.iptv_calendar_minutes, it) }).joinToString(" · "),
            size = 13.sp, color = NuvioTheme.colors.TextSecondary, shadow = true, modifier = phWide, align = phText
        )
        val about = e.description?.takeIf { !e.spoiler && it.isNotBlank() }
        if (about != null) LiveText(about, size = 13.sp, color = NuvioTheme.colors.TextSecondary, maxLines = 1, modifier = phWide, align = phText)
        Spacer(Modifier.weight(1f))
        Spacer(Modifier.height(4.dp))
    }
}

// -------------------------------------------------------------------- the agenda: rows of cards, by day
