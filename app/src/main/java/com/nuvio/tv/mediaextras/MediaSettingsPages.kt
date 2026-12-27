package com.nuvio.tv.mediaextras

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.music.MusicRuntime
import com.nuvio.tv.ui.screens.settings.SettingsActionRow
import com.nuvio.tv.ui.screens.settings.SettingsDetailHeader
import com.nuvio.tv.ui.screens.settings.SettingsGroupCard
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * Settings › Music: every option the Music page's own gear button shows (same saved values), in Nuvio's settings look.
 */
@Composable
fun MusicSettingsCategoryContent(initialFocusRequester: FocusRequester? = null) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
    ) {
        SettingsDetailHeader(
            title = stringResource(R.string.media_music_enabled),
            subtitle = stringResource(R.string.media_music_hint)
        )
        val access = LocalMediaAccess.current
        // The first row takes the highlight; Integrations is there once the profile's session has arrived.
        val session = access?.music
        val initialFocus = if (initialFocusRequester != null) Modifier.focusRequester(initialFocusRequester) else Modifier
        if (session != null) {
            // Last.fm, music sources and your own server, like the Music page's ⚙. They open on the Music page.
            SettingsGroupCard {
                SettingsActionRow(
                    title = stringResource(R.string.music_integrations_title),
                    subtitle = stringResource(R.string.music_integrations_subtitle),
                    modifier = initialFocus,
                    onClick = {
                        com.nuvio.tv.music.MusicLaunch.openIntegrations()
                        access?.openMusic?.invoke()
                    }
                )
            }
        }
        // Opening Settings must not start the Music account, player or library.
        if (session != null) {
            val open by MusicRuntime.open.collectAsStateWithLifecycle()
            val online = open?.takeIf { it.profile == session.profile }
            key(session) {
                com.nuvio.tv.music.MusicSettingsBody(
                    profile = session.profile,
                    runtime = online,
                    choice = { title, detail, options, selected, onSelect ->
                        SettingsActionRow(
                            title = title,
                            subtitle = detail,
                            value = options.getOrElse(selected) { "" },
                            onClick = { if (options.isNotEmpty()) onSelect((selected + 1) % options.size) }
                        )
                    },
                    action = { title, detail, value, modifier, onClick ->
                        SettingsActionRow(title = title, subtitle = detail, value = value, onClick = onClick, modifier = modifier)
                    },
                    group = { title, content -> SettingsGroupCard(title = title, content = content) },
                )
            }
            // Where downloaded songs are saved: Settings › Playback › Downloads.
        }
    }
}
