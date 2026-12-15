package com.nuvio.tv.ui.screens.setup

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.launcher.PhonePairingSession
import com.nuvio.tv.core.launcher.SetupStep
import com.nuvio.tv.core.player.ExternalPlaybackKeepAliveService
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay

/**
 * Launcher first run: the setup starts with the phone's QR code, as Nuvio's sign-in does. The phone walks through the
 * switches, the TV runs the rest, and once it's done the TV moves on by itself ([onDone]) to Nuvio's sign-in, which
 * the phone then offers too (PhoneSignInBridge). "Set up on this TV instead" is the step-by-step TV flow.
 */
@Composable
internal fun PhoneSetupWelcome(
    session: PhonePairingSession,
    onTvInstead: () -> Unit,
    onSkip: () -> Unit,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    // While the user is in the TV's Settings flipping switches, the TV can freeze Nuvio in the background.
    DisposableEffect(Unit) {
        ExternalPlaybackKeepAliveService.start(context)
        onDispose { ExternalPlaybackKeepAliveService.stop(context) }
    }
    val state by session.state.collectAsStateWithLifecycle()
    LaunchedEffect(state) {
        val done = state as? PhonePairingSession.State.Done
        if (done != null && !done.tool) {
            delay(1_500)
            onDone()
        }
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); runCatching { first.requestFocus() } }

    val progress = when (val s = state) {
        is PhonePairingSession.State.Working -> stringResource(
            when (s.step) {
                SetupStep.ALLOW_ON_TV -> R.string.self_setup_step_allow
                SetupStep.HOME -> R.string.self_setup_step_home
                SetupStep.NOTIFICATIONS -> R.string.self_setup_step_notifications
                SetupStep.CHECKS -> R.string.self_setup_step_checks
                SetupStep.CONNECT, null -> R.string.self_setup_step_connect
            }
        )
        PhonePairingSession.State.NeedsCode -> stringResource(R.string.self_setup_needs_code)
        is PhonePairingSession.State.Done -> if (s.tool) null else stringResource(R.string.self_setup_done)
        is PhonePairingSession.State.Failed -> if (s.tool) null else stringResource(R.string.self_setup_failed, s.message)
        PhonePairingSession.State.Idle -> null
    }

    TwoPaneLayout(
        left = {
            Text(
                stringResource(R.string.setup_flow_title),
                style = MaterialTheme.typography.displaySmall,
                color = NuvioTheme.colors.TextPrimary
            )
            Spacer(Modifier.height(20.dp))
            Text(
                stringResource(R.string.wizard_welcome_points),
                style = MaterialTheme.typography.bodyLarge,
                color = NuvioTheme.colors.TextPrimary
            )
        },
        right = {
            Text(
                stringResource(R.string.setup_phone_first_heading),
                style = MaterialTheme.typography.headlineMedium,
                color = NuvioTheme.colors.TextPrimary
            )
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(R.string.setup_phone_first_body),
                style = MaterialTheme.typography.bodyLarge,
                color = NuvioTheme.colors.TextSecondary
            )
            Spacer(Modifier.height(22.dp))
            session.phoneUrl?.let { url ->
                val qr = remember(url) { runCatching { com.nuvio.tv.core.qr.QrCodeGenerator.generate(url, 480, margin = 1) }.getOrNull() }
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    qr?.let {
                        Image(
                            bitmap = it.asImageBitmap(),
                            contentDescription = stringResource(R.string.self_setup_scan_phone),
                            modifier = Modifier.size(230.dp).clip(RoundedCornerShape(16.dp)).background(Color.White).padding(10.dp)
                        )
                    }
                    // No camera to scan with: the same page opens from any browser on the Wi-Fi.
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(R.string.self_setup_no_camera), color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp, lineHeight = 17.sp)
                        Text(url.removePrefix("http://"), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            // What the phone is doing, as one status line.
            Row(
                modifier = Modifier.fillMaxWidth().background(Color.White.copy(alpha = 0.05f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val failed = state is PhonePairingSession.State.Failed && !(state as PhonePairingSession.State.Failed).tool
                Box(
                    Modifier.size(10.dp).background(
                        when {
                            failed -> Color(0xFFF44336)
                            state is PhonePairingSession.State.Done -> Color(0xFF7DDC8F)
                            else -> NuvioTheme.colors.FocusRing
                        },
                        RoundedCornerShape(50)
                    )
                )
                Text(progress ?: stringResource(R.string.self_setup_waiting), color = if (failed) Color(0xFFFF8A80) else Color.White, fontSize = 15.sp)
            }
            Spacer(Modifier.height(22.dp))
            // Side by side, leaving the height to the QR code.
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) { // wide enough for a focused button to grow without covering its neighbour
                OutlinedButton(onClick = onTvInstead, modifier = Modifier.weight(1f).focusRequester(first)) {
                    Text(stringResource(R.string.setup_phone_first_tv_instead))
                }
                OutlinedButton(onClick = onSkip, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.wizard_skip))
                }
            }
        }
    )
}
