package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.core.apps.InstalledApp
import com.nuvio.tv.core.apps.InstalledAppsViewModel
import com.nuvio.tv.ui.components.NuvioMenuDialog
import com.nuvio.tv.ui.components.NuvioMenuRow
import com.nuvio.tv.ui.util.tryRequestFocus

/**
 * Settings > Launcher > Apps > Hidden apps: every app hidden from the Home row, the Apps page or the gear panel's
 * Apps, with where it's hidden. Selecting one shows it again, in one place or everywhere. The places themselves
 * don't mark hidden apps any more; this is where they're found.
 */
@Composable
internal fun HiddenAppsSettingsRow(viewModel: InstalledAppsViewModel = hiltViewModel()) {
    val apps by viewModel.apps.collectAsStateWithLifecycle()
    val hidden = apps.filter { it.hiddenAnywhere }
    var open by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<String?>(null) }
    PageRow(
        label = stringResource(R.string.hidden_apps_title),
        icon = Icons.Default.VisibilityOff,
        description = stringResource(R.string.hidden_apps_desc),
        value = if (hidden.isEmpty()) stringResource(R.string.hidden_apps_none) else hidden.size.toString(),
        enabled = hidden.isNotEmpty() || open,
        onClick = { open = true }
    )
    if (!open) return
    val app = chosen?.let { pkg -> hidden.firstOrNull { it.packageName == pkg } }
    if (app != null) {
        HiddenAppDialog(app, viewModel, onDismiss = { chosen = null })
        return
    }
    if (hidden.isEmpty()) {
        open = false
        return
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.tryRequestFocus() }
    NuvioMenuDialog(
        title = stringResource(R.string.hidden_apps_title),
        subtitle = stringResource(R.string.hidden_apps_dialog_sub),
        onDismiss = { open = false },
        suppressFirstKeyUp = false
    ) {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            hidden.forEachIndexed { i, item ->
                NuvioMenuRow(
                    label = item.label,
                    description = hiddenPlaces(item),
                    onClick = { chosen = item.packageName },
                    modifier = if (i == 0) Modifier.focusRequester(first) else Modifier
                )
            }
        }
    }
}

/** Where [app] is hidden, as one line: "Home row · Gear menu". */
@Composable
private fun hiddenPlaces(app: InstalledApp): String = buildList {
    if (app.hidden) add(stringResource(R.string.hidden_apps_place_home))
    if (app.hiddenOnPage) add(stringResource(R.string.hidden_apps_place_page))
    if (app.hiddenInGear) add(stringResource(R.string.hidden_apps_place_gear))
}.joinToString(" · ")

@Composable
private fun HiddenAppDialog(app: InstalledApp, viewModel: InstalledAppsViewModel, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.tryRequestFocus() }
    NuvioMenuDialog(title = app.label, subtitle = hiddenPlaces(app), onDismiss = onDismiss, suppressFirstKeyUp = false) {
        NuvioMenuRow(
            stringResource(R.string.hidden_apps_show_everywhere),
            onClick = { viewModel.showEverywhere(app); onDismiss() },
            modifier = Modifier.focusRequester(first)
        )
        // One place at a time, when it's hidden from more than one.
        if (listOf(app.hidden, app.hiddenOnPage, app.hiddenInGear).count { it } > 1) {
            if (app.hidden) NuvioMenuRow(stringResource(R.string.hidden_apps_show_home), onClick = { viewModel.setHidden(app, false) })
            if (app.hiddenOnPage) NuvioMenuRow(stringResource(R.string.hidden_apps_show_page), onClick = { viewModel.setHiddenOnPage(app, false) })
            if (app.hiddenInGear) NuvioMenuRow(stringResource(R.string.hidden_apps_show_gear), onClick = { viewModel.setHiddenInGear(app, false) })
        }
    }
}
