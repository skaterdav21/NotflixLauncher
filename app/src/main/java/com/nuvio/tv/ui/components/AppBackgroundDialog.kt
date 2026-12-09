@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.components

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.apps.AppBackgroundStore
import com.nuvio.tv.core.apps.InstalledApp
import com.nuvio.tv.ui.screens.settings.PictureBrowserDialog
import kotlinx.coroutines.launch

/**
 * "Change background" for one app (long-press menu): pick a picture from the picture browser that fills Home while this app
 * is highlighted on the Apps row, or go back to the default. Own file; InstalledAppActionsDialog makes the one call.
 */
@Composable
fun AppBackgroundDialog(app: InstalledApp, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    AppBackgroundStore.ensureLoaded(context)
    val files by AppBackgroundStore.files.collectAsState()
    val hasOwn = files.containsKey(app.packageName)
    var picking by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }

    NuvioDialog(onDismiss = onDismiss, title = app.label, subtitle = stringResource(R.string.app_background_subtitle), width = 460.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(colors = appMenuButtonColors(), onClick = { picking = true }, modifier = Modifier.fillMaxWidth().focusRequester(first)) {
                Text(stringResource(R.string.app_background_choose))
            }
            if (hasOwn) {
                Button(
                    colors = appMenuButtonColors(),
                    onClick = { AppBackgroundStore.clear(context, app.packageName); onDismiss() },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.app_background_default)) }
            }
            Button(colors = appMenuButtonColors(), onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.self_setup_close))
            }
        }
    }

    if (picking) {
        PictureBrowserDialog(
            title = app.label,
            onDismiss = { picking = false },
            onPicked = { uri ->
                picking = false
                scope.launch {
                    if (AppBackgroundStore.set(context, app.packageName, uri)) onDismiss()
                    else Toast.makeText(context, R.string.apps_row_wallpaper_failed, Toast.LENGTH_LONG).show()
                }
            }
        )
    }
}
