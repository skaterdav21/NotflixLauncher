package com.nuvio.tv.ui.screens.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.launcher.LauncherIdleCompile
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.screens.settings.SettingsDialogActionButton
import com.nuvio.tv.ui.screens.settings.SettingsDialogActionRow
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading
import com.nuvio.tv.ui.util.tryRequestFocus
import kotlinx.coroutines.delay

/**
 * Covers Home while the speed-up compile chosen in the setup runs (about a minute, every core busy):
 * Home dimmed, a loading animation, a line saying it only takes a minute, and a button that says why. Other keys are
 * held so nothing is opened half-way; it goes by itself when the compile ends (or fails: [LauncherIdleCompile] then
 * waits for standby). The explanation stays until it is closed.
 */
@Composable
fun SetupCompileCover() {
    val running by LauncherIdleCompile.covering.collectAsStateWithLifecycle()
    var showWhy by remember { mutableStateOf(false) }
    if (running) {
        val focus = remember { FocusRequester() }
        // Home's rows take focus as they load: keep it here until the cover goes.
        LaunchedEffect(showWhy) { while (!showWhy) { focus.tryRequestFocus(); delay(250) } }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(NuvioTheme.colors.Background.copy(alpha = 0.85f))
                .onPreviewKeyEvent { !it.key.isSelectKey() },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg, Alignment.CenterVertically)
        ) {
            LoadingIndicator(modifier = Modifier.size(56.dp))
            Text(
                stringResource(R.string.setup_compile_title),
                style = MaterialTheme.typography.headlineSmall,
                color = NuvioTheme.colors.TextPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.spokenHeading()
            )
            Text(
                stringResource(R.string.setup_compile_body),
                style = MaterialTheme.typography.bodyLarge,
                color = NuvioTheme.colors.TextSecondary,
                textAlign = TextAlign.Center
            )
            SettingsDialogActionButton(
                text = stringResource(R.string.setup_compile_why),
                onClick = { showWhy = true },
                modifier = Modifier.focusRequester(focus)
            )
        }
    }
    if (showWhy) {
        val close = remember { FocusRequester() }
        NuvioDialog(
            onDismiss = { showWhy = false },
            title = stringResource(R.string.setup_compile_why),
            subtitle = stringResource(R.string.setup_compile_why_body),
            usePlatformDefaultWidth = false
        ) {
            LaunchedEffect(Unit) { close.requestFocusAfterFrames() }
            SettingsDialogActionRow {
                SettingsDialogActionButton(
                    text = stringResource(R.string.action_close),
                    onClick = { showWhy = false },
                    modifier = Modifier.focusRequester(close)
                )
            }
        }
    }
}
