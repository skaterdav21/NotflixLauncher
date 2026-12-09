package com.notflix.mobile.downloads

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notflix.mobile.appearance.NotflixColors
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.DirectDebridPlayableResult
import com.nuvio.app.features.debrid.DirectDebridPlaybackResolver
import com.nuvio.app.features.debrid.toastMessage
import com.nuvio.app.features.downloads.DownloadEnqueueResult
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.downloads.formatBytes
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamLaunch
import com.nuvio.app.features.streams.StreamsRepository
import com.nuvio.app.navigation.DownloadsRoute
import com.nuvio.app.navigation.NuvioNavigator
import com.nuvio.app.navigation.StreamRoute
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_settings_root_downloads_title
import nuvio.composeapp.generated.resources.collections_tab_all
import nuvio.composeapp.generated.resources.downloads_enqueue_unsupported_format
import nuvio.composeapp.generated.resources.notflix_detail_download
import nuvio.composeapp.generated.resources.notflix_download_no_files
import nuvio.composeapp.generated.resources.notflix_download_wifi_only
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun NotflixDownloadSources(
    route: StreamRoute,
    launch: StreamLaunch,
    navController: NuvioNavigator,
    onBack: () -> Unit,
) {
    val requestToken = StreamsRepository.requestToken(
        launch.type, launch.videoId, launch.seasonNumber, launch.episodeNumber, manualSelection = true,
    )
    val state by StreamsRepository.uiState.collectAsStateWithLifecycle()
    val settings by DebridSettingsRepository.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var wifiOnly by rememberSaveable(route.launchId) { mutableStateOf(false) }
    var selecting by remember(route.launchId) { mutableStateOf(false) }
    val downloadsTitle = stringResource(Res.string.compose_settings_root_downloads_title)
    val unsupportedMessage = stringResource(Res.string.downloads_enqueue_unsupported_format)

    fun isCurrent(): Boolean =
        navController.currentRoute == route && ProfileRepository.activeProfileId == launch.profileId

    fun openDownloads() {
        navController.navigate(DownloadsRoute(downloadsTitle)) {
            popUpTo<StreamRoute> { inclusive = true }
        }
    }

    ScreenActivityEffect(route.launchId) { active ->
        if (active && isCurrent()) {
            if (DownloadsRepository.hasAvailableDownload(
                launch.parentMetaId ?: launch.videoId, launch.seasonNumber, launch.episodeNumber,
            )) {
                openDownloads()
            } else {
                StreamsRepository.load(
                    launch.type, launch.videoId, launch.parentMetaId,
                    launch.seasonNumber, launch.episodeNumber, manualSelection = true,
                )
            }
        }
    }

    val loading = state.requestToken != requestToken || state.isAnyLoading
    val allCandidates = remember(state.groups, state.requestToken, settings) {
        if (state.requestToken != requestToken) emptyList() else {
            state.groups.flatMap { it.streams }.filter { stream ->
                stream.isNotflixDownloadFile() ||
                    (stream.isConfirmedCachedDownload(settings.activeResolverProviderId) &&
                        DirectDebridPlaybackResolver.shouldResolveToPlayableStream(stream))
            }.distinct()
        }
    }
    val preferredLanguage = remember {
        com.notflix.mobile.streams.NotflixStreamPriorityRepository.rules()
            .firstNotNullOfOrNull { it.audioLanguage }
            ?: com.nuvio.app.features.player.PlayerSettingsRepository.uiState.value.preferredAudioLanguage
                .takeIf { it.isNotBlank() && !it.equals("auto", ignoreCase = true) }
    }
    val availableLanguages = remember(allCandidates) {
        val codes = linkedSetOf<String>()
        allCandidates.forEach { stream ->
            val cls = com.notflix.mobile.streams.NotflixStreamPriority.classifyPriorityAudio(stream)
            codes += cls.languages
            if (cls.englishFallback) codes += "en"
        }
        com.notflix.mobile.streams.AUDIO_LANGUAGES.filter { it.code in codes }
    }
    var selectedLanguage by rememberSaveable(route.launchId) { mutableStateOf<String?>(null) }
    var userPickedLanguage by rememberSaveable(route.launchId) { mutableStateOf(false) }
    if (!userPickedLanguage && selectedLanguage == null && preferredLanguage != null &&
        availableLanguages.any { it.code.equals(preferredLanguage, ignoreCase = true) }
    ) {
        selectedLanguage = availableLanguages.first { it.code.equals(preferredLanguage, ignoreCase = true) }.code
    }
    val candidates = remember(allCandidates, selectedLanguage) {
        val code = selectedLanguage ?: return@remember allCandidates
        allCandidates.filter { com.notflix.mobile.streams.NotflixStreamPriority.matchesAudioLanguages(it, setOf(code)) }
    }

    fun download(stream: StreamItem) {
        if (selecting || !isCurrent() || StreamsRepository.uiState.value.requestToken != requestToken) return
        selecting = true
        val allowMobileData = !wifiOnly
        scope.launch {
            try {
                val file = if (stream.isNotflixDownloadFile()) stream else {
                    val providerId = DebridSettingsRepository.snapshot().activeResolverProviderId
                    if (!stream.isConfirmedCachedDownload(providerId)) {
                        NuvioToastController.show(unsupportedMessage)
                        return@launch
                    }
                    when (val result = DirectDebridPlaybackResolver.resolveToPlayableStream(
                        stream, launch.seasonNumber, launch.episodeNumber,
                    )) {
                        is DirectDebridPlayableResult.Success -> result.stream
                        else -> {
                            if (isCurrent()) NuvioToastController.show(result.toastMessage() ?: unsupportedMessage)
                            return@launch
                        }
                    }
                }
                if (!isCurrent() || StreamsRepository.uiState.value.requestToken != requestToken) return@launch
                if (!file.isNotflixDownloadFile()) {
                    NuvioToastController.show(unsupportedMessage)
                    return@launch
                }
                val result = DownloadsRepository.enqueueFromStream(
                    contentType = launch.type,
                    videoId = launch.videoId,
                    parentMetaId = launch.parentMetaId ?: launch.videoId,
                    parentMetaType = launch.parentMetaType ?: launch.type,
                    title = launch.title,
                    logo = launch.logo,
                    poster = launch.poster,
                    background = launch.background,
                    seasonNumber = launch.seasonNumber,
                    episodeNumber = launch.episodeNumber,
                    episodeTitle = launch.episodeTitle,
                    episodeThumbnail = launch.episodeThumbnail,
                    stream = file,
                    allowMobileData = allowMobileData,
                )
                when (result) {
                    DownloadEnqueueResult.Started, DownloadEnqueueResult.Replaced, DownloadEnqueueResult.AlreadyAvailable ->
                        openDownloads()
                    else -> NuvioToastController.show(result.toastMessage())
                }
            } finally {
                selecting = false
            }
        }
    }

    NuvioScreen {
        stickyHeader {
            NuvioScreenHeader(title = stringResource(Res.string.notflix_detail_download), onBack = onBack)
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text(launch.title, color = NotflixColors.Text, style = MaterialTheme.typography.titleMedium)
                launch.episodeTitle?.takeIf { it.isNotBlank() }?.let { Text(it, color = NotflixColors.Secondary) }
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .toggleable(wifiOnly, enabled = !selecting, role = Role.Switch, onValueChange = { wifiOnly = it })
                        .testTag("notflix-download-wifi-only"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(stringResource(Res.string.notflix_download_wifi_only), Modifier.weight(1f), color = NotflixColors.Text)
                    Switch(
                        checked = wifiOnly,
                        onCheckedChange = null,
                        enabled = !selecting,
                    )
                }
                if (availableLanguages.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(top = 8.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        com.nuvio.app.core.ui.Chip(
                            label = stringResource(Res.string.collections_tab_all),
                            selected = selectedLanguage == null,
                            onClick = {
                                userPickedLanguage = true
                                selectedLanguage = null
                            },
                        )
                        availableLanguages.forEach { lang ->
                            com.nuvio.app.core.ui.Chip(
                                label = lang.nativeName,
                                selected = selectedLanguage == lang.code,
                                onClick = {
                                    userPickedLanguage = true
                                    selectedLanguage = lang.code
                                },
                            )
                        }
                    }
                }
            }
        }
        items(candidates) { stream ->
            Column(
                Modifier.fillMaxWidth()
                    .clickable(enabled = !selecting, role = Role.Button) { download(stream) }
                    .testTag("notflix-download-source")
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text(stream.streamLabel, color = NotflixColors.Text, style = MaterialTheme.typography.titleSmall)
                stream.streamSubtitle?.takeIf { it.isNotBlank() }?.let { Text(it, color = NotflixColors.Secondary) }
                val size = stream.debridCacheStatus?.cachedSize ?: stream.behaviorHints.videoSize
                Text(
                    listOfNotNull(stream.addonName, size?.takeIf { it > 0 }?.let(::formatBytes)).joinToString(" · "),
                    color = NotflixColors.Secondary,
                )
            }
            HorizontalDivider()
        }
        if (loading || selecting) {
            item { CircularProgressIndicator(Modifier.padding(16.dp)) }
        } else if (candidates.isEmpty()) {
            item {
                Text(stringResource(Res.string.notflix_download_no_files), Modifier.padding(16.dp), color = NotflixColors.Text)
            }
        }
    }
}
