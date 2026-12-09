package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.nuvio.tv.ui.components.LauncherPanelHeader
import com.nuvio.tv.ui.components.LauncherRow
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.launcher.LauncherSelfSetup
import com.nuvio.tv.core.launcher.LocalAdbSetup
import com.nuvio.tv.core.launcher.PhonePairingSession
import com.nuvio.tv.core.launcher.SetupStep
import com.nuvio.tv.core.player.ExternalPlaybackKeepAliveService
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * The TV side of the phone setup: a QR code for the phone, and the progress the phone is driving. The steps and the
 * pairing code are on the phone, because the TV's own Settings screens cover this dialog while the user follows them.
 */
@Composable
internal fun LocalAdbSetupDialog(
    setup: LocalAdbSetup,
    onDismiss: () -> Unit,
    onFinished: () -> Unit
) {
    val context = LocalContext.current
    // The server starts before first composition so the phone address is available immediately.
    val session = remember { PhonePairingSession(context, setup).also { it.startPhoneServer() } }
    DisposableEffect(session) {
        // While the user is in Settings flipping switches, Nuvio is in the background and the TV can freeze it,
        // which leaves the phone's request hanging. A foreground service prevents that.
        ExternalPlaybackKeepAliveService.start(context)
        onDispose {
            session.stop()
            ExternalPlaybackKeepAliveService.stop(context)
        }
    }
    val sessionState by session.state.collectAsStateWithLifecycle()
    // When the setup has finished, show it for a moment, then close and let the checklist refresh.
    LaunchedEffect(sessionState) {
        val done = sessionState as? PhonePairingSession.State.Done
        if (done != null && !done.tool) {
            kotlinx.coroutines.delay(2_500)
            onFinished()
        }
    }
    val running = sessionState is PhonePairingSession.State.Working
    val setUpBefore = remember { LauncherSelfSetup.wasSetUpFromPhone(context) }

    val progress = when (val s = sessionState) {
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
        is PhonePairingSession.State.Failed -> stringResource(R.string.self_setup_failed, s.message)
        PhonePairingSession.State.Idle -> null
    }

    NuvioDialog(
        onDismiss = { if (!running) onDismiss() },
        title = "",
        width = 640.dp,
        contentPadding = 28.dp,
        contentSpacing = 20.dp
    ) {
        LauncherPanelHeader(title = stringResource(R.string.self_setup_dialog_title))
        session.phoneUrl?.let { url ->
            val qr = remember(url) { runCatching { com.nuvio.tv.core.qr.QrCodeGenerator.generate(url, 480, margin = 1) }.getOrNull() }
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                qr?.let {
                    Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = stringResource(R.string.self_setup_scan_phone),
                        modifier = Modifier
                            .size(210.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White)
                            .padding(10.dp)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    SetupTip(1, stringResource(R.string.self_setup_tip_scan))
                    SetupTip(2, stringResource(R.string.self_setup_tip_follow))
                    SetupTip(3, stringResource(R.string.self_setup_tip_rest))
                    // No camera to scan with: the same page opens from any browser on the Wi-Fi.
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.self_setup_no_camera),
                            color = Color.White.copy(alpha = 0.55f),
                            fontSize = 13.sp,
                            lineHeight = 17.sp // the theme's line height is set for larger text
                        )
                        Text(
                            text = url.removePrefix("http://"),
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
        // What the phone is doing, as one status line.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White.copy(alpha = 0.05f), RoundedCornerShape(14.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val failed = sessionState is PhonePairingSession.State.Failed
            Box(
                Modifier.size(10.dp).background(
                    when {
                        failed -> Color(0xFFF44336)
                        sessionState is PhonePairingSession.State.Done -> Color(0xFF7DDC8F)
                        else -> NuvioTheme.colors.FocusRing
                    },
                    RoundedCornerShape(50)
                )
            )
            Text(
                text = progress ?: stringResource(R.string.self_setup_waiting),
                color = if (failed) Color(0xFFFF8A80) else Color.White,
                fontSize = 15.sp
            )
        }
        // Already paired (or network debugging, allowed before): no phone needed to run it again.
        if (setUpBefore && !running) {
            LauncherRow(
                label = stringResource(R.string.self_setup_run_again),
                icon = Icons.Default.Refresh,
                onClick = { session.submit(null) }
            )
        }
    }
}

@Composable
private fun SetupTip(number: Int, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.size(26.dp).background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(50)),
            contentAlignment = Alignment.Center
        ) { Text(number.toString(), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
        Text(text, color = Color.White.copy(alpha = 0.85f), fontSize = 16.sp)
    }
}
