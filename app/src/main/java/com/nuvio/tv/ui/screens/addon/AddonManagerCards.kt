package com.nuvio.tv.ui.screens.addon

import com.nuvio.tv.ui.theme.NuvioTheme
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Reorder
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Switch
import androidx.tv.material3.SwitchDefaults
import androidx.tv.material3.Text
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.ui.components.tvReorderDisabledFocusBorder
import com.nuvio.tv.ui.util.contentTextDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import com.nuvio.tv.R

@OptIn(ExperimentalTvMaterial3Api::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun AddonCard(
    modifier: Modifier = Modifier,
    addon: Addon,
    isMoving: Boolean,
    canMove: Boolean,
    actionsEnabled: Boolean,
    onStartMove: () -> Unit,
    onConfirmMove: () -> Unit,
    onRemove: () -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    isReadOnly: Boolean = false,
    showReorder: Boolean = true,
    toggleFocusRequester: FocusRequester? = null,
    removeFocusRequester: FocusRequester? = null
) {
    if (isReadOnly) {
        Surface(
            onClick = { },
            modifier = modifier
                .fillMaxWidth()
                .animateContentSize(),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = NuvioTheme.colors.BackgroundCard,
                focusedContainerColor = NuvioTheme.colors.BackgroundCard
            ),
            border = ClickableSurfaceDefaults.border(
                focusedBorder = Border(
                    border = NuvioTheme.focusRing.border(NuvioTheme.spacing.xxs),
                    shape = RoundedCornerShape(NuvioTheme.radii.md)
                )
            ),
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(NuvioTheme.radii.md)),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f)
        ) {
            AddonCardContent(addon = addon, isReadOnly = true)
        }
    } else {
        val internalToggleFocusRequester = remember { FocusRequester() }
        val effectiveToggleFocusRequester = toggleFocusRequester ?: internalToggleFocusRequester
        val cardColor by animateColorAsState(
            targetValue = if (isMoving) {
                NuvioTheme.colors.FocusBackground
            } else {
                NuvioTheme.colors.BackgroundCard
            },
            animationSpec = com.nuvio.tv.ui.theme.NuvioMotion.focusTween(),
            label = "addonCardColor",
        )
        val cardBorder = if (isMoving) {
            BorderStroke(NuvioTheme.spacing.xxs, NuvioTheme.colors.FocusRing)
        } else {
            null
        }

        Card(
            modifier = modifier
                .fillMaxWidth()
                .animateContentSize()
                .focusProperties {
                    enter = { effectiveToggleFocusRequester }
                },
            colors = CardDefaults.cardColors(containerColor = cardColor),
            shape = RoundedCornerShape(NuvioTheme.radii.md),
            border = cardBorder
        ) {
            AddonCardContent(
                addon = addon,
                isReadOnly = false,
                isMoving = isMoving,
                canMove = canMove,
                actionsEnabled = actionsEnabled,
                onStartMove = onStartMove,
                onConfirmMove = onConfirmMove,
                onRemove = onRemove,
                onEnabledChange = onEnabledChange,
                showReorder = showReorder,
                toggleFocusRequester = effectiveToggleFocusRequester,
                removeFocusRequester = removeFocusRequester
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun AddonCardContent(
    addon: Addon,
    isReadOnly: Boolean,
    isMoving: Boolean = false,
    canMove: Boolean = false,
    actionsEnabled: Boolean = true,
    onStartMove: () -> Unit = {},
    onConfirmMove: () -> Unit = {},
    onRemove: () -> Unit = {},
    onEnabledChange: (Boolean) -> Unit = {},
    showReorder: Boolean = true,
    toggleFocusRequester: FocusRequester? = null,
    removeFocusRequester: FocusRequester? = null
) {
    Column(modifier = Modifier.padding(20.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = addon.displayName,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, textDirection = TextDirection.Content),
                    color = NuvioTheme.colors.TextPrimary,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (addon.version.isNotBlank()) {
                        Text(
                            text = "v${addon.version}",
                            style = MaterialTheme.typography.bodySmall,
                            color = NuvioTheme.colors.TextSecondary
                        )
                    }
                    if (!addon.enabled) {
                        Text(
                            text = stringResource(R.string.addons_badge_disabled),
                            style = MaterialTheme.typography.labelSmall,
                            color = NuvioTheme.colors.TextSecondary
                        )
                    }
                }
            }
            if (!isReadOnly) {
                // The card carries the name as visible text, but the toggle is its own node, so
                // without this a screen reader hears only "switch, on".
                val toggleLabel = stringResource(R.string.cd_enable_addon, addon.displayName)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AddonEnabledToggle(
                        enabled = addon.enabled,
                        label = toggleLabel,
                        focusRequester = toggleFocusRequester,
                        onToggle = { if (actionsEnabled && !isMoving) onEnabledChange(!addon.enabled) }
                    )
                    if (showReorder) {
                        AddonReorderButton(isMoving, canMove && actionsEnabled, onStartMove, onConfirmMove)
                    }
                    val removeButtonModifier = if (removeFocusRequester != null) {
                        Modifier.focusRequester(removeFocusRequester)
                    } else {
                        Modifier
                    }
                    Button(
                        onClick = onRemove,
                        enabled = actionsEnabled && !isMoving,
                        modifier = removeButtonModifier.semantics { role = Role.Button },
                        colors = ButtonDefaults.colors(
                            containerColor = NuvioTheme.colors.BackgroundCard,
                            contentColor = NuvioTheme.colors.TextSecondary,
                            focusedContainerColor = NuvioTheme.colors.FocusBackground,
                            focusedContentColor = NuvioTheme.colors.Error
                        ),
                        border = ButtonDefaults.border(
                            focusedBorder = Border(
                                border = NuvioTheme.focusRing.border(NuvioTheme.spacing.xxs),
                                shape = RoundedCornerShape(NuvioTheme.radii.md)
                            ),
                            focusedDisabledBorder = tvReorderDisabledFocusBorder(RoundedCornerShape(NuvioTheme.radii.md))
                        ),
                        shape = ButtonDefaults.shape(RoundedCornerShape(NuvioTheme.radii.md))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = stringResource(R.string.cd_delete)
                        )
                    }
                }
            }
        }

        if (!addon.description.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(NuvioTheme.spacing.sm))
            Text(
                text = addon.description ?: "",
                style = MaterialTheme.typography.bodyMedium.copy(
                    textDirection = (addon.description ?: "").contentTextDirection()
                ),
                color = NuvioTheme.colors.TextSecondary
            )
        }

        Spacer(modifier = Modifier.height(NuvioTheme.spacing.sm))
        Text(
            text = stringResource(R.string.addon_catalogs_types, addon.catalogs.size, addon.rawTypes.joinToString()),
            style = MaterialTheme.typography.bodySmall,
            color = NuvioTheme.colors.TextTertiary
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun AddonEnabledToggle(
    enabled: Boolean,
    label: String,
    focusRequester: FocusRequester?,
    onToggle: () -> Unit
) {
    Surface(
        onClick = onToggle,
        modifier = Modifier
            .focusRequester(focusRequester ?: remember { FocusRequester() })
            .semantics {
                role = Role.Switch
                contentDescription = label
                toggleableState = if (enabled) ToggleableState.On else ToggleableState.Off
            },
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            focusedContainerColor = NuvioTheme.colors.FocusBackground
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(
                border = NuvioTheme.focusRing.border(NuvioTheme.spacing.xxs),
                shape = RoundedCornerShape(NuvioTheme.radii.md)
            )
        ),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(NuvioTheme.radii.md)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Switch(
                checked = enabled,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = NuvioTheme.colors.Secondary,
                    checkedTrackColor = NuvioTheme.colors.Secondary.copy(alpha = 0.3f)
                )
            )
        }
    }
}

@Composable
private fun AddonReorderButton(
    isMoving: Boolean,
    canMove: Boolean,
    onStartMove: () -> Unit,
    onConfirmMove: () -> Unit
) {
    Button(
        onClick = if (isMoving) onConfirmMove else onStartMove,
        enabled = isMoving || canMove,
        modifier = Modifier.semantics { role = Role.Button },
        colors = ButtonDefaults.colors(
            containerColor = if (isMoving) NuvioTheme.colors.Secondary else NuvioTheme.colors.BackgroundCard,
            contentColor = if (isMoving) NuvioTheme.colors.OnSecondary else NuvioTheme.colors.TextSecondary,
            focusedContainerColor = if (isMoving) NuvioTheme.colors.SecondaryVariant else NuvioTheme.colors.FocusBackground,
            focusedContentColor = if (isMoving) NuvioTheme.colors.OnSecondary else NuvioTheme.colors.Primary
        ),
        border = ButtonDefaults.border(
            focusedBorder = Border(
                border = NuvioTheme.focusRing.border(NuvioTheme.spacing.xxs),
                shape = RoundedCornerShape(NuvioTheme.radii.md)
            ),
            focusedDisabledBorder = tvReorderDisabledFocusBorder(RoundedCornerShape(NuvioTheme.radii.md))
        ),
        shape = ButtonDefaults.shape(RoundedCornerShape(NuvioTheme.radii.md))
    ) {
        Icon(
            imageVector = Icons.Default.Reorder,
            contentDescription = stringResource(R.string.cd_reorder)
        )
    }
}

/** Built-in Usenet among the addons: its place sets where its results are listed. It has nothing to remove. */
@OptIn(ExperimentalTvMaterial3Api::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun BuiltInUsenetCard(
    modifier: Modifier = Modifier,
    enabled: Boolean,
    customName: String,
    isMoving: Boolean,
    canMove: Boolean,
    actionsEnabled: Boolean,
    onStartMove: () -> Unit,
    onConfirmMove: () -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    isReadOnly: Boolean,
    showReorder: Boolean,
    toggleFocusRequester: FocusRequester?
) {
    val title = customName.ifBlank { stringResource(R.string.usenet_builtin_addon_title) }
    val cardColor by animateColorAsState(
        targetValue = if (isMoving) NuvioTheme.colors.FocusBackground else NuvioTheme.colors.BackgroundCard,
        animationSpec = com.nuvio.tv.ui.theme.NuvioMotion.focusTween(),
        label = "builtInUsenetCardColor",
    )
    val cardBorder = if (isMoving) BorderStroke(NuvioTheme.spacing.xxs, NuvioTheme.colors.FocusRing) else null
    val internalToggleFocusRequester = remember { FocusRequester() }
    val effectiveToggleFocusRequester = toggleFocusRequester ?: internalToggleFocusRequester
    Card(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .then(if (isReadOnly) Modifier else Modifier.focusProperties { enter = { effectiveToggleFocusRequester } }),
        colors = CardDefaults.cardColors(containerColor = cardColor),
        shape = RoundedCornerShape(NuvioTheme.radii.md),
        border = cardBorder
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = NuvioTheme.colors.TextPrimary
                    )
                    if (!enabled) {
                        Text(
                            text = stringResource(R.string.addons_badge_disabled),
                            style = MaterialTheme.typography.labelSmall,
                            color = NuvioTheme.colors.TextSecondary
                        )
                    }
                }
                if (!isReadOnly) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AddonEnabledToggle(
                            enabled = enabled,
                            label = stringResource(R.string.cd_enable_addon, title),
                            focusRequester = effectiveToggleFocusRequester,
                            onToggle = { if (actionsEnabled && !isMoving) onEnabledChange(!enabled) }
                        )
                        if (showReorder) {
                            AddonReorderButton(isMoving, canMove && actionsEnabled, onStartMove, onConfirmMove)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(NuvioTheme.spacing.sm))
            Text(
                text = stringResource(R.string.usenet_builtin_addon_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextSecondary
            )
        }
    }
}
