package com.nuvio.tv.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import com.nuvio.tv.core.apps.InstalledAppsViewModel
import com.nuvio.tv.ui.components.InstalledAppActionsDialog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Holding OK on an app in the side menu opens the same app menu as on the Apps row (unpin, rename, change
 * icon, app info). The side menu asks for it with [show]; [LauncherSidebarAppMenu] (one hook in MainActivity) shows it.
 */
object LauncherSidebarAppMenuRequest {
    private val _app = MutableStateFlow<String?>(null)
    val app = _app.asStateFlow()

    fun show(packageName: String) { _app.value = packageName }
    fun close() { _app.value = null }
}

@Composable
fun LauncherSidebarAppMenu() {
    val requested by LauncherSidebarAppMenuRequest.app.collectAsState()
    val pkg = requested ?: return
    val viewModel: InstalledAppsViewModel = hiltViewModel()
    val context = androidx.compose.ui.platform.LocalContext.current
    val apps by viewModel.apps.collectAsState()
    val app = apps.firstOrNull { it.packageName == pkg } ?: return
    InstalledAppActionsDialog(
        app = app,
        canMove = true,
        onMove = { SidebarPageMenuRequest.pickUp(LauncherMenuOrder.appId(pkg), context) }, // as on the Apps row
        onAppInfo = { viewModel.openAppInfo(app) },
        onRename = { viewModel.rename(app, it) },
        iconChooser = viewModel.iconChooser(app),
        onSetHidden = null, // in the side menu, Unpin is the way to take it off
        onSetHiddenOnPage = null,
        onSetPinned = { viewModel.setPinned(app, it); if (!it) LauncherSidebarAppMenuRequest.close() },
        onDismiss = { LauncherSidebarAppMenuRequest.close() }
    )
}
