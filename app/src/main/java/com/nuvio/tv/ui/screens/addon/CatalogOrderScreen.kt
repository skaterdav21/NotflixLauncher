@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.addon

import com.nuvio.tv.mobile.rememberIsCompact
import com.nuvio.tv.mobile.rowDragHandle
import com.nuvio.tv.ui.components.NuvioRowButton
import com.nuvio.tv.ui.components.NuvioSwitchButton
import com.nuvio.tv.ui.components.pageBackground
import com.nuvio.tv.ui.theme.NuvioMotion
import com.nuvio.tv.ui.theme.NuvioTheme

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.filled.Reorder
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Title
import com.nuvio.tv.ui.screens.settings.SettingsActionRow
import com.nuvio.tv.ui.screens.settings.SettingsToggleRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.tv.material3.Border
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.components.TvReorderList
import com.nuvio.tv.ui.screens.settings.SettingsVerticalScrollIndicators
import com.nuvio.tv.ui.screens.settings.settingsArrowRoom
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.ui.util.spokenHeading
import kotlinx.coroutines.delay

@Composable
fun CatalogOrderScreen(
    viewModel: CatalogOrderViewModel = hiltViewModel(),
    onBackPress: () -> Unit,
    onNavigateToCollections: (() -> Unit)? = null
) {
    val uiState by viewModel.uiState.collectAsState()
    // Adding and changing Live TV / Sports rows.
    val rowsSetup: com.nuvio.tv.livetv.home.HomeRowsSetupViewModel = hiltViewModel()
    var addingRow by remember { mutableStateOf(false) }
    var editingRowId by remember { mutableStateOf<String?>(null) }
    val liveRows by rowsSetup.rows.collectAsState()
    val emptyRowIds by rowsSetup.emptyRowIds.collectAsState()
    if (addingRow) {
        com.nuvio.tv.livetv.home.AddHomeRowDialog(viewModel = rowsSetup, onDismiss = { addingRow = false })
    }
    editingRowId?.let { id ->
        val row = liveRows.firstOrNull { it.id == id }
        if (row == null) editingRowId = null
        else com.nuvio.tv.livetv.home.HomeRowOptionsDialog(row = row, viewModel = rowsSetup, onDismiss = { editingRowId = null })
    }
    val liveRowShown by rowsSetup.liveRowShown.collectAsState()
    var editingLiveRow by remember { mutableStateOf(false) }
    var editingNames by remember { mutableStateOf(false) }
    if (editingLiveRow) com.nuvio.tv.ui.screens.settings.LiveTvHomeRowDialog(rowsSetup, onDismiss = { editingLiveRow = false })
    if (editingNames) com.nuvio.tv.ui.screens.settings.RowNamesDialog(rowsSetup, onDismiss = { editingNames = false })
    // Add a row, the Live TV row above the others, what rows' names say and Collections, under the header.
    val liveRowHeaderExtras: @Composable () -> Unit = {
        SettingsActionRow(
            title = stringResource(R.string.home_rows_add_button),
            subtitle = stringResource(R.string.home_rows_add_button_hint),
            leadingIcon = Icons.Default.Add,
            onClick = { addingRow = true }
        )
        Spacer(modifier = Modifier.height(NuvioTheme.spacing.sm))
        SettingsActionRow(
            title = stringResource(R.string.settings_home_live_row),
            subtitle = stringResource(R.string.iptv_settings_for_this_profile_tucked_above_your_top_row),
            value = stringResource(if (liveRowShown) R.string.launcher_settings_on else R.string.launcher_settings_off),
            leadingIcon = Icons.Default.LiveTv,
            onClick = { editingLiveRow = true }
        )
        Spacer(modifier = Modifier.height(NuvioTheme.spacing.sm))
        SettingsActionRow(
            title = stringResource(R.string.settings_home_row_names),
            subtitle = stringResource(R.string.settings_home_row_names_desc),
            leadingIcon = Icons.Default.Title,
            onClick = { editingNames = true }
        )
        onNavigateToCollections?.let { open ->
            Spacer(modifier = Modifier.height(NuvioTheme.spacing.sm))
            SettingsActionRow(
                title = stringResource(R.string.collections_card_title),
                subtitle = stringResource(R.string.collections_card_subtitle),
                leadingIcon = Icons.Default.FolderOpen,
                onClick = open
            )
        }
        Spacer(modifier = Modifier.height(NuvioTheme.spacing.lg))
    }
    val side = if (rememberIsCompact()) NuvioTheme.spacing.lg else NuvioTheme.spacing.xxxl
    val pinToMoveNotice = stringResource(R.string.catalog_order_pin_to_move_toast)
    var pinnedNoticeMessage by remember { mutableStateOf<String?>(null) }
    var pinnedNoticeNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(pinnedNoticeNonce) {
        if (pinnedNoticeMessage != null) {
            delay(3_000)
            pinnedNoticeMessage = null
        }
    }

    BackHandler(enabled = uiState.movingKey == null) {
        onBackPress()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pageBackground(),
    ) {
        when {
            uiState.isLoading -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = side, vertical = NuvioTheme.spacing.xl),
                ) {
                    CatalogOrderHeader(
                        followAddonsOrder = uiState.followAddonsOrder,
                        movingKey = uiState.movingKey,
                        onToggleFollowAddons = viewModel::toggleFollowAddonsOrder,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        LoadingIndicator()
                    }
                }
            }

            uiState.items.isEmpty() -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = side, vertical = NuvioTheme.spacing.xl),
                ) {
                    CatalogOrderHeader(
                        followAddonsOrder = uiState.followAddonsOrder,
                        movingKey = uiState.movingKey,
                        onToggleFollowAddons = viewModel::toggleFollowAddonsOrder,
                        extras = liveRowHeaderExtras,
                    )
                    Text(
                        text = stringResource(R.string.catalog_order_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = NuvioTheme.colors.TextSecondary,
                    )
                }
            }

            else -> {
                val reorderScrollState = rememberScrollState()
                val movingItem = uiState.movingKey?.let { movingKey ->
                    uiState.items.firstOrNull { it.key == movingKey }
                }
                Box(modifier = Modifier.fillMaxSize()) {
                TvReorderList(
                    items = uiState.items,
                    key = { it.key },
                    canMove = { it.canMove && uiState.movingKey == null },
                    movingKey = uiState.movingKey,
                    onStartMove = viewModel::enterMoveMode,
                    onMoveBy = viewModel::moveDuringDrag,
                    onConfirmMove = { viewModel.confirmMove() },
                    onCancelMove = { viewModel.cancelMove() },
                    modifier = Modifier.fillMaxSize().settingsArrowRoom(reorderScrollState),
                    scrollState = reorderScrollState,
                    contentPadding = PaddingValues(
                        start = side,
                        end = side,
                        top = NuvioTheme.spacing.xl,
                        bottom = NuvioTheme.spacing.xxxl,
                    ),
                    header = {
                        CatalogOrderHeader(
                            followAddonsOrder = uiState.followAddonsOrder,
                            movingKey = uiState.movingKey,
                            onToggleFollowAddons = viewModel::toggleFollowAddonsOrder,
                            extras = liveRowHeaderExtras,
                        )
                    },
                    useHeaderAwareBringIntoView = true,
                    scrollToTopOnEdgeItem = true,
                ) { item, isMoving, onStartMove, onConfirmMove ->
                    CatalogOrderCard(
                        item = item,
                        isMoving = isMoving,
                        onStartMove = onStartMove,
                        onConfirmMove = onConfirmMove,
                        onPinnedMoveAttempt = {
                            pinnedNoticeMessage = pinToMoveNotice
                            pinnedNoticeNonce++
                        },
                        onToggleEnabled = { viewModel.toggleCatalogEnabled(item.disableKey) },
                        actionsEnabled = uiState.movingKey == null || isMoving,
                        onEdit = item.liveRow?.let { r -> { editingRowId = r.id } },
                        hiddenEmpty = item.liveRow?.id?.let { it in emptyRowIds } == true,
                    )
                }
                SettingsVerticalScrollIndicators(
                    state = reorderScrollState,
                    suppressBackward = movingItem != null && !movingItem.canMoveUp,
                    suppressForward = movingItem != null && !movingItem.canMoveDown,
                    forceBackward = movingItem?.canMoveUp == true,
                    forceForward = movingItem?.canMoveDown == true
                )
                }
            }
        }

        AnimatedVisibility(
            visible = pinnedNoticeMessage != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = side, vertical = NuvioTheme.spacing.xl),
        ) {
            val visibleMessage = pinnedNoticeMessage ?: return@AnimatedVisibility
            Surface(
                shape = RoundedCornerShape(NuvioTheme.radii.md),
                colors = SurfaceDefaults.colors(containerColor = NuvioTheme.colors.BackgroundElevated),
                border = Border(
                    border = BorderStroke(NuvioTheme.spacing.hairline, NuvioTheme.colors.Border),
                    shape = RoundedCornerShape(NuvioTheme.radii.md),
                ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = NuvioTheme.spacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = NuvioTheme.colors.Secondary,
                    )
                    Text(
                        text = visibleMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = NuvioTheme.colors.TextPrimary,
                    )
                }
            }
        }
    }
}

@Composable
private fun CatalogOrderHeader(
    followAddonsOrder: Boolean,
    movingKey: String?,
    onToggleFollowAddons: (Boolean) -> Unit,
    extras: @Composable () -> Unit = {},
) {
    Column(modifier = Modifier.fillMaxWidth()) {
    Text(
        text = stringResource(R.string.catalog_order_title),
        style = MaterialTheme.typography.headlineLarge,
        color = NuvioTheme.colors.TextPrimary,
        modifier = Modifier.spokenHeading(),
    )
    Spacer(modifier = Modifier.height(NuvioTheme.spacing.sm))
    Text(
        text = stringResource(R.string.catalog_order_subtitle),
        style = MaterialTheme.typography.bodyMedium,
        color = NuvioTheme.colors.TextSecondary,
    )
    Spacer(modifier = Modifier.height(NuvioTheme.spacing.lg))
    SettingsToggleRow(
        title = stringResource(R.string.catalog_order_follow_addons),
        subtitle = stringResource(R.string.catalog_order_follow_addons_desc),
        checked = followAddonsOrder,
        onToggle = { onToggleFollowAddons(!followAddonsOrder) },
        enabled = movingKey == null,
    )
    Spacer(modifier = Modifier.height(NuvioTheme.spacing.sm))
    extras()
    }
}

@Composable
private fun CatalogOrderCard(
    item: CatalogOrderItem,
    isMoving: Boolean,
    onStartMove: () -> Unit,
    onConfirmMove: () -> Unit,
    onPinnedMoveAttempt: () -> Unit,
    onToggleEnabled: () -> Unit,
    actionsEnabled: Boolean,
    onEdit: (() -> Unit)? = null,
    /** A row left off Home for now, having nothing to show. */
    hiddenEmpty: Boolean = false,
) {
    val cardColor by animateColorAsState(
        targetValue = if (isMoving) {
            NuvioTheme.colors.FocusBackground
        } else {
            NuvioTheme.colors.BackgroundCard
        },
        animationSpec = NuvioMotion.focusTween(),
        label = "catalogOrderCardColor",
    )
    val cardBorder = if (isMoving) {
        BorderStroke(NuvioTheme.spacing.xxs, NuvioTheme.colors.FocusRing)
    } else {
        null
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = cardColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        shape = RoundedCornerShape(NuvioTheme.radii.md),
        border = cardBorder,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
            ) {
                Column {
                    val live = item.liveRow
                    val typeText = when (live?.kind) {
                        com.nuvio.tv.livetv.home.HomeLiveRow.KIND_SPORTS -> stringResource(R.string.home_rows_type_sports)
                        com.nuvio.tv.livetv.home.HomeLiveRow.KIND_CHANNELS -> stringResource(R.string.home_rows_type_live)
                        com.nuvio.tv.livetv.home.HomeLiveRow.KIND_VOD -> stringResource(R.string.home_rows_type_vod)
                        com.nuvio.tv.livetv.home.HomeLiveRow.KIND_DOWNLOADS,
                        com.nuvio.tv.livetv.home.HomeLiveRow.KIND_RECORDINGS -> stringResource(R.string.home_rows_section_saved)
                        com.nuvio.tv.livetv.home.HomeLiveRow.KIND_NUTUBE,
                        com.nuvio.tv.livetv.home.HomeLiveRow.KIND_MUSIC -> stringResource(R.string.home_rows_section_nutube_music)
                        else -> item.typeLabel.toDisplayTypeLabel()
                    }
                    Text(
                        text = "${item.catalogName} - $typeText",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = if (item.isDisabled) NuvioTheme.colors.TextSecondary else NuvioTheme.colors.TextPrimary
                    )
                    Spacer(modifier = Modifier.height(NuvioTheme.spacing.xs))
                    val subtitle = if (item.isPinnedToTop) {
                        "${item.addonName} • ${stringResource(R.string.catalog_order_pinned_to_top)}"
                    } else when (live?.kind) {
                        // Fork: a row that shows everything says so, not "up to 0" (homeRowDesc).
                        com.nuvio.tv.livetv.home.HomeLiveRow.KIND_SPORTS -> com.nuvio.tv.livetv.home.homeRowDesc(
                            R.string.home_rows_desc_sports,
                            stringResource(if (live.startingSoon) R.string.home_rows_pick_sports_all_hint else R.string.home_rows_type_sports),
                            live.limit
                        )
                        com.nuvio.tv.livetv.home.HomeLiveRow.KIND_CHANNELS -> com.nuvio.tv.livetv.home.homeRowDesc(
                            R.string.home_rows_desc_channels, stringResource(R.string.home_rows_type_live), live.limit
                        )
                        com.nuvio.tv.livetv.home.HomeLiveRow.KIND_VOD -> com.nuvio.tv.livetv.home.homeRowDesc(
                            R.string.home_rows_desc_vod, stringResource(R.string.home_rows_type_vod), live.limit
                        )
                        com.nuvio.tv.livetv.home.HomeLiveRow.KIND_DOWNLOADS -> stringResource(R.string.home_rows_pick_downloads_hint)
                        com.nuvio.tv.livetv.home.HomeLiveRow.KIND_RECORDINGS -> stringResource(R.string.home_rows_pick_recordings_hint)
                        com.nuvio.tv.livetv.home.HomeLiveRow.KIND_NUTUBE -> stringResource(
                            com.nuvio.tv.livetv.home.NuTubeHomeRows.hintRes(live?.source.orEmpty())
                        )
                        com.nuvio.tv.livetv.home.HomeLiveRow.KIND_MUSIC -> stringResource(
                            com.nuvio.tv.livetv.home.MusicHomeFeed.hintRes(live?.source.orEmpty())
                        )
                        else -> item.addonName
                    }
                    // Beside a long description there is no room for "Disabled on Home": it goes on its own line.
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        itemVerticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = NuvioTheme.colors.TextSecondary
                        )
                        if (item.isDisabled) {
                            Text(
                                text = stringResource(R.string.catalog_order_disabled_on_home),
                                style = MaterialTheme.typography.labelSmall,
                                color = NuvioTheme.colors.Error
                            )
                        }
                    }
                    if (hiddenEmpty && !item.isDisabled) {
                        Spacer(modifier = Modifier.height(NuvioTheme.spacing.xs))
                        Text(
                            text = stringResource(R.string.home_rows_hidden_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = NuvioTheme.colors.TextTertiary
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // A Live TV or Sports row's options.
                if (onEdit != null) {
                    NuvioRowButton(
                        onClick = onEdit,
                        enabled = actionsEnabled && !isMoving
                    ) {
                        Icon(imageVector = Icons.Default.Edit, contentDescription = null)
                        Spacer(modifier = Modifier.width(NuvioTheme.spacing.xs))
                        Text(text = stringResource(R.string.home_rows_edit))
                    }
                }
                val toggleLabel = stringResource(
                    if (item.isDisabled) R.string.catalog_order_enable else R.string.catalog_order_disable
                )
                NuvioSwitchButton(
                    on = !item.isDisabled,
                    onToggle = {
                        if (actionsEnabled && !isMoving) onToggleEnabled()
                    },
                    label = toggleLabel
                )
                if (item.isPinnedToTop) {
                    NuvioRowButton(
                        onClick = onPinnedMoveAttempt,
                        enabled = actionsEnabled
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = stringResource(R.string.catalog_order_pinned),
                        )
                    }
                } else {
                    NuvioRowButton(
                        onClick = if (isMoving) onConfirmMove else onStartMove,
                        modifier = Modifier.rowDragHandle(),
                        enabled = isMoving || (item.canMove && actionsEnabled),
                        strong = isMoving
                    ) {
                        Icon(
                            imageVector = Icons.Default.Reorder,
                            contentDescription = stringResource(R.string.cd_reorder)
                        )
                    }
                }

            }
        }
    }
}

private fun String.toDisplayTypeLabel(): String {
    return replaceFirstChar { ch ->
        if (ch.isLowerCase()) ch.titlecase() else ch.toString()
    }
}
