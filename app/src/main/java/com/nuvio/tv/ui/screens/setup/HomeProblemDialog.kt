package com.nuvio.tv.ui.screens.setup

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.launcher.DeviceAction
import com.nuvio.tv.core.launcher.HomeKeeper
import com.nuvio.tv.core.launcher.LocalAdbSetup
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.components.NuvioMenuDialog
import com.nuvio.tv.ui.components.NuvioMenuRow
import com.nuvio.tv.ui.screens.settings.runDeviceTool
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.launch

/** Offers a fix for a Home button [HomeKeeper] couldn't put right by itself. [adbSetup] is null where there is none. */
@Composable
internal fun HomeProblemDialog(
    problem: HomeKeeper.Problem,
    adbSetup: LocalAdbSetup?,
    onSetUpWithPhone: () -> Unit,
    onSetUpOnTv: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // The fix that was chosen (its label), and how it went (null while it runs).
    var fix by remember { mutableStateOf<Pair<Int, String?>?>(null) }
    fix?.let { (label, message) ->
        NuvioDialog(onDismiss = { if (message != null) onDismiss() }, title = stringResource(label)) {
            Text(
                message ?: stringResource(R.string.launcher_tool_working),
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextPrimary
            )
        }
        return
    }
    val lost = problem == HomeKeeper.Problem.LOST_AFTER_UPDATE
    NuvioMenuDialog(
        title = stringResource(if (lost) R.string.home_problem_lost_title else R.string.home_problem_setup_title),
        subtitle = stringResource(if (lost) R.string.home_problem_lost_body else R.string.home_problem_setup_body),
        onDismiss = onDismiss,
        suppressFirstKeyUp = false
    ) {
        if (lost) {
            NuvioMenuRow(label = stringResource(R.string.home_problem_fix_phone), onClick = onSetUpWithPhone)
            NuvioMenuRow(label = stringResource(R.string.home_problem_fix_tv), onClick = onSetUpOnTv)
        } else if (adbSetup != null) {
            listOf(
                R.string.home_problem_setup_off to DeviceAction.FIX_HOME,
                R.string.launcher_tool_enable_stock to DeviceAction.ENABLE_STOCK
            ).forEach { (label, action) ->
                NuvioMenuRow(label = stringResource(label), onClick = {
                    fix = label to null
                    scope.launch { fix = label to runDeviceTool(context, adbSetup, action) }
                })
            }
        }
        NuvioMenuRow(label = stringResource(R.string.home_problem_not_now), onClick = onDismiss)
    }
}
