package com.notflix.mobile.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal data class NotflixSettingsHelpEntry(
    val id: String,
    val title: String,
    val description: String,
)

internal object NotflixSettingsHelpRegistry {

    fun helpResFor(settingId: String?): StringResource? {
        val id = settingId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return when {
            id == "navigate.PROFILE" || id == "sidebar.PROFILE" -> Res.string.notflix_settings_help_section_profile
            id == "navigate.PLAYBACK" || id == "sidebar.PLAYBACK" -> Res.string.notflix_settings_help_section_playback
            id == "navigate.SUBTITLES" || id == "sidebar.SUBTITLES" -> Res.string.notflix_settings_help_section_subtitles
            id == "navigate.HOME" || id == "sidebar.HOME" -> Res.string.notflix_settings_help_section_home
            id == "navigate.ACCOUNTS" || id == "sidebar.ACCOUNTS" -> Res.string.notflix_settings_help_section_accounts
            id == "navigate.ADDONS" || id == "sidebar.ADDONS" -> Res.string.notflix_settings_help_section_addons
            id == "navigate.SYSTEM" || id == "sidebar.SYSTEM" -> Res.string.notflix_settings_help_section_system
            id.endsWith("_ADVANCED") -> Res.string.notflix_settings_help_advanced
            id == "navigate.PlaybackUpNext" || id.contains("auto_play_next", ignoreCase = true) -> Res.string.notflix_settings_help_up_next
            id == "navigate.PlaybackSkipSegments" || id.contains("skip", ignoreCase = true) -> Res.string.notflix_settings_help_skip
            id == "navigate.PlaybackP2p" || id.contains("p2p", ignoreCase = true) || id.contains("torrent", ignoreCase = true) -> Res.string.notflix_settings_help_p2p
            id == "navigate.PlaybackBuffer" || id.contains("buffer", ignoreCase = true) -> Res.string.notflix_settings_help_buffer
            id == "navigate.TRAILERS" || id.contains("trailer", ignoreCase = true) -> Res.string.notflix_settings_help_trailers
            id.contains("poster", ignoreCase = true) -> Res.string.notflix_settings_help_custom_posters
            id.contains("direct_play", ignoreCase = true) || id.contains("directPlay", ignoreCase = true) -> Res.string.notflix_settings_help_direct_play
            id.contains("priority", ignoreCase = true) || id.contains("stream_selection", ignoreCase = true) -> Res.string.notflix_settings_help_priority
            id.contains("config_transfer", ignoreCase = true) || id.contains("config_export", ignoreCase = true) || id.contains("config_import", ignoreCase = true) ->
                Res.string.notflix_settings_help_config_transfer
            else -> null
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NotflixSettingsHelpSheet(
    entry: NotflixSettingsHelpEntry,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF161619),
        contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(32.dp)
                    .height(3.dp)
                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = stringResource(Res.string.notflix_settings_help_kicker),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = entry.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
            )
            Text(
                text = entry.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = Color.White,
                ),
            ) {
                Text(stringResource(Res.string.notflix_tv_whats_new_ack))
            }
        }
    }
}
