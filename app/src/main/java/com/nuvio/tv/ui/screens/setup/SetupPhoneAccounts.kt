package com.nuvio.tv.ui.screens.setup

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.core.launcher.PhoneAccount
import com.nuvio.tv.core.launcher.PhoneAccountBridge
import com.nuvio.tv.core.launcher.PhoneAccountStep
import com.nuvio.tv.livetv.sync.LiveTvCloudSync
import com.nuvio.tv.youtube.YouTubeAccountViewModel

/**
 * Once [ready] (the Nuvio sign-in is done or skipped), offers [accounts] on the setup's phone page, one after the other, without anything on the TV: the phone says yes or
 * no ([PhoneAccountBridge]) and opens the service's own sign-in page, while the TV waits for the service's answer.
 * [onSync] gets the answer about Setup Sync: true once it's connected, or with our own server as soon as the phone says yes. Calls [onFinished] after the last one.
 */
@Composable
internal fun SetupPhoneAccounts(
    ready: Boolean,
    accounts: () -> List<PhoneAccount>,
    sync: LiveTvCloudSync?,
    onSync: (Boolean) -> Unit,
    onFinished: () -> Unit
) {
    DisposableEffect(Unit) {
        PhoneAccountBridge.pending.value = true
        onDispose {
            PhoneAccountBridge.pending.value = false
            PhoneAccountBridge.step.value = null
        }
    }
    if (!ready) return
    val offered = remember { accounts() }
    var position by remember { mutableIntStateOf(0) }
    val finish by rememberUpdatedState(onFinished)
    val account = offered.getOrNull(position)
    LaunchedEffect(account) { if (account == null) finish() }
    key(account) {
        when (account) {
            PhoneAccount.SYNC -> if (sync != null) SyncOffer(sync) { on -> onSync(on); position++ }
            PhoneAccount.YOUTUBE -> YouTubeOffer { position++ }
            null -> Unit
        }
    }
}

@Composable
private fun SyncOffer(sync: LiveTvCloudSync, onNext: (Boolean) -> Unit) {
    val connection by sync.connection.collectAsStateWithLifecycle()
    if (sync.vault != null) {
        // Our own server has no page to open on the phone: a yes is all it takes. How it went, letting this TV in and the
        // recovery code are for the TV alone (SetupSyncPage), as this page isn't private.
        var yes by remember { mutableStateOf(false) }
        AccountOffer(
            account = PhoneAccount.SYNC, connected = yes || connection.connected, link = null, code = null, message = null, locked = true,
            onStart = { sync.connect(); yes = true }, onCancel = {}, onNext = onNext, codeFirst = false
        )
        return
    }
    AccountOffer(
        account = PhoneAccount.SYNC,
        connected = connection.connected,
        link = connection.signIn?.qrUrl,
        code = connection.signIn?.userCode,
        message = connection.message,
        onStart = sync::connect,
        onCancel = sync::cancelConnect,
        onNext = onNext
    )
}

/** nuTube and Music share this sign-in (YouTubeAccountScopes). */
@Composable
private fun YouTubeOffer(viewModel: YouTubeAccountViewModel = hiltViewModel(), onNext: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.refresh() }
    AccountOffer(
        account = PhoneAccount.YOUTUBE,
        connected = state.signedIn,
        link = state.activateLink,
        code = state.code,
        message = state.error,
        onStart = viewModel::startSignIn,
        onCancel = viewModel::cancelSignIn,
        onNext = { onNext() }
    )
}

/**
 * One offer: [onNext] with whether it's [connected] in the end. [onStart] gets the service's code: with [codeFirst] as
 * soon as the offer shows, so that one tap on the phone can open the service's page; otherwise on a yes. A yes after a
 * [message] tries again.
 */
@Composable
internal fun AccountOffer(
    account: PhoneAccount,
    connected: Boolean,
    link: String?,
    code: String?,
    message: String?,
    locked: Boolean = false,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onNext: (Boolean) -> Unit,
    codeFirst: Boolean = true
) {
    val start by rememberUpdatedState(onStart)
    val cancel by rememberUpdatedState(onCancel)
    val next by rememberUpdatedState(onNext)
    var started by remember { mutableStateOf(codeFirst) }
    var settled by remember { mutableStateOf(false) }
    fun settle(on: Boolean) {
        if (settled) return
        settled = true
        next(on)
    }
    LaunchedEffect(started, link, code, message) {
        PhoneAccountBridge.step.value =
            if (started) PhoneAccountStep(account, true, link, code, message, locked) else PhoneAccountStep(account, locked = locked)
    }
    LaunchedEffect(connected) { if (connected) settle(true) }
    LaunchedEffect(Unit) {
        if (codeFirst && !connected) start()
        PhoneAccountBridge.answers.collect { answer ->
            if (answer.account != account || settled) return@collect
            if (answer.yes) { started = true; start() } else settle(false)
        }
    }
    // Skipped, or the setup moved on: a sign-in nobody will finish doesn't keep asking the service.
    val waiting by rememberUpdatedState(started && !connected)
    DisposableEffect(Unit) { onDispose { if (waiting) cancel() } }
}
