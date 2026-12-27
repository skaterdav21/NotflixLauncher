@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.setup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.launcher.AccessibilityWatchdog
import com.nuvio.tv.core.launcher.LauncherIdleCompile
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading
import com.nuvio.tv.ui.util.tryRequestFocus
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** The finish screen needs the on-device ADB access the setup gives: without it nothing can compile the app. */
internal fun canOptimizeNow(context: android.content.Context): Boolean = AccessibilityWatchdog.canWriteSecureSettings(context)

/**
 * Last screen of the first-run setup: optimize the app now (about a minute, then Home is smooth from the start), or
 * leave it for the first time the TV goes to standby. [onBack] returns to the screen before; [onDone] ends the
 * wizard, after the compile when the person chose it.
 */
@Composable
internal fun SetupFinish(onBack: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    var working by remember { mutableStateOf(false) }
    // Back would leave the compile running behind a screen that no longer shows it.
    BackHandler { if (!working) onBack() }
    LaunchedEffect(working) {
        if (!working) return@LaunchedEffect
        LauncherIdleCompile.request(context)
        LauncherIdleCompile.runNow(context)
        // It sets "running" before it returns; if it couldn't start, running is already false and this passes at once.
        withTimeoutOrNull(6 * 60_000L) { LauncherIdleCompile.running.first { !it } }
        onDone()
    }
    val primary = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); repeat(8) { if (primary.tryRequestFocus()) return@LaunchedEffect; delay(150) } }
    TwoPaneLayout(
        left = {
            Text(stringResource(R.string.setup_finish_title), style = MaterialTheme.typography.displaySmall, color = NuvioTheme.colors.TextPrimary, modifier = Modifier.spokenHeading())
            Spacer(Modifier.height(20.dp))
            Text(stringResource(R.string.setup_finish_body), style = MaterialTheme.typography.bodyLarge, color = NuvioTheme.colors.TextSecondary)
        },
        right = {
            if (working) {
                LoadingIndicator(modifier = Modifier.size(56.dp))
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.setup_finish_working), style = MaterialTheme.typography.titleMedium, color = NuvioTheme.colors.TextPrimary)
            } else {
                Button(onClick = { working = true }, modifier = Modifier.fillMaxWidth().focusRequester(primary)) {
                    Text(stringResource(R.string.setup_finish_optimize))
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { LauncherIdleCompile.request(context); onDone() },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.setup_finish_skip)) }
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.setup_finish_skip_hint), style = MaterialTheme.typography.bodySmall, color = NuvioTheme.colors.TextSecondary)
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.setup_back))
                }
            }
        }
    )
}
