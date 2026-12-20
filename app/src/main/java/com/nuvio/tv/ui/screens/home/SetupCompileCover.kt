package com.nuvio.tv.ui.screens.home

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.tryRequestFocus
import kotlinx.coroutines.delay

/**
 * Covers Home while the speed-up compile that follows the phone setup runs (about a minute, every core busy):
 * Home dimmed, a loading animation and a line saying it only takes a minute. Keys are held so nothing is opened
 * half-way; it goes by itself when the compile ends (or fails: [LauncherIdleCompile] then waits for standby).
 */
@Composable
fun SetupCompileCover() {
    val running by LauncherIdleCompile.running.collectAsStateWithLifecycle()
    if (!running) return
    val focus = remember { FocusRequester() }
    // Home's rows take focus as they load: keep it here until the cover goes.
    LaunchedEffect(Unit) { while (true) { focus.tryRequestFocus(); delay(250) } }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NuvioTheme.colors.Background.copy(alpha = 0.85f))
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { true },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            LoadingIndicator(modifier = Modifier.size(56.dp))
            Text(
                stringResource(R.string.setup_compile_title),
                style = MaterialTheme.typography.headlineSmall,
                color = NuvioTheme.colors.TextPrimary,
                textAlign = TextAlign.Center
            )
            Text(
                stringResource(R.string.setup_compile_body),
                style = MaterialTheme.typography.bodyLarge,
                color = NuvioTheme.colors.TextSecondary,
                textAlign = TextAlign.Center
            )
        }
    }
}
