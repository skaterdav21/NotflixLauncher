@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.profile

import com.nuvio.tv.ui.components.NuvioRowCard
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.UserProfile
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.settings.SettingsActionRow
import com.nuvio.tv.ui.screens.settings.SettingsDialogActionButton
import com.nuvio.tv.ui.screens.settings.SettingsDialogActionRow
import com.nuvio.tv.ui.screens.settings.SettingsToggleRow
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * Settings to start a new profile with: start fresh or copy from a profile, drawn like the app's
 * other settings dialogs (choice rows with a check, switches, Nuvio dialog buttons).
 */
@Composable
internal fun ProfileSettingsSourceDialog(
    profiles: List<UserProfile>,
    selectedSourceProfileId: Int?,
    copyProviderCredentials: Boolean,
    keepMatched: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (sourceProfileId: Int?, copyProviderCredentials: Boolean, keepMatched: Boolean) -> Unit
) {
    var pendingSourceProfileId by remember(selectedSourceProfileId) {
        mutableStateOf(selectedSourceProfileId)
    }
    var pendingCopyProviderCredentials by remember(copyProviderCredentials) {
        mutableStateOf(copyProviderCredentials)
    }
    var pendingKeepMatched by remember(keepMatched) { mutableStateOf(keepMatched) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        repeat(2) { withFrameNanos { } }
        runCatching { focusRequester.requestFocus() }
    }

    NuvioDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.profile_copy_settings_setup_title),
        subtitle = stringResource(R.string.profile_copy_settings_setup_subtitle),
        width = 600.dp
    ) {
        ScrollingDialogBody {
            CopyChoiceRow(
                text = stringResource(R.string.profile_copy_settings_start_fresh),
                selected = pendingSourceProfileId == null,
                modifier = if (selectedSourceProfileId == null) Modifier.focusRequester(focusRequester) else Modifier,
                onClick = {
                    pendingSourceProfileId = null
                    pendingCopyProviderCredentials = false
                    pendingKeepMatched = false
                }
            )
            profiles.forEach { profile ->
                CopyChoiceRow(
                    text = profile.copySourceLabel(),
                    selected = profile.id == pendingSourceProfileId,
                    modifier = if (profile.id == selectedSourceProfileId) Modifier.focusRequester(focusRequester) else Modifier,
                    onClick = { pendingSourceProfileId = profile.id }
                )
            }
            if (pendingSourceProfileId != null) {
                SettingsToggleRow(
                    title = stringResource(R.string.profile_copy_api_keys_title),
                    subtitle = stringResource(R.string.profile_copy_api_keys_subtitle),
                    checked = pendingCopyProviderCredentials,
                    onToggle = { pendingCopyProviderCredentials = !pendingCopyProviderCredentials }
                )
                SettingsToggleRow(
                    title = stringResource(R.string.profile_keep_matched_title),
                    subtitle = stringResource(R.string.profile_keep_matched_details),
                expandSubtitleOnFocus = true,
                    checked = pendingKeepMatched,
                    onToggle = { pendingKeepMatched = !pendingKeepMatched }
                )
            }
            Note(stringResource(R.string.profile_copy_settings_exclusions))
        }
        SettingsDialogActionRow {
            SettingsDialogActionButton(
                text = stringResource(R.string.profile_cancel),
                onClick = onDismiss
            )
            SettingsDialogActionButton(
                text = stringResource(R.string.profile_copy_settings_apply),
                primary = true,
                onClick = {
                    onConfirm(
                        pendingSourceProfileId,
                        pendingCopyProviderCredentials,
                        pendingKeepMatched && pendingSourceProfileId != null
                    )
                }
            )
        }
    }
}

/** Copy Settings (profile options): a source profile, what to copy, then Copy Settings. */
@Composable
internal fun CopyProfileSettingsDialog(
    profiles: List<UserProfile>,
    targetProfile: UserProfile,
    isCopying: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onCopy: (sourceProfileId: Int, copyProviderCredentials: Boolean, copyLiveTv: Boolean, keepMatched: Boolean) -> Unit,
    /** Opens Settings › Account & Profiles to copy only some settings to this profile. */
    onChooseSettings: (() -> Unit)? = null
) {
    val sourceProfiles = remember(profiles, targetProfile.id) {
        profiles.filterNot { it.id == targetProfile.id }
    }
    val defaultSourceId = remember(sourceProfiles, targetProfile.id) {
        sourceProfiles.firstOrNull { it.isPrimary }?.id ?: sourceProfiles.firstOrNull()?.id
    }
    var selectedSourceId by remember(sourceProfiles, targetProfile.id) {
        mutableStateOf(defaultSourceId)
    }
    var copyProviderCredentials by remember(targetProfile.id) { mutableStateOf(false) }
    var copyLiveTv by remember(targetProfile.id) { mutableStateOf(true) }
    var keepMatched by remember(targetProfile.id) { mutableStateOf(false) }
    val focusRequester = remember(targetProfile.id) { FocusRequester() }

    LaunchedEffect(targetProfile.id) {
        repeat(2) { withFrameNanos { } }
        runCatching { focusRequester.requestFocus() }
    }

    NuvioDialog(
        onDismiss = { if (!isCopying) onDismiss() },
        title = stringResource(R.string.profile_copy_settings_title, targetProfile.name),
        subtitle = stringResource(R.string.profile_copy_settings_subtitle),
        width = 640.dp
    ) {
        ScrollingDialogBody {
            Text(
                text = stringResource(R.string.profile_copy_settings_from),
                color = NuvioTheme.colors.TextSecondary,
                style = MaterialTheme.typography.labelLarge
            )
            sourceProfiles.forEach { profile ->
                CopyChoiceRow(
                    text = profile.copySourceLabel(),
                    selected = profile.id == selectedSourceId,
                    enabled = !isCopying,
                    modifier = if (profile.id == defaultSourceId) Modifier.focusRequester(focusRequester) else Modifier,
                    onClick = { selectedSourceId = profile.id }
                )
            }
            SettingsToggleRow(
                title = stringResource(R.string.profile_copy_api_keys_title),
                subtitle = stringResource(R.string.profile_copy_api_keys_subtitle),
                checked = copyProviderCredentials,
                enabled = !isCopying,
                onToggle = { copyProviderCredentials = !copyProviderCredentials }
            )
            SettingsToggleRow(
                title = stringResource(R.string.profile_copy_live_tv_title),
                subtitle = stringResource(R.string.profile_copy_settings_live_tv_details),
                expandSubtitleOnFocus = true,
                checked = copyLiveTv || keepMatched,
                // Matched profiles always share Live TV.
                enabled = !isCopying && !keepMatched,
                onToggle = { copyLiveTv = !copyLiveTv }
            )
            SettingsToggleRow(
                title = stringResource(R.string.profile_keep_matched_title),
                subtitle = stringResource(R.string.profile_keep_matched_details),
                expandSubtitleOnFocus = true,
                checked = keepMatched,
                enabled = !isCopying,
                onToggle = { keepMatched = !keepMatched }
            )
            if (onChooseSettings != null) {
                SettingsActionRow(
                    title = stringResource(R.string.sharing_choose_settings),
                    subtitle = stringResource(R.string.sharing_choose_settings_summary),
                    enabled = !isCopying,
                    onClick = onChooseSettings
                )
            }
            Note(stringResource(R.string.profile_copy_settings_details))
        }
        // Next to the buttons so it's on screen however far the list above is scrolled.
        if (errorMessage != null) {
            Text(
                text = errorMessage,
                color = NuvioTheme.colors.Error,
                style = MaterialTheme.typography.bodySmall
            )
        }
        SettingsDialogActionRow {
            SettingsDialogActionButton(
                text = stringResource(R.string.profile_cancel),
                onClick = onDismiss,
                enabled = !isCopying
            )
            SettingsDialogActionButton(
                text = if (isCopying) {
                    stringResource(R.string.profile_copy_settings_copying)
                } else {
                    stringResource(R.string.profile_copy_settings_action)
                },
                primary = true,
                enabled = selectedSourceId != null && !isCopying,
                onClick = {
                    selectedSourceId?.let { sourceProfileId ->
                        onCopy(sourceProfileId, copyProviderCredentials, copyLiveTv || keepMatched, keepMatched)
                    }
                }
            )
        }
    }
}

/**
 * The middle of a Copy Settings pop-up: scrolls (following the highlight) when it's taller than
 * the screen, so the Cancel / Copy buttons placed after it always stay on screen.
 */
@Composable
private fun ColumnScope.ScrollingDialogBody(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm),
        content = content
    )
}

@Composable
private fun Note(text: String) {
    Text(
        text = text,
        color = NuvioTheme.colors.TextTertiary,
        style = MaterialTheme.typography.bodySmall
    )
}

/** One choice in a list, drawn like the rows of the settings choice dialogs: a check on the chosen one. */
@Composable
private fun CopyChoiceRow(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    NuvioRowCard(
        onClick = { if (enabled) onClick() },
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.4f)
            .semantics {
                role = Role.RadioButton
                this.selected = selected
            },
        fill = if (selected) NuvioTheme.colors.FocusBackground else NuvioTheme.colors.BackgroundCard
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(NuvioTheme.spacing.lg),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = text,
                color = NuvioTheme.colors.TextPrimary,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (selected) {
                Spacer(modifier = Modifier.width(NuvioTheme.spacing.md))
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = NuvioTheme.colors.Primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
internal fun UserProfile.copySourceLabel(): String {
    return if (isPrimary) {
        stringResource(R.string.profile_copy_settings_primary_source, name)
    } else {
        name
    }
}
