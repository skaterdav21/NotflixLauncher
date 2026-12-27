@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.screens.profile.ProfileIdleStore
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.components.NuvioRowCard
import com.nuvio.tv.ui.components.skinShape

@Composable
private fun idleLabel(minutes: Int): String = when {
    minutes <= 0 -> stringResource(R.string.profile_idle_never)
    minutes % 60 == 0 -> androidx.compose.ui.res.pluralStringResource(R.plurals.profile_idle_hours, minutes / 60, minutes / 60)
    else -> androidx.compose.ui.res.pluralStringResource(R.plurals.profile_idle_minutes, minutes, minutes)
}

/** "Return to Profile Picker on Standby", in Settings › Account & Profiles (TV only). */
@Composable
internal fun ProfilePickerStandbyRow(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val saved by ProfileIdleStore.onStandby.collectAsState()
    val onStandby = saved ?: ProfileIdleStore.onStandby(context)
    SettingsToggleRow(
        title = stringResource(R.string.profile_standby_title),
        subtitle = stringResource(R.string.profile_standby_subtitle),
        checked = onStandby,
        onToggle = { ProfileIdleStore.setOnStandby(context, !onStandby) },
        modifier = modifier
    )
}

/** "Return to Profile Picker After", in Settings › Account & Profiles (TV only). ProfileIdleReturn reads the limit. */
@Composable
internal fun ProfilePickerAfterRow(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val saved by ProfileIdleStore.minutes.collectAsState()
    val current = remember(saved) { ProfileIdleStore.get(context) }
    var showDialog by remember { mutableStateOf(false) }

    SettingsActionRow(
        title = stringResource(R.string.profile_idle_title),
        subtitle = stringResource(R.string.profile_idle_subtitle).let {
            if (com.nuvio.tv.mobile.keyHintsShown) it
            else stringResource(R.string.touch_profile_idle_sub) + " " + com.nuvio.tv.mobile.afterFirstSentence(it)
        },
        value = idleLabel(current),
        onClick = { showDialog = true },
        modifier = modifier
    )

    if (showDialog) {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocusAfterFrames() }
        NuvioDialog(
            onDismiss = { showDialog = false },
            title = stringResource(R.string.profile_idle_title),
            subtitle = stringResource(R.string.profile_idle_dialog_subtitle),
            width = 520.dp,
            suppressFirstKeyUp = false
        ) {
            // Scrolls: the choices are taller than the dialog on a 720p screen.
            Column(
                Modifier.fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
            ) {
                ProfileIdleStore.OPTIONS_MINUTES.forEach { option ->
                    val isSelected = option == current
                    NuvioRowCard(
                        onClick = {
                            ProfileIdleStore.set(context, option)
                            showDialog = false
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (isSelected) Modifier.focusRequester(focus) else Modifier)
                            .semantics {
                                role = Role.RadioButton
                                selected = isSelected
                            },
                        shape = skinShape(NuvioTheme.skin.parts.overlayCorner),
                        fill = if (isSelected) NuvioTheme.colors.FocusBackground else NuvioTheme.colors.BackgroundCard
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(NuvioTheme.spacing.lg),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = idleLabel(option),
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (isSelected) NuvioTheme.colors.Primary else NuvioTheme.colors.TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = stringResource(R.string.cd_selected),
                                    tint = NuvioTheme.colors.Primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
