package com.nuvio.tv.ui.screens.account

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.R
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Settings > Account row for the account server (issue #101). NuvioTV keeps this menu behind a small
 * button on the sign-in screen only, which signed-in users never see. The row opens the same menu and
 * dialogs: connect to a self-hosted server, change it, or go back to the official one.
 */
@Composable
internal fun AccountServerEntry() {
    if (!BuildConfig.FEATURE_CUSTOM_SERVER_CONNECTIONS_ENABLED) return
    val viewModel: ServerConnectionViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsState()
    val server = uiState.activeServer
    val current = if (server.isCustom) {
        serverDisplayHost(server.backendUrl)
    } else {
        stringResource(R.string.account_server_official)
    }
    ServerOptionsMenuHost(viewModel = viewModel, trigger = { open ->
        SettingsActionButton(
            icon = Icons.Default.Dns,
            title = stringResource(R.string.account_server_title),
            subtitle = stringResource(R.string.account_server_subtitle, current),
            onClick = open
        )
    })
}

/** The host to show for a server address, with the port only when it isn't the default one. */
internal fun serverDisplayHost(backendUrl: String): String =
    backendUrl.toHttpUrlOrNull()?.let { url ->
        if (url.port == okhttp3.HttpUrl.defaultPort(url.scheme)) url.host else "${url.host}:${url.port}"
    } ?: backendUrl
