package com.nuvio.tv.ui.screens.setup

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import com.nuvio.tv.core.launcher.PhoneSignInBridge
import com.nuvio.tv.domain.model.AuthState
import com.nuvio.tv.ui.screens.account.AccountViewModel
import kotlinx.coroutines.delay

/**
 * Nuvio's QR sign-in without its screen, for the first-run phone setup: starts the QR login and hands its link to the
 * phone page ([PhoneSignInBridge]), which opens with it. Calls [onFinished] once signed in, or when the phone skips.
 * Same steps as AuthQrSignInScreen: start, exchange once approved, start again when a code fails or runs out.
 */
@Composable
internal fun SetupPhoneSignIn(onFinished: () -> Unit, viewModel: AccountViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsState()
    val signedIn = uiState.authState is AuthState.FullAccount
    val finish by rememberUpdatedState(onFinished)
    var finished by remember { mutableStateOf(false) }

    fun done() {
        if (finished) return
        finished = true
        PhoneSignInBridge.pending.value = false
        PhoneSignInBridge.url.value = null
        // As the sign-in screen's "continue without": no half-made session is left behind.
        if (!signedIn) viewModel.signOut()
        viewModel.clearQrLoginSession()
        finish()
    }

    DisposableEffect(Unit) {
        PhoneSignInBridge.pending.value = true
        onDispose {
            PhoneSignInBridge.pending.value = false
            PhoneSignInBridge.url.value = null
            if (!finished) viewModel.clearQrLoginSession()
        }
    }
    LaunchedEffect(uiState.qrLoginUrl) { if (!finished) PhoneSignInBridge.url.value = uiState.qrLoginUrl }
    LaunchedEffect(uiState.authState, uiState.qrLoginCode, uiState.isLoading, uiState.error) {
        if (finished || signedIn || uiState.authState is AuthState.Loading || uiState.isLoading) return@LaunchedEffect
        if (!uiState.qrLoginCode.isNullOrBlank()) return@LaunchedEffect
        if (!uiState.error.isNullOrBlank()) delay(RETRY_MS)
        viewModel.startQrLogin()
    }
    LaunchedEffect(uiState.qrLoginExpiresAtMillis) {
        val at = uiState.qrLoginExpiresAtMillis ?: return@LaunchedEffect
        delay((at - System.currentTimeMillis()).coerceAtLeast(0) + RETRY_MS)
        if (!finished && !signedIn) viewModel.startQrLogin()
    }
    val approved = uiState.qrLoginStatus?.contains("approved", ignoreCase = true) == true
    LaunchedEffect(approved, uiState.isLoading) { if (approved && !uiState.isLoading) viewModel.exchangeQrLogin() }
    LaunchedEffect(signedIn) { if (signedIn) done() }
    LaunchedEffect(Unit) { PhoneSignInBridge.skipRequests.collect { done() } }
}

private const val RETRY_MS = 5_000L
