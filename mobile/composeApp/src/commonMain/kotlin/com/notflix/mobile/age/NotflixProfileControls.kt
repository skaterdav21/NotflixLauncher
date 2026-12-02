package com.notflix.mobile.age

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notflix.mobile.appearance.NotflixBrandFont
import com.notflix.mobile.appearance.NotflixColors
import com.notflix.mobile.appearance.isNotflixAppearance
import com.nuvio.app.core.ui.DialogOption
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal fun isKidsProfile(level: AgeLevel?): Boolean = level == AgeLevel.TP

@Composable
internal fun rememberIsKidsProfile(profileId: Int): Boolean {
    if (!isNotflixAppearance) return false
    val revision by NotflixAgeLimit.revision.collectAsStateWithLifecycle()
    return androidx.compose.runtime.remember(profileId, revision) { isKidsProfile(NotflixAgeLimit.limit(profileId)) }
}

@Composable
internal fun NotflixKidsBadge(modifier: Modifier = Modifier, size: Int = 15) {
    Row(
        modifier.background(NotflixColors.Background, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("K", Modifier.graphicsLayer { scaleX = -1f }, color = NotflixColors.Accent,
            fontFamily = NotflixBrandFont, fontSize = size.sp)
        Text("IDS", color = NotflixColors.Text, fontFamily = NotflixBrandFont, fontSize = size.sp)
    }
}

@Composable
internal fun NotflixProfileAgeControls(
    level: AgeLevel?,
    primaryHasPin: Boolean,
    onLevelChanged: (AgeLevel?) -> Unit,
) {
    var showLevels by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NotflixKidsBadge()
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.notflix_profile_kids_label), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(Res.string.notflix_profile_kids_hint), style = MaterialTheme.typography.bodySmall)
            }
            Switch(
                checked = isKidsProfile(level),
                onCheckedChange = { onLevelChanged(if (it) AgeLevel.TP else null) },
            )
        }
        Text(stringResource(Res.string.notflix_tv_profile_age_limit_label), style = MaterialTheme.typography.titleMedium)
        DialogOption(
            text = stringResource(level?.labelRes ?: Res.string.notflix_tv_profile_age_limit_none),
            selected = false,
            onClick = { showLevels = true },
        )
        if (level != null && !primaryHasPin) {
            Text(stringResource(Res.string.notflix_tv_profile_age_limit_warning), style = MaterialTheme.typography.bodySmall)
        }
    }
    if (showLevels) {
        AlertDialog(
            onDismissRequest = { showLevels = false },
            title = { Text(stringResource(Res.string.notflix_tv_profile_age_limit_title)) },
            text = {
                Column(
                    Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    NotflixAgeLevelOptions(level) {
                        onLevelChanged(it)
                        showLevels = false
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLevels = false }) { Text(stringResource(Res.string.action_cancel)) }
            },
        )
    }
}
