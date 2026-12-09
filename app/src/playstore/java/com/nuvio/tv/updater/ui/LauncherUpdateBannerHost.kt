package com.nuvio.tv.updater.ui

import androidx.compose.runtime.Composable
import com.nuvio.tv.updater.UpdateUiState

/** Launcher: Play Store builds have no in-app updates (see the full flavor's LauncherUpdateBanner.kt). */
@Composable
@Suppress("UNUSED_PARAMETER")
fun LauncherUpdateBannerHost(
    state: UpdateUiState,
    onDismissBanner: () -> Unit,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onDismissUnknownSources: () -> Unit,
    onOpenUnknownSources: () -> Unit,
    onFeedbackShown: () -> Unit,
    overlaysAllowed: Boolean,
    content: @Composable () -> Unit
) {
    content()
}
