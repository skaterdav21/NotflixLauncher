package com.nuvio.tv.ui.screens.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.core.discover.DiscoverMixCatalogProvider
import com.nuvio.tv.core.discover.DiscoverOccasion
import com.nuvio.tv.core.discover.DiscoverReadyMixes
import com.nuvio.tv.data.local.DiscoverMixStore
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.components.NuvioMenuDialog
import com.nuvio.tv.ui.components.NuvioMenuRow
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/** A mix card on Home that a long press can act on: one the viewer saved, or the holiday in season. */
sealed interface HomeMixTarget {
    val folderId: String

    data class Saved(override val folderId: String, val name: String) : HomeMixTarget
    data class Season(override val folderId: String, val occasion: DiscoverOccasion) : HomeMixTarget
}

@HiltViewModel
class HomeMixMenuViewModel @Inject constructor(private val store: DiscoverMixStore) : ViewModel() {

    /** More mixes and anything outside the Mixes row get no menu. */
    suspend fun target(collectionId: String, folderId: String): HomeMixTarget? {
        if (collectionId != DiscoverMixCatalogProvider.COLLECTION_ID || folderId == DiscoverMixCatalogProvider.FOLDER_MORE) return null
        store.mix(folderId)?.let { return HomeMixTarget.Saved(folderId, it.name) }
        return DiscoverReadyMixes.byId(folderId)?.occasion?.let { HomeMixTarget.Season(folderId, it) }
    }

    fun remove(target: HomeMixTarget.Saved) {
        viewModelScope.launch { store.delete(target.folderId) }
    }

    fun hide(target: HomeMixTarget.Season) {
        viewModelScope.launch { store.hideSeason(target.occasion.seasonKey(LocalDate.now())) }
    }
}

@Composable
internal fun HomeMixMenu(
    target: HomeMixTarget,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onRemove: (HomeMixTarget.Saved) -> Unit,
    onHide: (HomeMixTarget.Season) -> Unit
) {
    var confirming by remember(target) { mutableStateOf(false) }
    val name = when (target) {
        is HomeMixTarget.Saved -> target.name
        is HomeMixTarget.Season -> stringResource(target.occasion.nameRes)
    }
    if (confirming && target is HomeMixTarget.Saved) {
        val cancelFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) { cancelFocus.requestFocusAfterFrames() }
        NuvioDialog(
            onDismiss = { confirming = false },
            title = stringResource(R.string.discover_mixes_delete_title, name),
            subtitle = stringResource(R.string.discover_mixes_delete_detail)
        ) {
            NuvioMenuRow(label = stringResource(R.string.discover_mixes_cancel), onClick = { confirming = false }, modifier = Modifier.focusRequester(cancelFocus))
            NuvioMenuRow(label = stringResource(R.string.discover_mixes_delete_confirm), onClick = { onRemove(target) })
        }
        return
    }
    val openFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { openFocus.requestFocusAfterFrames() }
    NuvioMenuDialog(onDismiss = onDismiss, title = name, subtitle = stringResource(R.string.discover_mixes_menu_subtitle)) {
        NuvioMenuRow(label = stringResource(R.string.discover_mixes_menu_open), onClick = onOpen, modifier = Modifier.focusRequester(openFocus))
        when (target) {
            is HomeMixTarget.Saved -> NuvioMenuRow(label = stringResource(R.string.discover_mixes_menu_remove), onClick = { confirming = true })
            is HomeMixTarget.Season -> NuvioMenuRow(label = stringResource(R.string.discover_mixes_menu_hide), onClick = { onHide(target) })
        }
    }
}

/** Shows a mix card's menu while one is held; returns Home's long-press handler for folder cards. */
@Composable
internal fun homeMixMenu(onOpen: (String, String) -> Unit): (String, String) -> Unit {
    val viewModel: HomeMixMenuViewModel = hiltViewModel()
    var target by remember { mutableStateOf<HomeMixTarget?>(null) }
    val scope = rememberCoroutineScope()
    target?.let { held ->
        HomeMixMenu(
            target = held,
            onDismiss = { target = null },
            onOpen = {
                target = null
                onOpen(DiscoverMixCatalogProvider.COLLECTION_ID, held.folderId)
            },
            onRemove = {
                target = null
                viewModel.remove(it)
            },
            onHide = {
                target = null
                viewModel.hide(it)
            }
        )
    }
    return remember(viewModel) {
        { collectionId, folderId -> scope.launch { target = viewModel.target(collectionId, folderId) } }
    }
}
