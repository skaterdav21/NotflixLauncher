/*
 * Nuvio One by zoga2o3-ops, samde and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicIntegrationsScreen.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import com.nuvio.tv.ui.components.pageBackground
import com.nuvio.tv.ui.util.tryRequestFocus

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioTheme
import androidx.tv.material3.Text
import com.nuvio.tv.core.util.knownText
import com.nuvio.tv.livetv.ui.plainError
import kotlinx.coroutines.launch

/** Last.fm, music sources, Navidrome and WebDAV in one place. */
@Composable
internal fun MusicIntegrationsScreen(
    onClose: () -> Unit,
    onOpenWebDav: () -> Unit,
    onOpenNavidrome: () -> Unit,
    onOpenEmby: () -> Unit,
    onOpenSources: () -> Unit
) {
    val context = LocalContext.current
    val lastFm by MusicScrobbler.config.collectAsState()
    val webDav by MusicWebDav.config.collectAsState()
    val navidrome by MusicNavidrome.config.collectAsState()
    val emby by MusicEmby.config.collectAsState()
    val addons by MusicAddonRegistry.configs.collectAsState()
    val closeFocus = remember { FocusRequester() }
    val lastFmLoginFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    var lastFmUsername by remember { mutableStateOf("") }
    var lastFmPassword by remember { mutableStateOf("") }
    var lastFmSigningIn by remember { mutableStateOf(false) }
    var lastFmMessage by remember { mutableStateOf<String?>(null) }
    var lastFmError by remember { mutableStateOf<String?>(null) }

    var phoneTarget by remember { mutableStateOf<MusicPhoneTarget?>(null) }

    LaunchedEffect(Unit) {
        MusicWebDav.init(context)
        MusicNavidrome.init(context)
        MusicEmby.init(context)
        MusicScrobbler.init(context)
        MusicAddonRegistry.init(context)
        withFrameNanos { }
        closeFocus.tryRequestFocus()
    }

    BackHandler(onBack = onClose)

    Box(Modifier.fillMaxSize().pageBackground(NuvioTheme.colors.Page)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 26.dp, vertical = 8.dp)) {
            MusicPageHeader(
                title = stringResource(R.string.music_integrations_title),
                subtitle = stringResource(R.string.music_integrations_subtitle),
                onBack = onClose,
                backFocus = closeFocus
            )

            Spacer(Modifier.height(14.dp))

            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                MusicServiceCard(
                    icon = Icons.Default.Album,
                    tint = MusicPalette.accent,
                    title = stringResource(R.string.music_integrations_navidrome),
                    subtitle = if (navidrome.configured) {
                        stringResource(R.string.music_integrations_connected_to, navidrome.url)
                    } else {
                        stringResource(R.string.music_integrations_navidrome_help)
                    }
                ) {
                    MusicButton(
                        icon = Icons.Default.Album,
                        label = if (navidrome.configured) stringResource(R.string.music_integrations_open_navidrome)
                        else stringResource(R.string.music_integrations_link_navidrome),
                        onClick = onOpenNavidrome
                    )
                }

                MusicServiceCard(
                    icon = Icons.Default.Album,
                    title = stringResource(R.string.music_emby_name),
                    subtitle = if (emby.configured) {
                        stringResource(R.string.music_mx_emby_connected, emby.server, if (emby.isJellyfin) "Jellyfin" else "Emby")
                    } else {
                        stringResource(R.string.music_mx_emby_card)
                    }
                ) {
                    MusicButton(
                        icon = Icons.Default.Album,
                        label = if (emby.configured) stringResource(R.string.music_mx_open) else stringResource(R.string.music_mx_connect),
                        onClick = onOpenEmby
                    )
                }

                MusicServiceCard(
                    icon = Icons.Default.Favorite,
                    tint = MusicPalette.error,
                    title = stringResource(R.string.music_integrations_lastfm),
                    subtitle = when {
                        lastFm.configured && lastFm.enabled -> context.getString(R.string.music_integrations_scrobbling_as, lastFm.username)
                        lastFm.configured -> context.getString(R.string.music_integrations_signed_in_off, lastFm.username)
                        !lastFm.available -> stringResource(R.string.music_integrations_lastfm_unavailable)
                        else -> stringResource(R.string.music_integrations_lastfm_help)
                    }
                ) {
                    if (lastFm.configured) {
                        Text(
                            text = stringResource(R.string.music_integrations_signed_in_as, lastFm.username),
                            color = MusicPalette.textSecondary,
                            fontSize = MusicType.Small
                        )
                        Spacer(Modifier.height(12.dp))
                        MusicActions {
                            MusicButton(
                                icon = Icons.Default.Favorite,
                                label = if (lastFm.enabled) stringResource(R.string.music_integrations_turn_scrobbling_off)
                                else stringResource(R.string.music_integrations_turn_scrobbling_on),
                                onClick = {
                                    MusicScrobbler.setEnabled(context, !lastFm.enabled)
                                    lastFmMessage = if (lastFm.enabled) {
                                        context.getString(R.string.music_integrations_scrobbling_paused)
                                    } else {
                                        context.getString(R.string.music_integrations_scrobbling_on)
                                    }
                                }
                            )
                            MusicButton(
                                icon = Icons.Default.Favorite,
                                label = stringResource(R.string.music_account_sign_out),
                                onClick = {
                                    MusicScrobbler.logout(context)
                                    lastFmUsername = ""
                                    lastFmPassword = ""
                                    lastFmMessage = context.getString(R.string.music_integrations_signed_out)
                                    lastFmError = null
                                }
                            )
                        }
                    } else {
                        MusicPair(
                            first = { width ->
                                MusicTextField(
                                    label = stringResource(R.string.music_integrations_username),
                                    value = lastFmUsername,
                                    placeholder = stringResource(R.string.music_integrations_lastfm_username),
                                    onValueChange = { lastFmUsername = it },
                                    modifier = width
                                )
                            },
                            second = { width ->
                                MusicTextField(
                                    label = stringResource(R.string.music_integrations_password),
                                    value = lastFmPassword,
                                    placeholder = stringResource(R.string.music_integrations_lastfm_password),
                                    onValueChange = { lastFmPassword = it },
                                    password = true,
                                    modifier = width,
                                    downFocus = lastFmLoginFocus
                                )
                            }
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.music_integrations_lastfm_privacy),
                            color = MusicPalette.textMuted,
                            fontSize = MusicType.Tiny,
                            lineHeight = MusicType.SmallLine
                        )
                        Spacer(Modifier.height(12.dp))
                        MusicActions {
                            MusicButton(
                                icon = Icons.Default.Favorite,
                                label = if (lastFmSigningIn) stringResource(R.string.auth_email_signing_in)
                                else stringResource(R.string.music_integrations_log_in),
                                modifier = Modifier.focusRequester(lastFmLoginFocus),
                                enabled = !lastFmSigningIn && lastFm.available,
                                onClick = {
                                    if (!lastFmSigningIn) {
                                        lastFmSigningIn = true
                                        lastFmError = null
                                        lastFmMessage = null
                                        scope.launch {
                                            MusicScrobbler.login(context, lastFmUsername, lastFmPassword)
                                                .fold(
                                                    onSuccess = { account ->
                                                        lastFmPassword = ""
                                                        lastFmMessage = context.getString(R.string.music_integrations_signed_in_scrobbling, account)
                                                        lastFmSigningIn = false
                                                    },
                                                    onFailure = { error ->
                                                        lastFmError = plainError(context, error, context.getString(R.string.music_integrations_lastfm_rejected))
                                                        lastFmSigningIn = false
                                                    }
                                                )
                                        }
                                    }
                                }
                            )
                            MusicButton(
                                icon = Icons.Default.QrCode2,
                                label = stringResource(R.string.music_link_with_phone),
                                onClick = { phoneTarget = MusicPhoneTarget.LASTFM }
                            )
                        }
                    }
                    lastFmMessage?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(text = knownText(it), color = MusicPalette.accent, fontSize = MusicType.Small)
                    }
                    lastFmError?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(text = knownText(it), color = MusicPalette.error, fontSize = MusicType.Small)
                    }
                }

                MusicListenBrainzCard(onLinkWithPhone = { phoneTarget = MusicPhoneTarget.LISTENBRAINZ })

                MusicServiceCard(
                    icon = Icons.Default.Cloud,
                    tint = MusicPalette.accent,
                    title = stringResource(R.string.music_integrations_sources),
                    subtitle = when {
                        addons.isEmpty() -> stringResource(R.string.music_integrations_addons_help)
                        addons.count { it.enabled } == 0 -> context.getString(R.string.music_integrations_addons_off, addons.size)
                        else -> context.getString(R.string.music_integrations_addons_connected, addons.count { it.enabled })
                    }
                ) {
                    MusicButton(
                        icon = Icons.Default.Cloud,
                        label = if (addons.isEmpty()) stringResource(R.string.music_integrations_add_source)
                        else stringResource(R.string.music_integrations_manage_sources),
                        onClick = onOpenSources
                    )
                }

                MusicGeminiCard()

                MusicSpotifyCard(onLinkWithPhone = { phoneTarget = MusicPhoneTarget.SPOTIFY })

                MusicServiceCard(
                    icon = Icons.Default.Cloud,
                    tint = MusicPalette.accent,
                    title = stringResource(R.string.music_integrations_webdav),
                    subtitle = if (webDav.configured) {
                        stringResource(R.string.music_integrations_connected_to, webDav.url)
                    } else {
                        stringResource(R.string.music_integrations_webdav_help)
                    }
                ) {
                    MusicButton(
                        icon = Icons.Default.Cloud,
                        label = if (webDav.configured) stringResource(R.string.music_integrations_open_webdav)
                        else stringResource(R.string.music_integrations_setup_webdav),
                        onClick = onOpenWebDav
                    )
                }
            }
        }
        phoneTarget?.let { MusicPhoneLinkPanel(target = it, onClose = { phoneTarget = null }) }
    }
}

