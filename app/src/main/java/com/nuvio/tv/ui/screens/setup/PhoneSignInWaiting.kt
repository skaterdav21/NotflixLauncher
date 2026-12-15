package com.nuvio.tv.ui.screens.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.brandGradientBackground
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay

/**
 * First run set up from the phone, at Nuvio's sign-in: the phone offers the sign-in, so the TV waits in the setup's own
 * look, over Nuvio's sign-in screen. Either way on from here is on the TV too: sign in here instead (or Back), or skip.
 */
@Composable
internal fun PhoneSignInWaiting(onTvInstead: () -> Unit, onSkip: () -> Unit) {
    Dialog(onDismissRequest = onTvInstead, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { delay(150); runCatching { first.requestFocus() } }
        Box(Modifier.fillMaxSize().background(Color.Black).brandGradientBackground()) {
            TwoPaneLayout(
                left = {
                    Text(
                        stringResource(R.string.setup_phone_signin_title),
                        style = MaterialTheme.typography.displaySmall,
                        color = NuvioTheme.colors.TextPrimary
                    )
                    Spacer(Modifier.height(20.dp))
                    Text(
                        stringResource(R.string.setup_phone_signin_points),
                        style = MaterialTheme.typography.bodyLarge,
                        color = NuvioTheme.colors.TextPrimary
                    )
                },
                right = {
                    Text(
                        stringResource(R.string.setup_phone_signin_heading),
                        style = MaterialTheme.typography.headlineMedium,
                        color = NuvioTheme.colors.TextPrimary
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        stringResource(R.string.setup_phone_signin_body),
                        style = MaterialTheme.typography.bodyLarge,
                        color = NuvioTheme.colors.TextSecondary
                    )
                    Spacer(Modifier.height(22.dp))
                    // The phone's progress, as on the setup's first screen.
                    Row(
                        modifier = Modifier.fillMaxWidth().background(Color.White.copy(alpha = 0.05f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(Modifier.size(10.dp).background(NuvioTheme.colors.FocusRing, RoundedCornerShape(50)))
                        Text(stringResource(R.string.setup_phone_signin_waiting), color = Color.White, fontSize = 15.sp)
                    }
                    Spacer(Modifier.height(22.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) { // wide enough for a focused button to grow without covering its neighbour
                        OutlinedButton(onClick = onTvInstead, modifier = Modifier.weight(1f).focusRequester(first)) {
                            Text(stringResource(R.string.setup_phone_signin_tv_instead))
                        }
                        OutlinedButton(onClick = onSkip, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.setup_phone_signin_skip))
                        }
                    }
                }
            )
        }
    }
}
