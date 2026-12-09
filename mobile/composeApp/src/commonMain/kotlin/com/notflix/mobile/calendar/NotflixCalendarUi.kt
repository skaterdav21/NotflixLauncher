package com.notflix.mobile.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.notflix.mobile.appearance.NotflixColors
import com.notflix.mobile.detail.isoDateUtc
import com.notflix.mobile.age.rememberTitleFilter
import com.notflix.mobile.home.notflixLocalEpochDay
import com.notflix.mobile.home.notflixLocalTime
import com.notflix.mobile.home.notflixWeekdayName
import com.notflix.mobile.shell.NotflixFullScreen
import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watchprogress.WatchProgressClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.core.auth.AuthRepository
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.extras_remind_me
import nuvio.composeapp.generated.resources.extras_reminded
import nuvio.composeapp.generated.resources.notflix_tv_calendar_empty
import nuvio.composeapp.generated.resources.notflix_tv_calendar_episode
import nuvio.composeapp.generated.resources.notflix_tv_calendar_error
import nuvio.composeapp.generated.resources.notflix_tv_calendar_source_nuvio
import nuvio.composeapp.generated.resources.notflix_tv_calendar_source_trakt
import nuvio.composeapp.generated.resources.notflix_tv_calendar_title
import nuvio.composeapp.generated.resources.notflix_tv_calendar_today
import nuvio.composeapp.generated.resources.notflix_tv_calendar_tomorrow
import org.jetbrains.compose.resources.stringResource

/**
 * The TV's `NotflixCalendarScreen` on its own screen: releases of the next 30 days by day, from
 * Trakt or from the shows Nuvio follows. Hidden titles and titles above the age limit are left out.
 */
@Composable
internal fun NotflixCalendarScreen(onOpen: ((MetaPreview) -> Unit)?, onBack: () -> Unit) {
    val published by NotflixCalendarState.upcoming.collectAsStateWithLifecycle()
    val profile by ProfileRepository.state.collectAsStateWithLifecycle()
    val account by AuthRepository.state.collectAsStateWithLifecycle()
    val upcoming = remember(published, profile, account, NotflixCalendarState.owner) {
        published.takeIf { NotflixCalendarState.owner?.isCurrent() == true }.orEmpty()
    }
    val titleFilter = rememberTitleFilter()
    var attempt by remember { mutableIntStateOf(0) }
    var result by remember(profile, account) { mutableStateOf<CalendarResult?>(null) }
    var failed by remember(profile, account) { mutableStateOf(false) }
    LaunchedEffect(upcoming, attempt, profile, account) {
        failed = false
        result = null
        val loaded = try {
            NotflixCalendar.upcoming(upcoming, CurrentDateProvider.todayIsoDate())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
            null
        }
        currentCoroutineContext().ensureActive()
        result = loaded
    }
    val reminders by NotflixRemindersRepository.reminders.collectAsStateWithLifecycle()
    LaunchedEffect(profile) { NotflixRemindersRepository.ensureLoaded() }
    val today = remember { notflixLocalEpochDay(WatchProgressClock.nowEpochMs()) }
    val days = remember(result, titleFilter, today) {
        val allowed = result?.entries.orEmpty().filter { entry ->
            titleFilter.items(listOf(MetaPreview(id = entry.contentId, type = entry.contentType, name = entry.seriesName))).isNotEmpty()
        }
        groupByLocalDay(allowed, today)
    }
    NotflixFullScreen(title = stringResource(Res.string.notflix_tv_calendar_title), onBack = onBack) {
        val shown = result
        when {
            failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(Res.string.notflix_tv_calendar_error), color = NotflixColors.Text,
                    modifier = Modifier.clickable(role = Role.Button) { attempt++ }.padding(16.dp),
                )
            }
            shown == null -> Unit
            else -> LazyColumn(Modifier.fillMaxSize().testTag("notflix-calendar"), contentPadding = PaddingValues(bottom = 24.dp)) {
                item(key = "source") {
                    Text(
                        stringResource(
                            if (shown.source == CalendarSource.TRAKT) Res.string.notflix_tv_calendar_source_trakt
                            else Res.string.notflix_tv_calendar_source_nuvio,
                        ),
                        color = NotflixColors.Secondary, fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                if (days.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            stringResource(Res.string.notflix_tv_calendar_empty), color = NotflixColors.Text, fontSize = 15.sp,
                            modifier = Modifier.padding(16.dp).testTag("notflix-calendar-empty"),
                        )
                    }
                }
                days.forEach { day ->
                    item(key = "day-${day.epochDay}") {
                        Text(
                            dayLabel(day.epochDay, today), color = NotflixColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
                        )
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(day.entries, key = { idx, e -> "${e.contentId}:${e.season}:${e.episode}:$idx" }, contentType = { _, _ -> "calendar_card" }) { _, entry ->
                                val reminderKey = NotflixRemindersRepository.keyOf(entry.contentId, entry.season, entry.episode)
                                val reminded = reminderKey in reminders
                                CalendarCard(
                                    entry = entry,
                                    reminded = reminded,
                                    onToggleReminder = {
                                        NotflixRemindersRepository.toggle(
                                            NotflixReleaseReminder(
                                                key = reminderKey,
                                                contentId = entry.contentId,
                                                contentType = entry.contentType,
                                                title = entry.seriesName,
                                                season = entry.season,
                                                episode = entry.episode,
                                                episodeTitle = entry.episodeTitle,
                                                airDateIso = isoDateUtc(day.epochDay * 86_400_000L),
                                                airEpochMs = entry.airEpochMs,
                                                poster = entry.poster,
                                            ),
                                        )
                                        com.nuvio.app.features.notifications.EpisodeReleaseNotificationsRepository.refreshCustomReminders()
                                    },
                                ) {
                                    onOpen?.invoke(MetaPreview(id = entry.contentId, type = entry.contentType, name = entry.seriesName, poster = entry.poster))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun dayLabel(epochDay: Long, today: Long): String = when (epochDay) {
    today -> stringResource(Res.string.notflix_tv_calendar_today)
    today + 1 -> stringResource(Res.string.notflix_tv_calendar_tomorrow)
    else -> {
        val iso = isoDateUtc(epochDay * 86_400_000L)
        "${notflixWeekdayName(epochDay, Locale.current.toLanguageTag())}, ${formatReleaseDateForDisplay(iso)}"
    }
}

@Composable
private fun CalendarCard(
    entry: CalendarEntry,
    reminded: Boolean,
    onToggleReminder: () -> Unit,
    onClick: () -> Unit,
) {
    val episodeCode = if (entry.season != null && entry.episode != null) {
        stringResource(Res.string.notflix_tv_calendar_episode, entry.season, entry.episode)
    } else null
    val time = entry.airEpochMs?.let { notflixLocalTime(it, Locale.current.toLanguageTag()) }
    Column(
        Modifier.width(120.dp).clip(RoundedCornerShape(5.dp)).background(NotflixColors.Card)
            .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = entry.seriesName }.padding(5.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(3.dp)).background(NotflixColors.Background)) {
            Text(
                entry.seriesName, color = NotflixColors.Secondary, fontSize = 12.sp, maxLines = 4, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.Center).padding(8.dp),
            )
            if (!entry.poster.isNullOrBlank()) {
                val calContext = coil3.compose.LocalPlatformContext.current
                val calRequest = remember(entry.poster, calContext) {
                    coil3.request.ImageRequest.Builder(calContext)
                        .data(entry.poster)
                        .size(240, 360)
                        .precision(coil3.size.Precision.INEXACT)
                        .build()
                }
                AsyncImage(model = calRequest, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (reminded) NotflixColors.Accent else androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.72f))
                    .clickable(role = Role.Button, onClick = onToggleReminder)
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            ) {
                Text(
                    text = stringResource(
                        if (reminded) nuvio.composeapp.generated.resources.Res.string.extras_reminded
                        else nuvio.composeapp.generated.resources.Res.string.extras_remind_me,
                    ),
                    color = NotflixColors.Text,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
        }
        Text(
            entry.seriesName, color = NotflixColors.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp),
        )
        Text(
            listOfNotNull(episodeCode, entry.episodeTitle).joinToString(" · "), color = NotflixColors.Secondary, fontSize = 11.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (time != null) Text(time, color = NotflixColors.Accent, fontSize = 11.sp, maxLines = 1)
    }
}
