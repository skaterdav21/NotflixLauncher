package com.nuvio.tv.ui.screens.home

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BookmarkRemove
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.RemoveDone
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.LauncherMenuDialog
import com.nuvio.tv.ui.components.LauncherRow

/** A Home poster's long-hold menu, in the launcher's menu look ([LauncherMenuDialog]). */
@Composable
internal fun HomePosterOptionsDialog(
    title: String,
    isInLibrary: Boolean,
    isLibraryPending: Boolean,
    showManageLists: Boolean,
    isWatched: Boolean,
    isWatchedPending: Boolean,
    onDismiss: () -> Unit,
    onDetails: () -> Unit,
    downloadLabel: Int,
    onDownload: (() -> Unit)?,
    onToggleLibrary: () -> Unit,
    onToggleWatched: () -> Unit,
    /** Live TV fork: On Demand cards can be taken off Home (or off Continue Watching). */
    onRemoveFromHome: (() -> Unit)? = null,
    removeLabel: Int = R.string.livetv_home_remove_home
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }

    LauncherMenuDialog(title = title, onDismiss = onDismiss) {
        LauncherRow(stringResource(R.string.cw_action_go_to_details), icon = Icons.Default.Info, onClick = onDetails, modifier = Modifier.focusRequester(first))
        onRemoveFromHome?.let { LauncherRow(stringResource(removeLabel), icon = Icons.Default.VisibilityOff, onClick = it) }
        onDownload?.let { LauncherRow(stringResource(downloadLabel), icon = Icons.Default.Download, onClick = it) }
        LauncherRow(
            when {
                showManageLists -> stringResource(R.string.library_manage_lists)
                isInLibrary -> stringResource(R.string.hero_remove_from_library)
                else -> stringResource(R.string.hero_add_to_library)
            },
            icon = when {
                showManageLists -> Icons.Default.Bookmarks
                isInLibrary -> Icons.Default.BookmarkRemove
                else -> Icons.Default.BookmarkAdd
            },
            enabled = !isLibraryPending,
            onClick = onToggleLibrary
        )
        LauncherRow(
            stringResource(if (isWatched) R.string.hero_mark_unwatched else R.string.hero_mark_watched),
            icon = if (isWatched) Icons.Default.RemoveDone else Icons.Default.CheckCircle,
            enabled = !isWatchedPending,
            onClick = onToggleWatched
        )
    }
}
