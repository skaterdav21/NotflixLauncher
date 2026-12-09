@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.qr.QrCodeGenerator
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.anilist.AniListAccount
import com.nuvio.tv.data.anilist.AniListAuthError
import com.nuvio.tv.data.anilist.AniListAuthState
import com.nuvio.tv.data.anilist.AniListConfig
import com.nuvio.tv.data.wetrakr.WeTrakrAccount
import com.nuvio.tv.data.wetrakr.WeTrakrAuthError
import com.nuvio.tv.data.wetrakr.WeTrakrAuthState
import com.nuvio.tv.livetv.crash.PhoneInputServer
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ExtraTrackersUiState(
    val weTrakr: WeTrakrAuthState = WeTrakrAuthState(),
    val aniList: AniListAuthState = AniListAuthState(),
    val aniListEntryUrl: String? = null,
    val aniListEntryError: Boolean = false
) {
    val weTrakrConnected: Boolean get() = weTrakr.isAuthenticated
    val aniListConnected: Boolean get() = aniList.isAuthenticated
}

/** WeTrakr and AniList sign-in for the active profile. */
@HiltViewModel
class ExtraTrackersViewModel @Inject constructor(
    private val weTrakrAccount: WeTrakrAccount,
    private val aniListAccount: AniListAccount,
    private val profiles: ProfileManager,
    @ApplicationContext private val context: Context
) : ViewModel() {
    private val aniListEntry = MutableStateFlow<PhoneInputServer.Handle?>(null)
    private val aniListEntryError = MutableStateFlow(false)

    val uiState: StateFlow<ExtraTrackersUiState> = combine(
        weTrakrAccount.state,
        aniListAccount.state,
        aniListEntry,
        aniListEntryError,
        profiles.activeProfileId
    ) { weTrakr, aniList, entry, entryError, profileId ->
        ExtraTrackersUiState(
            weTrakr = weTrakr.takeIf { it.scope.profileId == profileId } ?: WeTrakrAuthState(),
            aniList = aniList.takeIf { it.scope.profileId == profileId } ?: AniListAuthState(),
            aniListEntryUrl = entry?.url,
            aniListEntryError = entryError
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ExtraTrackersUiState())

    fun onWeTrakrOpened() = weTrakrAccount.resumePolling()

    fun onWeTrakrConnect() {
        viewModelScope.launch { weTrakrAccount.connect() }
    }

    fun onWeTrakrCancel() = weTrakrAccount.cancelAuthorization()

    fun onWeTrakrDisconnect() = weTrakrAccount.disconnect()

    fun onWeTrakrSync() = weTrakrAccount.syncNow()

    fun onAniListConnect() {
        stopAniListEntry()
        if (!aniListAccount.isConfigured) return
        val handle = PhoneInputServer.start(
            title = context.getString(R.string.anilist_phone_input_title),
            prompt = context.getString(R.string.anilist_phone_input_prompt),
            placeholder = context.getString(R.string.anilist_phone_input_placeholder)
        ) { value ->
            viewModelScope.launch {
                val connected = aniListAccount.connect(value)
                if (connected) stopAniListEntry()
            }
        }
        aniListEntryError.value = handle == null
        aniListEntry.value = handle
    }

    fun onAniListCancel() = stopAniListEntry()

    fun onAniListDisconnect() {
        stopAniListEntry()
        aniListAccount.disconnect()
    }

    fun onAniListSync() = aniListAccount.syncNow()

    private fun stopAniListEntry() {
        aniListEntry.update { handle ->
            handle?.stop()
            null
        }
        aniListEntryError.value = false
    }

    override fun onCleared() {
        stopAniListEntry()
        super.onCleared()
    }
}

@Composable
private fun weTrakrErrorText(error: WeTrakrAuthError?): String? = when (error) {
    null -> null
    WeTrakrAuthError.REQUEST_FAILED -> stringResource(R.string.wetrakr_error_request_failed)
    WeTrakrAuthError.RATE_LIMITED -> stringResource(R.string.wetrakr_error_rate_limited)
    WeTrakrAuthError.APP_SUSPENDED -> stringResource(R.string.wetrakr_error_suspended)
    WeTrakrAuthError.ACCESS_DENIED -> stringResource(R.string.wetrakr_error_denied)
    WeTrakrAuthError.CODE_EXPIRED -> stringResource(R.string.wetrakr_error_expired)
    WeTrakrAuthError.AUTHORIZATION_REVOKED -> stringResource(R.string.wetrakr_error_revoked)
}

@Composable
private fun aniListErrorText(error: AniListAuthError?): String? = when (error) {
    null -> null
    AniListAuthError.MISSING_CLIENT_ID -> stringResource(R.string.anilist_not_configured)
    AniListAuthError.INVALID_TOKEN -> stringResource(R.string.anilist_error_invalid_token)
    AniListAuthError.AUTHORIZATION_EXPIRED -> stringResource(R.string.anilist_error_expired)
    AniListAuthError.AUTHORIZATION_REVOKED -> stringResource(R.string.anilist_error_revoked)
}

@Composable
internal fun weTrakrConnectionPresentation(state: ExtraTrackersUiState): TrackingConnectionPresentation {
    val auth = state.weTrakr
    return when {
        auth.isAuthenticated -> TrackingConnectionPresentation(
            stringResource(R.string.wetrakr_connected_as, auth.user?.username ?: stringResource(R.string.tracker_account_fallback)),
            stringResource(R.string.tracking_status_connected), NuvioTheme.colors.Success
        )
        auth.isBusy && !auth.awaitingApproval -> TrackingConnectionPresentation(
            stringResource(R.string.tracking_connecting_provider, stringResource(R.string.wetrakr_name)),
            stringResource(R.string.tracking_status_connecting), NuvioTheme.colors.Info
        )
        auth.awaitingApproval -> TrackingConnectionPresentation(
            stringResource(R.string.tracking_finish_connection),
            stringResource(R.string.tracking_status_waiting), NuvioTheme.colors.Warning
        )
        else -> TrackingConnectionPresentation(
            weTrakrErrorText(auth.error) ?: stringResource(R.string.wetrakr_tracking_description),
            stringResource(R.string.tracking_status_disconnected), NuvioTheme.colors.TextSecondary
        )
    }
}

@Composable
internal fun aniListConnectionPresentation(state: ExtraTrackersUiState): TrackingConnectionPresentation {
    val auth = state.aniList
    return when {
        auth.isAuthenticated -> TrackingConnectionPresentation(
            stringResource(R.string.anilist_connected_as, auth.viewer?.name ?: stringResource(R.string.tracker_account_fallback)),
            stringResource(R.string.tracking_status_connected), NuvioTheme.colors.Success
        )
        auth.isBusy -> TrackingConnectionPresentation(
            stringResource(R.string.tracking_connecting_provider, stringResource(R.string.anilist_name)),
            stringResource(R.string.tracking_status_connecting), NuvioTheme.colors.Info
        )
        state.aniListEntryUrl != null -> TrackingConnectionPresentation(
            stringResource(R.string.tracking_finish_connection),
            stringResource(R.string.tracking_status_waiting), NuvioTheme.colors.Warning
        )
        else -> TrackingConnectionPresentation(
            aniListErrorText(auth.error)
                ?: if (AniListConfig.isConfigured) stringResource(R.string.anilist_tracking_description)
                else stringResource(R.string.anilist_not_configured),
            stringResource(R.string.tracking_status_disconnected), NuvioTheme.colors.TextSecondary
        )
    }
}

@Composable
private fun TrackerQr(url: String) {
    val qr = remember(url) { runCatching { QrCodeGenerator.generate(url, 420, margin = 1) }.getOrNull() }
    if (qr != null) {
        Image(
            bitmap = qr.asImageBitmap(),
            contentDescription = null,
            modifier = Modifier.size(200.dp)
        )
    }
}

@Composable
private fun TrackerText(text: String, secondary: Boolean = false, error: Boolean = false) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = when {
            error -> NuvioTheme.colors.Warning
            secondary -> NuvioTheme.colors.TextSecondary
            else -> NuvioTheme.colors.TextPrimary
        },
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
internal fun WeTrakrAccountDialog(
    state: ExtraTrackersUiState,
    onConnect: () -> Unit,
    onSync: () -> Unit,
    onDisconnect: () -> Unit,
    onDismiss: () -> Unit
) {
    val auth = state.weTrakr
    NuvioDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.wetrakr_name),
        subtitle = if (auth.isAuthenticated) {
            stringResource(R.string.wetrakr_connected_as, auth.user?.username ?: stringResource(R.string.tracker_account_fallback))
        } else {
            stringResource(R.string.wetrakr_tracking_description)
        },
        width = 640.dp,
        titleTextAlign = TextAlign.Center,
        suppressFirstKeyUp = false
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(R.drawable.wetrakr_logo),
                contentDescription = stringResource(R.string.wetrakr_name),
                modifier = Modifier.size(64.dp)
            )
            if (!auth.isAuthenticated && auth.awaitingApproval && auth.userCode != null) {
                TrackerText(stringResource(R.string.wetrakr_awaiting_instruction), secondary = true)
                (auth.verificationUrl)?.let { url ->
                    TrackerQr(url)
                    TrackerText(url, secondary = true)
                }
                Text(
                    text = auth.userCode,
                    style = MaterialTheme.typography.headlineMedium,
                    color = NuvioTheme.colors.TextPrimary
                )
            }
            weTrakrErrorText(auth.error)?.let { TrackerText(it, error = true) }
        }
        SettingsDialogActionRow {
            SettingsDialogActionButton(
                text = stringResource(R.string.action_cancel),
                onClick = onDismiss
            )
            when {
                auth.isAuthenticated -> {
                    SettingsDialogActionButton(text = stringResource(R.string.tracker_sync_now), onClick = onSync)
                    SettingsDialogActionButton(text = stringResource(R.string.trakt_disconnect), onClick = onDisconnect, primary = true)
                }
                auth.awaitingApproval || auth.isBusy -> Unit
                else -> SettingsDialogActionButton(
                    text = stringResource(if (auth.error == null) R.string.tracker_start_connection else R.string.tracker_try_again),
                    onClick = onConnect,
                    primary = true
                )
            }
        }
    }
}

@Composable
internal fun AniListAccountDialog(
    state: ExtraTrackersUiState,
    onConnect: () -> Unit,
    onSync: () -> Unit,
    onDisconnect: () -> Unit,
    onDismiss: () -> Unit
) {
    val auth = state.aniList
    NuvioDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.anilist_name),
        subtitle = if (auth.isAuthenticated) {
            stringResource(R.string.anilist_connected_as, auth.viewer?.name ?: stringResource(R.string.tracker_account_fallback))
        } else {
            stringResource(R.string.anilist_tracking_description)
        },
        width = 680.dp,
        titleTextAlign = TextAlign.Center,
        suppressFirstKeyUp = false
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(R.drawable.anilist_logo),
                contentDescription = stringResource(R.string.anilist_name),
                modifier = Modifier.size(64.dp)
            )
            if (!auth.isAuthenticated) {
                if (!AniListConfig.isConfigured) {
                    TrackerText(stringResource(R.string.anilist_not_configured), error = true)
                } else if (state.aniListEntryUrl != null) {
                    TrackerText(stringResource(R.string.anilist_phone_instruction), secondary = true)
                    TrackerText(stringResource(R.string.anilist_phone_step_authorize))
                    TrackerQr(AniListConfig.authorizationUrl())
                    TrackerText(AniListConfig.authorizationUrl(), secondary = true)
                    TrackerText(stringResource(R.string.anilist_phone_step_paste))
                    TrackerText(state.aniListEntryUrl, secondary = true)
                } else if (state.aniListEntryError) {
                    TrackerText(stringResource(R.string.anilist_no_network), error = true)
                }
                aniListErrorText(auth.error)?.let { TrackerText(it, error = true) }
            }
        }
        SettingsDialogActionRow {
            SettingsDialogActionButton(text = stringResource(R.string.action_cancel), onClick = onDismiss)
            when {
                auth.isAuthenticated -> {
                    SettingsDialogActionButton(text = stringResource(R.string.tracker_sync_now), onClick = onSync)
                    SettingsDialogActionButton(text = stringResource(R.string.trakt_disconnect), onClick = onDisconnect, primary = true)
                }
                auth.isBusy -> Unit
                AniListConfig.isConfigured && state.aniListEntryUrl == null -> SettingsDialogActionButton(
                    text = stringResource(R.string.tracker_start_connection),
                    onClick = onConnect,
                    primary = true
                )
                else -> Unit
            }
        }
    }
}
