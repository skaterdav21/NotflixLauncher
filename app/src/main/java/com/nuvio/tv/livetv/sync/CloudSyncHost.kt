package com.nuvio.tv.livetv.sync

import com.nuvio.tv.livetv.ui.LiveType
import androidx.compose.foundation.layout.Arrangement
import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.tv.livetv.ui.LiveDialog
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.MenuItem
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.delay

@EntryPoint
@InstallIn(SingletonComponent::class)
interface CloudSyncEntryPoint {
    fun cloudSync(): LiveTvCloudSync
}

/**
 * Starts Setup Sync when the app opens (so it reacts to a sign-in right away, from any
 * screen) and shows its two one-time questions on top of whatever screen you're on.
 * Lives next to the app's navigation.
 */
@Composable
fun CloudSyncHost() {
    val sync = rememberCloudSync() ?: return
    LaunchedEffect(Unit) { runCatching { sync.start() } }
    CloudSyncQuestion(sync)
}

/** Setup Sync, for screens outside a Hilt view model. */
@Composable
internal fun rememberCloudSync(): LiveTvCloudSync? {
    val context = LocalContext.current
    return remember {
        runCatching { EntryPointAccessors.fromApplication(context.applicationContext, CloudSyncEntryPoint::class.java).cloudSync() }.getOrNull()
    }
}

/** Setup Sync's one-time question, while one is waiting, or this device's wait to be let in. */
@Composable
internal fun CloudSyncQuestion(sync: LiveTvCloudSync) {
    sync.vault?.let { SetupJoinDialog(it) }
    val state by sync.state.collectAsState()
    val prompt = state.prompt ?: return
    val first = remember(prompt) { FocusRequester() }
    LaunchedEffect(prompt) { delay(80); runCatching { first.requestFocus() } }

    when (prompt) {
        CloudPrompt.Moved -> sync.vault?.let { SetupMovedDialog(it, sync::answerMoved) }
        CloudPrompt.LetIn -> SyncDialog(stringResource(R.string.setup_vault_let_in_title), stringResource(R.string.setup_vault_let_in_body), onDismiss = { sync.answerLetIn(false) }) {
            MenuItem(stringResource(R.string.setup_continue), Modifier.focusRequester(first)) { sync.answerLetIn(true) }
            MenuItem(stringResource(R.string.iptv_setup_sync_not_now)) { sync.answerLetIn(false) }
        }
        CloudPrompt.BackUp -> LiveDialog(onDismiss = { sync.answerBackUp(false) }, width = 520.dp) {
            LiveText(stringResource(R.string.iptv_setup_sync_heading), color = NuvioTheme.colors.Secondary, size = LiveType.Body, weight = FontWeight.SemiBold)
            LiveText(stringResource(R.string.iptv_setup_sync_keep_question), size = LiveType.Large, weight = FontWeight.Bold, maxLines = 3, modifier = Modifier.spokenHeading())
            Spacer(Modifier.height(6.dp))
            LiveText(
                stringResource(R.string.iptv_setup_sync_keep_body),
                color = NuvioTheme.colors.TextSecondary, size = LiveType.Body, maxLines = 6
            )
            Spacer(Modifier.height(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MenuItem(stringResource(R.string.iptv_setup_sync_save), Modifier.focusRequester(first)) { sync.answerBackUp(true) }
                MenuItem(stringResource(R.string.iptv_setup_sync_not_now)) { sync.answerBackUp(false) }
            }
        }
        CloudPrompt.Choose -> LiveDialog(onDismiss = { sync.answerChoose(CloudChoice.Later) }, width = 520.dp) {
            LiveText(stringResource(R.string.iptv_setup_sync_heading), color = NuvioTheme.colors.Secondary, size = LiveType.Body, weight = FontWeight.SemiBold)
            LiveText(stringResource(R.string.iptv_setup_sync_saved_title), size = LiveType.Large, weight = FontWeight.Bold, maxLines = 3, modifier = Modifier.spokenHeading())
            Spacer(Modifier.height(6.dp))
            LiveText(
                stringResource(R.string.iptv_setup_sync_saved_body),
                color = NuvioTheme.colors.TextSecondary, size = LiveType.Body, maxLines = 6
            )
            Spacer(Modifier.height(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MenuItem(stringResource(R.string.iptv_setup_sync_combine), Modifier.focusRequester(first)) { sync.answerChoose(CloudChoice.Combine) }
                MenuItem(stringResource(R.string.iptv_setup_sync_use_saved)) { sync.answerChoose(CloudChoice.UseSaved) }
                MenuItem(stringResource(R.string.iptv_setup_sync_not_now)) { sync.answerChoose(CloudChoice.Later) }
            }
        }
    }
}
