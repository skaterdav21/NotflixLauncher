package com.nuvio.tv.mobile

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.screens.account.AccountUiState
import com.nuvio.tv.ui.screens.account.AuthTermsAcknowledgement
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay

/**
 * Nuvio sign-in in the phone's own browser: Nuvio's page opens by itself with the code filled in ([SignInPage]), and the
 * app comes back once it's approved. The password is typed there and never reaches the app. A new code replaces one that runs out; after a failure [onStart] is behind Retry.
 */
@Composable
internal fun MobileLinkSignIn(uiState: AccountUiState, onStart: () -> Unit, onReturn: () -> Unit) {
    val context = LocalContext.current
    val url = uiState.qrLoginUrl ?: uiState.qrLoginVerificationUri
    var opened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (uiState.qrLoginCode == null) onStart() }
    LaunchedEffect(url) {
        if (url != null && !opened) {
            opened = true
            SignInPage.open(context, url)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        SignInPage.returned(context)
        onReturn()
    }
    DisposableEffect(Unit) { onDispose { SignInPage.returned(context) } }
    LaunchedEffect(uiState.qrLoginExpiresAtMillis) {
        val at = uiState.qrLoginExpiresAtMillis ?: return@LaunchedEffect
        delay((at - System.currentTimeMillis()).coerceAtLeast(0) + 1_000)
        onStart()
    }
    val failed = uiState.error?.takeIf { it.isNotBlank() }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            stringResource(R.string.mobile_link_private), style = MaterialTheme.typography.bodyMedium,
            color = NuvioTheme.colors.TextSecondary, textAlign = TextAlign.Center
        )
        if (failed != null) {
            Text(
                failed, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.Error, textAlign = TextAlign.Center
            )
            WideTouchButton(stringResource(R.string.action_retry), primary = true, onClick = onStart)
        } else {
            Box(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).border(1.dp, NuvioTheme.colors.Border, NuvioTheme.shapes.button),
                contentAlignment = Alignment.Center
            ) { Text(uiState.qrLoginUserCode ?: "…", style = MaterialTheme.typography.headlineLarge, color = NuvioTheme.colors.TextPrimary) }
            WideTouchButton(stringResource(R.string.button_mapper_open_page, "nuvio.tv/link"), primary = true) {
                if (url != null) SignInPage.open(context, url)
            }
            Text(
                stringResource(if (uiState.isLoading) R.string.auth_qr_please_wait else R.string.debrid_device_auth_waiting),
                style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary, textAlign = TextAlign.Center
            )
        }
        AuthTermsAcknowledgement(linkPadding = NuvioTheme.spacing.md)
    }
}
