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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

/** How long the "updated" banner stays before closing by itself. */
private const val AUTO_DISMISS_MS = 20_000

/**
 * Launcher: updates show as a banner across the top of the screen, as in base Nuvio, instead of a popup. Two kinds:
 *  - a new version: Download / Install, Release notes and Close (download progress fills the banner);
 *  - just updated ([installedNotes] set): "Updated to …", Release notes and Dismiss, closing by itself after 20 seconds,
 *    with a thin bar along the bottom running down right to left. The time pauses while the banner has the highlight.
 * The banner doesn't take the highlight; Up from the top of a page reaches it.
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
    var hasFocus by remember { mutableStateOf(false) }
    val downloading = state?.isDownloading == true
    val progress by animateFloatAsState(
        targetValue = if (downloading) (state?.downloadProgress ?: 0f).coerceIn(0f, 1f) else 0f,
        animationSpec = tween(180),
        label = "updateBannerProgress"
    )
    val title = if (justInstalled) {
        stringResource(R.string.update_banner_updated_to, update.tag)
    } else {
        listOfNotNull(update.tag, update.assetSizeBytes?.let { Formatter.formatShortFileSize(context, it) }).joinToString(" • ")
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
        else -> stringResource(R.string.update_available)
    }
    val remaining = remember(update.tag, justInstalled) { Animatable(1f) }
    val currentDismiss by rememberUpdatedState(onDismiss)
    if (justInstalled) {
        LaunchedEffect(hasFocus, paused) {
            if (!hasFocus && !paused && remaining.value > 0f) {
                remaining.animateTo(0f, tween((remaining.value * AUTO_DISMISS_MS).toInt(), easing = LinearEasing))
                currentDismiss()
            }
        }
    }
    val fill = NuvioTheme.colors.BackgroundElevated
    val accent = NuvioTheme.colors.Secondary
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(fill)
            .onFocusChanged { hasFocus = it.hasFocus }
    ) {
        // Download progress fills the banner from the left.
        if (progress > 0f) Box(Modifier.matchParentSize().fillMaxWidth(progress).background(accent.copy(alpha = 0.22f)))
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(horizontal = 32.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (justInstalled) {
                Box(Modifier.size(28.dp).background(NuvioTheme.colors.Success, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
            } else {
                Icon(Icons.Default.CloudDownload, contentDescription = null, tint = NuvioTheme.colors.TextPrimary, modifier = Modifier.size(28.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = NuvioTheme.colors.TextPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    subtitle.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state?.errorMessage != null && !justInstalled) NuvioTheme.colors.Error else NuvioTheme.colors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!justInstalled && state != null) {
                BannerButton(
                    text = stringResource(
                        when {
                            downloading -> R.string.update_downloading_ellipsis
                            state.downloadedApkPath != null -> R.string.update_install
                            state.errorMessage != null -> R.string.action_retry
                            else -> R.string.update_download
                        }
                    ),
                    primary = true,
                    onClick = {
                        when {
                            downloading -> Unit
                            state.downloadedApkPath != null -> onInstall()
                            else -> onDownload()
                        }
                    }
                )
            }
            if (update.notes.isNotBlank()) BannerButton(stringResource(R.string.update_release_notes), onClick = onShowReleaseNotes)
            if (!downloading) {
                BannerButton(stringResource(if (justInstalled) R.string.update_notes_dismiss else R.string.update_close), onClick = onDismiss)
            }
        }
        if (justInstalled) {
            // The time left, as a thin bar along the bottom that runs down right to left.
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth(remaining.value)
                    .height(3.dp)
                    .background(accent)
            )
        }
    }
}

@Composable
private fun BannerButton(text: String, onClick: () -> Unit, primary: Boolean = false) {
    Button(
        onClick = onClick,
        colors = if (primary) {
            ButtonDefaults.colors(
                containerColor = NuvioTheme.colors.Secondary,
                focusedContainerColor = NuvioTheme.colors.SecondaryVariant,
                contentColor = NuvioTheme.colors.OnSecondary,
                focusedContentColor = NuvioTheme.colors.OnSecondaryVariant
            )
        } else {
            ButtonDefaults.colors(
                containerColor = NuvioTheme.colors.BackgroundCard,
                focusedContainerColor = NuvioTheme.colors.FocusBackground,
                contentColor = NuvioTheme.colors.TextPrimary,
                focusedContentColor = NuvioTheme.colors.Primary
            )
        },
        shape = ButtonDefaults.shape(RoundedCornerShape(50)),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)
    ) {
        Text(text, fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
    }
}

/**
 * Launcher: Nuvio One's [UpdateBannerHost], unchanged, with the banner above in place of its popup card. The host
 * still handles everything else (unknown-sources prompt, messages); it's only told there is no card to show. Kept
 * as a wrapper so Nuvio One's own update files merge in without conflicts. MainActivity calls this instead.
 */
@Composable
fun LauncherUpdateBannerHost(
    state: UpdateUiState,
    onDismissBanner: () -> Unit,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onDismissUnknownSources: () -> Unit,
    onOpenUnknownSources: () -> Unit,
    onFeedbackShown: () -> Unit,
    /** False over the player, Multiview and the first-run setup. */
    overlaysAllowed: Boolean,
    content: @Composable () -> Unit
) {
    var showReleaseNotes by remember { mutableStateOf(false) }
    // A newer release first; otherwise "updated to …" once after an update (WhatsNewViewModel), or the release that
    // was just installed automatically.
    val whatsNew: com.nuvio.tv.updater.WhatsNewViewModel = androidx.hilt.navigation.compose.hiltViewModel()
    val installedNotes by whatsNew.notes.collectAsState()
    val newer = state.update?.takeIf { state.showBanner }
    val update = newer ?: installedNotes ?: state.installedUpdate?.takeIf { state.showBanner }

    UpdateBannerHost(
        state = state.copy(showBanner = false),
        onDismissBanner = onDismissBanner,
        onDownload = onDownload,
        onInstall = onInstall,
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
                    onDismiss = { if (newer == null && installedNotes != null) whatsNew.dismiss() else onDismissBanner() },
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
