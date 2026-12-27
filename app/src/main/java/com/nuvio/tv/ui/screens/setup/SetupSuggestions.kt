@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.setup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.screens.settings.TvSetupViewModel
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading
import com.nuvio.tv.ui.util.tryRequestFocus
import kotlinx.coroutines.delay

/**
 * End of the first-run setup: the TV check from Settings → Playback → Set up for this TV, with its suggested changes
 * to accept or leave, or Back ([onBack]) to the screen before. Moves straight on ([onDone]) when nothing needs changing.
 */
@Composable
internal fun SetupSuggestions(onBack: () -> Unit, onDone: () -> Unit, viewModel: TvSetupViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.check() }
    BackHandler { onBack() }
    val facts = state.facts
    val changes = state.items.filter { it.needsChange }
    LaunchedEffect(facts, changes.isEmpty()) { if (facts != null && changes.isEmpty()) onDone() }
    if (facts == null || changes.isEmpty()) return

    val primary = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); repeat(8) { if (primary.tryRequestFocus()) return@LaunchedEffect; delay(150) } }
    TwoPaneLayout(
        left = {
            Text(stringResource(R.string.setup_suggest_title), style = MaterialTheme.typography.displaySmall, color = NuvioTheme.colors.TextPrimary, modifier = Modifier.spokenHeading())
            Spacer(Modifier.height(20.dp))
            Text(stringResource(R.string.setup_suggest_body), style = MaterialTheme.typography.bodyLarge, color = NuvioTheme.colors.TextSecondary)
        },
        right = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                changes.forEach { item ->
                    Column {
                        Text(item.title, style = MaterialTheme.typography.titleMedium, color = NuvioTheme.colors.TextPrimary)
                        Text(
                            stringResource(R.string.tv_setup_row_change, item.now, item.suggested),
                            style = MaterialTheme.typography.bodyMedium,
                            color = NuvioTheme.colors.TextPrimary
                        )
                        Text(item.reason, style = MaterialTheme.typography.bodySmall, color = NuvioTheme.colors.TextSecondary)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            Button(onClick = { viewModel.applyAll { onDone() } }, modifier = Modifier.fillMaxWidth().focusRequester(primary)) {
                Text(stringResource(R.string.setup_suggest_apply))
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.setup_suggest_keep))
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.setup_back))
            }
        }
    )
}
