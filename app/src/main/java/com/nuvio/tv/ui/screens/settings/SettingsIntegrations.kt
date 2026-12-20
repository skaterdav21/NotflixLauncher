@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import androidx.compose.material.icons.filled.VpnKey
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import com.nuvio.tv.R

internal enum class IntegrationSettingsSection {
    Hub,
    Debrid,
    Usenet,
    Tmdb,
    MdbList,
    AnimeSkip,
    Notflix
}

@Composable
internal fun IntegrationSettingsContent(
    selectedSection: IntegrationSettingsSection,
    onSelectSection: (IntegrationSettingsSection) -> Unit,
    hubReturnSection: IntegrationSettingsSection,
    initialFocusRequester: FocusRequester?,
    hubFocusRequester: FocusRequester,
    debridFocusRequester: FocusRequester,
    usenetFocusRequester: FocusRequester,
    tmdbFocusRequester: FocusRequester,
    mdbListFocusRequester: FocusRequester,
    animeSkipFocusRequester: FocusRequester,
    notflixFocusRequester: FocusRequester,
    autoFocusEnabled: Boolean
) {
    BackHandler(enabled = selectedSection != IntegrationSettingsSection.Hub) {
        onSelectSection(IntegrationSettingsSection.Hub)
    }
    val hubEntryFocusRequester = when (hubReturnSection) {
        IntegrationSettingsSection.Hub ->
            initialFocusRequester ?: hubFocusRequester
        IntegrationSettingsSection.Debrid -> debridFocusRequester
        IntegrationSettingsSection.Usenet -> usenetFocusRequester
        IntegrationSettingsSection.Tmdb -> tmdbFocusRequester
        IntegrationSettingsSection.MdbList -> mdbListFocusRequester
        IntegrationSettingsSection.AnimeSkip -> animeSkipFocusRequester
        IntegrationSettingsSection.Notflix -> notflixFocusRequester
    }
    val hubEntryTargetSection = hubReturnSection.takeIf {
        it != IntegrationSettingsSection.Hub
    } ?: IntegrationSettingsSection.Debrid

    LaunchedEffect(selectedSection, autoFocusEnabled) {
        if (!autoFocusEnabled) return@LaunchedEffect
        val requester = when (selectedSection) {
            IntegrationSettingsSection.Hub -> hubEntryFocusRequester
            IntegrationSettingsSection.Debrid -> debridFocusRequester
            IntegrationSettingsSection.Usenet -> usenetFocusRequester
            IntegrationSettingsSection.Tmdb -> tmdbFocusRequester
            IntegrationSettingsSection.MdbList -> mdbListFocusRequester
            IntegrationSettingsSection.AnimeSkip -> animeSkipFocusRequester
            IntegrationSettingsSection.Notflix -> notflixFocusRequester
        }
        runCatching { requester.requestFocus() }
    }

    when (selectedSection) {
        IntegrationSettingsSection.Hub -> {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                SettingsDetailHeader(
                    title = stringResource(R.string.settings_integrations_section),
                    subtitle = stringResource(R.string.settings_integrations_section_subtitle)
                )

                SettingsGroupCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    val integrationHubState = rememberLazyListState()
                    Box(modifier = Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = integrationHubState,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            item(key = "integration_hub_debrid") {
                                SettingsActionRow(
                                    title = stringResource(R.string.debrid_title),
                                    subtitle = stringResource(R.string.settings_debrid_subtitle),
                                    leadingIcon = Icons.Default.CloudDownload,
                                    onClick = { onSelectSection(IntegrationSettingsSection.Debrid) },
                                    modifier = if (hubEntryTargetSection == IntegrationSettingsSection.Debrid) {
                                        Modifier.focusRequester(hubEntryFocusRequester)
                                    } else {
                                        Modifier
                                    }
                                )
                            }
                            item(key = "integration_hub_usenet") {
                                SettingsActionRow(
                                    title = stringResource(R.string.usenet_title),
                                    subtitle = stringResource(R.string.settings_usenet_subtitle),
                                    leadingIcon = Icons.Default.Dns,
                                    onClick = { onSelectSection(IntegrationSettingsSection.Usenet) },
                                    modifier = if (hubEntryTargetSection == IntegrationSettingsSection.Usenet) {
                                        Modifier.focusRequester(hubEntryFocusRequester)
                                    } else {
                                        Modifier
                                    }
                                )
                            }
                            item(key = "integration_hub_tmdb") {
                                SettingsActionRow(
                                    title = "TMDB",
                                    subtitle = stringResource(R.string.settings_tmdb_subtitle),
                                    leadingRawIconRes = R.raw.mdblist_tmdb,
                                    onClick = { onSelectSection(IntegrationSettingsSection.Tmdb) },
                                    modifier = if (hubEntryTargetSection == IntegrationSettingsSection.Tmdb) {
                                        Modifier.focusRequester(hubEntryFocusRequester)
                                    } else {
                                        Modifier
                                    }
                                )
                            }
                            item(key = "integration_hub_mdblist") {
                                SettingsActionRow(
                                    title = stringResource(R.string.mdblist_title),
                                    subtitle = stringResource(R.string.settings_mdblist_subtitle),
                                    leadingRawIconRes = R.raw.mdblist_logo,
                                    onClick = { onSelectSection(IntegrationSettingsSection.MdbList) },
                                    modifier = if (hubEntryTargetSection == IntegrationSettingsSection.MdbList) {
                                        Modifier.focusRequester(hubEntryFocusRequester)
                                    } else {
                                        Modifier
                                    }
                                )
                            }
                            item(key = "integration_hub_animeskip") {
                                SettingsActionRow(
                                    title = "Anime-Skip",
                                    subtitle = stringResource(R.string.settings_animeskip_subtitle),
                                    leadingIcon = Icons.Default.FastForward,
                                    onClick = { onSelectSection(IntegrationSettingsSection.AnimeSkip) },
                                    modifier = if (hubEntryTargetSection == IntegrationSettingsSection.AnimeSkip) {
                                        Modifier.focusRequester(hubEntryFocusRequester)
                                    } else {
                                        Modifier
                                    }
                                )
                            }
                            item(key = "integration_hub_notflix") {
                                SettingsActionRow(
                                    title = stringResource(R.string.notflix_provider_title),
                                    subtitle = stringResource(R.string.notflix_provider_subtitle),
                                    leadingIcon = Icons.Default.VpnKey,
                                    onClick = { onSelectSection(IntegrationSettingsSection.Notflix) }
                                )
                            }
                        }
                        SettingsVerticalScrollIndicators(state = integrationHubState)
                    }
                }
            }
        }

        IntegrationSettingsSection.Debrid -> {
            DebridSettingsContent(
                initialFocusRequester = debridFocusRequester
            )
        }

        IntegrationSettingsSection.Usenet -> {
            UsenetSettingsContent(initialFocusRequester = usenetFocusRequester)
        }

        IntegrationSettingsSection.Tmdb -> {
            TmdbSettingsContent(
                initialFocusRequester = tmdbFocusRequester
            )
        }

        IntegrationSettingsSection.MdbList -> {
            MDBListSettingsContent(
                initialFocusRequester = mdbListFocusRequester
            )
        }

        IntegrationSettingsSection.AnimeSkip -> {
            AnimeSkipSettingsContent(
                initialFocusRequester = animeSkipFocusRequester
            )
        }

        IntegrationSettingsSection.Notflix -> {
            NotflixProviderSettingsContent(
                initialFocusRequester = notflixFocusRequester
            )
        }
    }
}
