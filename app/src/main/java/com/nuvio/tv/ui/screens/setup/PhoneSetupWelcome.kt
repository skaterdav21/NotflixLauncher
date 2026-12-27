package com.nuvio.tv.ui.screens.setup

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.core.launcher.PhoneAccount
import com.nuvio.tv.core.launcher.PhonePairingSession
import com.nuvio.tv.core.launcher.PhoneSignInBridge
import com.nuvio.tv.core.launcher.SetupStep
import com.nuvio.tv.core.player.ExternalPlaybackKeepAliveService
import com.nuvio.tv.livetv.sync.LiveTvCloudSync
import com.nuvio.tv.ui.util.tryRequestFocus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Launcher first run: the setup starts with the phone's QR code. The phone signs in to Nuvio first ([needsSignIn]:
 * SetupPhoneSignIn, so the account syncs while the rest runs), is offered the other [accounts] ([SetupPhoneAccounts]:
 * Setup Sync, YouTube and Music), then walks through the switches while the TV runs the rest; once it's done the TV moves on by itself ([onDone]). The TV's own switches are only brought up when they stop
 * the setup (PreflightChecklist). Everything for when it doesn't work, and the step-by-step TV flow, is behind the "?"
 * ([SetupHelpDialog]); "Skip Launcher Setup" leaves the launcher features for later. Drawn by [PhoneSetupPage].
 */
@Composable
internal fun PhoneSetupWelcome(
    session: PhonePairingSession,
    needsSignIn: Boolean,
    onSignInFinished: () -> Unit,
    accounts: () -> List<PhoneAccount>,
    sync: LiveTvCloudSync?,
    onSync: (Boolean) -> Unit,
    onTvInstead: () -> Unit,
    onSkip: () -> Unit,
    onDone: (incomplete: Boolean) -> Unit
) {
    val context = LocalContext.current
    // Kept running under the dialogs too.
    if (needsSignIn) SetupPhoneSignIn(onFinished = onSignInFinished)
    var accountsPending by remember { mutableStateOf(true) }
    if (accountsPending) SetupPhoneAccounts(ready = !needsSignIn, accounts, sync, onSync, onFinished = { accountsPending = false })
    val signInPending by PhoneSignInBridge.pending.collectAsStateWithLifecycle()
    // While the user is in the TV's Settings flipping switches, the TV can freeze Nuvio in the background.
    DisposableEffect(Unit) {
        ExternalPlaybackKeepAliveService.start(context)
        onDispose { ExternalPlaybackKeepAliveService.stop(context) }
    }
    val state by session.state.collectAsStateWithLifecycle()
    LaunchedEffect(state) {
        val done = state as? PhonePairingSession.State.Done
        if (done != null) {
            delay(1_500)
            onDone(done.incomplete)
        }
    }
    val phoneSeen by session.phoneSeen.collectAsStateWithLifecycle()
    var checkTv by remember { mutableStateOf(false) }
    var help by remember { mutableStateOf(false) }
    // The phone is here (done with the sign-ins, or skipped them) but can't get on, or a run failed: when that's because
    // this TV's debugging is off, say so here with the way to switch it on. Once for each time it gets stuck.
    LaunchedEffect(phoneSeen, signInPending, accountsPending, state) {
        val stuck = state is PhonePairingSession.State.Idle || state is PhonePairingSession.State.Failed
        if (!phoneSeen || signInPending || accountsPending || !stuck) return@LaunchedEffect
        delay(SWITCH_CHECK_MS)
        if (!withContext(Dispatchers.IO) { session.readSwitches() }.debugging) { help = false; checkTv = true }
    }
    // Back from the TV's Settings with the phone still waiting for the pairing code: the checklist shows what's left.
    LifecycleResumeEffect(session) {
        if (session.state.value is PhonePairingSession.State.NeedsCode) checkTv = true
        onPauseOrDispose {}
    }
    // Long enough to have scanned the code: if no phone has asked for the page by then, point to the help.
    var phoneLate by remember { mutableStateOf(false) }
    LaunchedEffect(phoneSeen) {
        phoneLate = false
        if (!phoneSeen) { delay(PHONE_LATE_MS); phoneLate = true }
    }
    // The focus starts on the "?", which a stray press of OK can't skip the setup with.
    val helpFocus = remember { FocusRequester() }
    LaunchedEffect(checkTv, help) { if (!checkTv && !help) { delay(150); helpFocus.tryRequestFocus() } }

    val status = when (val s = state) {
        is PhonePairingSession.State.Working -> stringResource(
            when (s.step) {
                SetupStep.TUNNEL -> R.string.self_setup_step_tunnel
                SetupStep.ALLOW_ON_TV -> R.string.self_setup_step_allow
                SetupStep.HOME -> R.string.self_setup_step_home
                SetupStep.NOTIFICATIONS -> R.string.self_setup_step_notifications
                SetupStep.CHECKS -> R.string.self_setup_step_checks
                SetupStep.CONNECT, null -> R.string.self_setup_step_connect
            }
        )
        PhonePairingSession.State.NeedsCode -> stringResource(R.string.self_setup_needs_code)
        is PhonePairingSession.State.Done -> stringResource(R.string.self_setup_done)
        is PhonePairingSession.State.Failed -> stringResource(R.string.self_setup_failed, s.message)
        PhonePairingSession.State.Idle -> stringResource(
            when {
                phoneLate -> R.string.setup_phone_late
                signInPending && phoneSeen -> R.string.self_setup_step_signin
                accountsPending && phoneSeen -> R.string.self_setup_step_accounts
                else -> R.string.self_setup_waiting
            }
        )
    }
    val failed = state is PhonePairingSession.State.Failed
    PhoneSetupPage(
        phoneUrl = session.phoneUrl,
        body = stringResource(if (failed) R.string.setup_failed_retry else R.string.setup_scan_body),
        status = status,
        tone = when {
            failed -> PhoneSetupTone.FAILED
            state is PhonePairingSession.State.Done -> PhoneSetupTone.DONE
            else -> PhoneSetupTone.BUSY
        },
        helpFocus = helpFocus,
        onSkip = onSkip,
        onHelp = { help = true }
    )
    if (help) SetupHelpDialog(
        phoneUrl = session.phoneUrl,
        onCheckTv = { help = false; checkTv = true },
        onTvInstead = onTvInstead,
        onDismiss = { help = false }
    )
    if (checkTv) PreflightChecklist(session, onClose = { checkTv = false })
}

private const val PHONE_LATE_MS = 45_000L
private const val SWITCH_CHECK_MS = 500L
