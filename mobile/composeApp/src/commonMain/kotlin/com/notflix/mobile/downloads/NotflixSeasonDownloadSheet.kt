package com.notflix.mobile.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.notflix.mobile.appearance.NotflixColors
import com.notflix.mobile.shell.NotflixFullScreen
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.downloads.DownloadEnqueueResult
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.watchprogress.buildPlaybackVideoId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.collections_tab_all
import nuvio.composeapp.generated.resources.extras_download_season_all_downloaded
import nuvio.composeapp.generated.resources.extras_download_season_loading_sources
import nuvio.composeapp.generated.resources.extras_download_season_none_found
import nuvio.composeapp.generated.resources.extras_download_season_pick_group
import nuvio.composeapp.generated.resources.extras_download_season_progress
import nuvio.composeapp.generated.resources.extras_download_season_queued
import nuvio.composeapp.generated.resources.extras_download_season_queued_with_skipped
import nuvio.composeapp.generated.resources.extras_download_season_start
import nuvio.composeapp.generated.resources.extras_download_season_title
import nuvio.composeapp.generated.resources.extras_download_season_unwatched_only
import nuvio.composeapp.generated.resources.notflix_download_no_files
import nuvio.composeapp.generated.resources.notflix_download_wifi_only
import nuvio.composeapp.generated.resources.notflix_episode_code
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun NotflixSeasonDownloadSheet(
    meta: MetaDetails,
    seasonNumber: Int,
    episodes: List<MetaVideo>,
    isEpisodeWatched: (MetaVideo) -> Boolean,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val smartSettings = remember { NotflixSmartDownloads.ensureLoaded() }
    var unwatchedOnly by remember(seasonNumber) { mutableStateOf(true) }
    var wifiOnly by remember(seasonNumber) { mutableStateOf(smartSettings.wifiOnly) }

    val pendingEpisodes = remember(episodes, unwatchedOnly) {
        episodes
            .filter { ep ->
                val s = ep.season ?: return@filter false
                val e = ep.episode ?: return@filter false
                if (unwatchedOnly && isEpisodeWatched(ep)) return@filter false
                !DownloadsRepository.hasAvailableDownload(meta.id, s, e)
            }
            .sortedBy { it.episode ?: Int.MAX_VALUE }
    }

    val firstEpisode = pendingEpisodes.firstOrNull()
    var sampleStreams by remember(firstEpisode?.id) { mutableStateOf<List<StreamItem>>(emptyList()) }
    var loadingSamples by remember(firstEpisode?.id) { mutableStateOf(false) }
    var selectedAddon by remember(firstEpisode?.id) { mutableStateOf<String?>(null) }
    var selectedLanguage by remember(firstEpisode?.id) { mutableStateOf<String?>(null) }

    val availableAddons = remember(sampleStreams) {
        sampleStreams.map { it.addonName.trim() }.filter { it.isNotBlank() }.distinct()
    }
    val availableLanguages = remember(sampleStreams) {
        val codes = linkedSetOf<String>()
        sampleStreams.forEach { stream ->
            val cls = com.notflix.mobile.streams.NotflixStreamPriority.classifyPriorityAudio(stream)
            codes += cls.languages
            if (cls.englishFallback) codes += "en"
        }
        com.notflix.mobile.streams.AUDIO_LANGUAGES.filter { it.code in codes }
    }
    val filteredSampleStreams = remember(sampleStreams, selectedAddon, selectedLanguage) {
        sampleStreams.filter { stream ->
            val addonOk = selectedAddon == null || stream.addonName.trim().equals(selectedAddon, ignoreCase = true)
            val langOk = selectedLanguage == null ||
                com.notflix.mobile.streams.NotflixStreamPriority.matchesAudioLanguages(stream, setOf(selectedLanguage!!))
            addonOk && langOk
        }
    }

    var isQueueing by remember { mutableStateOf(false) }
    var progressDone by remember { mutableIntStateOf(0) }
    var progressTotal by remember { mutableIntStateOf(0) }
    var queueJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(firstEpisode?.id, firstEpisode?.season, firstEpisode?.episode) {
        val ep = firstEpisode ?: run {
            sampleStreams = emptyList()
            loadingSamples = false
            return@LaunchedEffect
        }
        loadingSamples = true
        val videoId = buildPlaybackVideoId(meta.id, ep.season, ep.episode, ep.id)
        sampleStreams = runCatching {
            NotflixAutoDownloadEngine.fetchDownloadableStreamsForEpisode(
                type = meta.type,
                videoId = videoId,
                season = ep.season,
                episode = ep.episode,
            )
        }.getOrDefault(emptyList())
        loadingSamples = false
    }

    fun startBatch(referenceStream: StreamItem?) {
        if (isQueueing || pendingEpisodes.isEmpty()) return
        val targets = pendingEpisodes.toList()
        val preference = referenceStream?.let { DownloadSourcePreference.fromStream(it) }
        isQueueing = true
        progressDone = 0
        progressTotal = targets.size

        queueJob = scope.launch {
            var queued = 0
            var skipped = 0
            try {
                targets.forEachIndexed { index, ep ->
                    val preResolved = if (index == 0) referenceStream else null
                    val result = NotflixAutoDownloadEngine.resolveAndEnqueueEpisode(
                        contentType = meta.type,
                        parentMetaId = meta.id,
                        parentMetaType = meta.type,
                        title = meta.name,
                        logo = meta.logo,
                        poster = meta.poster,
                        background = meta.background,
                        episode = ep,
                        preference = preference,
                        wifiOnly = wifiOnly,
                        preResolvedStream = preResolved,
                    )
                    when (result) {
                        DownloadEnqueueResult.Started,
                        DownloadEnqueueResult.Replaced,
                        DownloadEnqueueResult.AlreadyAvailable -> queued++
                        else -> skipped++
                    }
                    progressDone = index + 1
                }
                val toast = when {
                    queued == 0 -> getString(Res.string.extras_download_season_none_found)
                    skipped > 0 -> getString(Res.string.extras_download_season_queued_with_skipped, queued, skipped)
                    else -> getString(Res.string.extras_download_season_queued, queued)
                }
                NuvioToastController.show(toast)
                onDismiss()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } finally {
                isQueueing = false
            }
        }
    }

    NotflixFullScreen(
        title = stringResource(Res.string.extras_download_season_title, seasonNumber),
        onBack = {
            queueJob?.cancel()
            onDismiss()
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (isQueueing) {
                Text(
                    text = stringResource(
                        Res.string.extras_download_season_progress,
                        seasonNumber,
                        progressDone,
                        progressTotal,
                    ),
                    color = NotflixColors.Text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                LinearProgressIndicator(
                    progress = {
                        if (progressTotal > 0) (progressDone.toFloat() / progressTotal.toFloat()).coerceIn(0f, 1f)
                        else 0f
                    },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    color = NotflixColors.Accent,
                )
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(NotflixColors.Card)
                        .clickable(role = Role.Button) {
                            queueJob?.cancel()
                            isQueueing = false
                        }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(Res.string.action_cancel),
                        color = NotflixColors.Text,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(Res.string.extras_download_season_unwatched_only),
                        color = NotflixColors.Text,
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = unwatchedOnly,
                        onCheckedChange = { unwatchedOnly = it },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(Res.string.notflix_download_wifi_only),
                        color = NotflixColors.Text,
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = wifiOnly,
                        onCheckedChange = { wifiOnly = it },
                    )
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.1f))

                if (pendingEpisodes.isEmpty()) {
                    Text(
                        text = stringResource(Res.string.extras_download_season_all_downloaded),
                        color = NotflixColors.Secondary,
                        fontSize = 14.sp,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(NotflixColors.Accent)
                            .clickable(role = Role.Button) { startBatch(referenceStream = null) }
                            .padding(vertical = 13.dp, horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(Res.string.extras_download_season_start, pendingEpisodes.size),
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    val epCode = firstEpisode?.let { ep ->
                        if (ep.season != null && ep.episode != null) {
                            stringResource(Res.string.notflix_episode_code, ep.season, ep.episode)
                        } else null
                    }.orEmpty()

                    Text(
                        text = stringResource(Res.string.extras_download_season_pick_group, epCode),
                        color = NotflixColors.Secondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 4.dp),
                    )

                    if (loadingSamples) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(vertical = 12.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = NotflixColors.Accent)
                            Text(
                                text = stringResource(Res.string.extras_download_season_loading_sources),
                                color = NotflixColors.Secondary,
                                fontSize = 13.sp,
                            )
                        }
                    } else if (sampleStreams.isEmpty()) {
                        Text(
                            text = stringResource(Res.string.notflix_download_no_files),
                            color = NotflixColors.Secondary,
                            fontSize = 13.sp,
                        )
                    } else {
                        if (availableAddons.size > 1) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                com.nuvio.app.core.ui.Chip(
                                    label = stringResource(Res.string.collections_tab_all),
                                    selected = selectedAddon == null,
                                    onClick = { selectedAddon = null },
                                )
                                availableAddons.forEach { addon ->
                                    com.nuvio.app.core.ui.Chip(
                                        label = addon,
                                        selected = selectedAddon == addon,
                                        onClick = { selectedAddon = if (selectedAddon == addon) null else addon },
                                    )
                                }
                            }
                        }
                        if (availableLanguages.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                com.nuvio.app.core.ui.Chip(
                                    label = stringResource(Res.string.collections_tab_all),
                                    selected = selectedLanguage == null,
                                    onClick = { selectedLanguage = null },
                                )
                                availableLanguages.forEach { lang ->
                                    com.nuvio.app.core.ui.Chip(
                                        label = lang.nativeName,
                                        selected = selectedLanguage == lang.code,
                                        onClick = { selectedLanguage = if (selectedLanguage == lang.code) null else lang.code },
                                    )
                                }
                            }
                        }
                        filteredSampleStreams.forEach { stream ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(NotflixColors.Card)
                                    .clickable(role = Role.Button) { startBatch(referenceStream = stream) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = stream.streamLabel.ifBlank { stream.addonName },
                                    color = NotflixColors.Text,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                stream.streamSubtitle?.takeIf { it.isNotBlank() }?.let { sub ->
                                    Text(
                                        text = sub,
                                        color = NotflixColors.Secondary,
                                        fontSize = 12.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    text = buildString {
                                        append(stream.addonName)
                                        stream.behaviorHints.bingeGroup?.takeIf { it.isNotBlank() }?.let { group ->
                                            append(" · ")
                                            append(group.take(28))
                                        }
                                    },
                                    color = NotflixColors.Secondary.copy(alpha = 0.8f),
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
