@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.updater.ui

import android.os.Build
import android.text.format.Formatter
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.nuvio.tv.mobile.mobileTap
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.updater.UpdateUiState
import com.nuvio.tv.updater.model.AppUpdate
import com.nuvio.tv.ui.theme.NuvioTheme
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxHeight
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.screens.settings.SettingsDialogActionButton

/** How long the "updated" notice stays before closing by itself. */
private const val AUTO_DISMISS_MS = 20_000

/**
 * An update as a Nuvio dialog in front of the page (it was a banner across the top, as in base Nuvio, that never
 * took the highlight: Up from the top of a page reached it, and backing out of a page under it could leave nothing
 * focused and the remote dead). Two kinds:
 *  - a new version: Download, then Install, with the highlight on it as it opens; Release notes; Close. Download
 *    progress shows as a bar. Back is Close (this version isn't offered again unless asked for in Settings; a
 *    finished download brings it back);
 *  - just updated ([justInstalled]): "Updated to …", Release notes and Dismiss, closing by itself after 20 seconds,
 *    with a thin bar running down. The time holds while its release notes are open.
 * A dialog has its own window, so the page keeps its highlight and gets it back when this closes.
 */
@Composable
internal fun LauncherUpdateBanner(
    state: UpdateUiState?,
    update: AppUpdate,
    justInstalled: Boolean,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onShowReleaseNotes: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    /** Holds the "updated" timer, e.g. while its release notes are open. */
    paused: Boolean = false
) {
    val context = LocalContext.current
    val downloading = state?.isDownloading == true
    val progress by animateFloatAsState(
        targetValue = if (downloading) (state?.downloadProgress ?: 0f).coerceIn(0f, 1f) else 0f,
        animationSpec = tween(180),
        label = "updateBannerProgress"
    )
    val title = if (justInstalled) {
        stringResource(R.string.update_banner_updated_to, update.tag)
    } else {
        listOfNotNull(stringResource(R.string.update_available), update.tag).joinToString(" · ")
    }
    val subtitle = when {
        justInstalled -> stringResource(R.string.update_banner_see_notes)
        state?.errorMessage != null -> state.errorMessage
        downloading && state?.downloadProgress != null ->
            stringResource(R.string.update_downloading_progress, ((state.downloadProgress ?: 0f) * 100).toInt().coerceIn(0, 100))
        downloading -> stringResource(R.string.update_preparing_download)
        state?.downloadedApkPath != null && state.optimizeDuringInstall && state.optimizeDuringInstallSupported ->
            stringResource(if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) R.string.update_ready_closes_and_reopens else R.string.update_ready_closes)
        state?.downloadedApkPath != null -> stringResource(R.string.update_download_complete)
        else -> update.assetSizeBytes?.let { Formatter.formatShortFileSize(context, it) }
    }
    val remaining = remember(update.tag, justInstalled) { Animatable(1f) }
    val currentDismiss by rememberUpdatedState(onDismiss)
    if (justInstalled) {
        LaunchedEffect(paused) {
            if (!paused && remaining.value > 0f) {
                remaining.animateTo(0f, tween((remaining.value * AUTO_DISMISS_MS).toInt(), easing = LinearEasing))
                currentDismiss()
            }
        }
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(update.tag, justInstalled) { first.requestFocusAfterFrames() }
    val accent = NuvioTheme.colors.Secondary
    NuvioDialog(
        onDismiss = onDismiss,
        title = title,
        subtitle = subtitle,
        width = 560.dp
    ) {
        if (downloading) Bar(progress, accent)
        if (justInstalled) Bar(remaining.value, accent)
        if (!justInstalled && state != null) {
            SettingsDialogActionButton(
                text = stringResource(
                    when {
                        downloading -> R.string.update_downloading_ellipsis
                        state.downloadedApkPath != null -> R.string.update_install
                        state.errorMessage != null -> R.string.action_retry
                        else -> R.string.update_download
                    }
                ),
                onClick = {
                    when {
                        downloading -> Unit
                        state.downloadedApkPath != null -> onInstall()
                        else -> onDownload()
                    }
                },
                primary = true,
                modifier = Modifier.fillMaxWidth().focusRequester(first)
            )
        }
        if (update.notes.isNotBlank()) {
            SettingsDialogActionButton(
                text = stringResource(R.string.update_release_notes),
                onClick = onShowReleaseNotes,
                modifier = Modifier.fillMaxWidth().then(if (justInstalled) Modifier.focusRequester(first) else Modifier)
            )
        }
        SettingsDialogActionButton(
            text = stringResource(if (justInstalled) R.string.update_notes_dismiss else R.string.update_close),
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth().then(if (justInstalled && update.notes.isBlank()) Modifier.focusRequester(first) else Modifier)
        )
    }
}

/** A thin bar: download progress, or the time left before the "updated" notice closes. */
@Composable
private fun Bar(fraction: Float, color: androidx.compose.ui.graphics.Color) {
    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(NuvioTheme.colors.BackgroundCard)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(color))
    }
}

/**
 * Nuvio One's [UpdateBannerHost], unchanged, with the banner above in place of its popup card. The host
 * still handles everything else (unknown-sources prompt, messages); it's only told there is no card to show. Kept
 * as a wrapper so Nuvio One's own update files merge in without conflicts. MainActivity calls this instead.
 */
@Composable
fun LauncherUpdateBannerHost(
    state: UpdateUiState,
    onDismissBanner: () -> Unit,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onConfirmOptimizedInstall: () -> Unit,
    onUseSystemInstaller: () -> Unit,
    onDismissOptimizedInstallNotice: () -> Unit,
    onDismissUnknownSources: () -> Unit,
    onOpenUnknownSources: () -> Unit,
    onFeedbackShown: () -> Unit,
    /** False over the player, Multiview and the first-run setup. */
    overlaysAllowed: Boolean,
    content: @Composable () -> Unit
) {
    var showReleaseNotes by remember { mutableStateOf(false) }
    // A newer release first; otherwise the release that was just installed.
    val newer = state.update?.takeIf { state.showBanner }
    val update = newer ?: state.installedUpdate?.takeIf { state.showBanner }

    UpdateBannerHost(
        state = state.copy(showBanner = false),
        onDismissBanner = onDismissBanner,
        onDownload = onDownload,
        onInstall = onInstall,
        onConfirmOptimizedInstall = onConfirmOptimizedInstall,
        onUseSystemInstaller = onUseSystemInstaller,
        onDismissOptimizedInstallNotice = onDismissOptimizedInstallNotice,
        onDismissUnknownSources = onDismissUnknownSources,
        onOpenUnknownSources = onOpenUnknownSources,
        onFeedbackShown = onFeedbackShown
    ) {
        Box(Modifier.fillMaxSize()) {
            content()
            if (overlaysAllowed && update != null) {
                LauncherUpdateBanner(
                    state = state,
                    update = update,
                    justInstalled = newer == null,
                    onDownload = onDownload,
                    onInstall = onInstall,
                    onShowReleaseNotes = { showReleaseNotes = true },
                    onDismiss = onDismissBanner,
                    modifier = Modifier.align(Alignment.TopCenter),
                    paused = showReleaseNotes
                )
            }
        }
    }
    if (showReleaseNotes && update != null) {
        UpdateReleaseNotesDialog(update = update, onDismiss = { showReleaseNotes = false })
    }
}

/**
 * Release notes as GitHub shows them: GitHub keeps each line break, but Markdown joins lines into one paragraph,
 * so notes written line by line came out as one block of text. Each line ends in a hard break (two spaces) except
 * blank lines and code blocks. GitHub's "Full Changelog" link line is dropped.
 */
internal fun readableNotes(raw: String): String {
    var inCode = false
    return raw.replace("\r\n", "\n").lines()
        .filterNot { it.contains("Full Changelog", ignoreCase = true) }
        .joinToString("\n") { line ->
            if (line.trimStart().startsWith("```")) inCode = !inCode
            if (inCode || line.isBlank() || line.endsWith("  ")) line else "$line  "
        }
        .trim()
}
