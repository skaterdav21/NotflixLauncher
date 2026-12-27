package com.nuvio.tv.music

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ui.plainError
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.launch

/** Integrations' ListenBrainz card: a user token, and a server of your own if you have one. */
@Composable
internal fun MusicListenBrainzCard(onLinkWithPhone: () -> Unit) {
    val context = LocalContext.current
    val config by MusicListenBrainz.config.collectAsState()
    val scope = rememberCoroutineScope()
    val linkFocus = remember { FocusRequester() }
    var token by remember { mutableStateOf("") }
    var server by remember { mutableStateOf("") }
    var linking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { MusicListenBrainz.init(context) }

    MusicServiceCard(
        icon = Icons.Default.GraphicEq,
        title = stringResource(R.string.music_listenbrainz),
        subtitle = when {
            config.sends -> stringResource(R.string.music_integrations_scrobbling_as, config.username)
            config.configured -> stringResource(R.string.music_integrations_signed_in_off, config.username)
            else -> stringResource(R.string.music_listenbrainz_help)
        }
    ) {
        if (config.configured) MusicActions {
            MusicButton(
                stringResource(if (config.enabled) R.string.music_integrations_turn_scrobbling_off else R.string.music_integrations_turn_scrobbling_on),
                { MusicListenBrainz.setEnabled(!config.enabled) }
            )
            MusicButton(stringResource(R.string.music_p2_disconnect), { MusicListenBrainz.unlink() })
        } else {
            MusicPair(
                first = { width ->
                    MusicTextField(
                        label = stringResource(R.string.music_listenbrainz_token), value = token,
                        placeholder = stringResource(R.string.music_listenbrainz_token_hint), onValueChange = { token = it },
                        modifier = width, password = true, downFocus = linkFocus
                    )
                },
                second = { width ->
                    MusicTextField(
                        label = stringResource(R.string.music_listenbrainz_server), value = server,
                        placeholder = stringResource(R.string.music_optional), onValueChange = { server = it },
                        modifier = width, downFocus = linkFocus
                    )
                }
            )
            CardLine(stringResource(R.string.music_listenbrainz_server_help), MusicPalette.textMuted)
            Spacer(Modifier.height(NuvioTheme.spacing.md))
            MusicActions {
                MusicButton(
                    stringResource(if (linking) R.string.auth_email_signing_in else R.string.music_mx_connect),
                    {
                        if (!linking) {
                            linking = true
                            error = null
                            scope.launch {
                                MusicListenBrainz.link(context, server, token).fold(
                                    onSuccess = { token = "" },
                                    onFailure = { error = plainError(context, it, context.getString(R.string.music_listenbrainz_rejected)) }
                                )
                                linking = false
                            }
                        }
                    },
                    modifier = Modifier.focusRequester(linkFocus)
                )
                MusicButton(stringResource(R.string.music_link_with_phone), onLinkWithPhone, icon = Icons.Default.QrCode2)
            }
        }
        CardLine(error, MusicPalette.error)
    }
}
