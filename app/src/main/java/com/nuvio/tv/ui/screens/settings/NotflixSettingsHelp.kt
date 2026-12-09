@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.appearance.NotflixVisualSpec as Spec

internal data class NotflixSettingsHelpEntry(
    val id: String,
    val title: String,
    val description: String
)

/**
 * Isolated observable state for the right-side contextual help panel.
 * Only [NotflixSettingsHelpPanel] reads [focused], so moving D-pad focus across
 * settings rows never recomposes the settings list itself.
 */
@Stable
internal class NotflixSettingsHelpState {
    var focused by mutableStateOf<NotflixSettingsHelpEntry?>(null)
}

internal val LocalNotflixSettingsHelp = staticCompositionLocalOf<NotflixSettingsHelpState?> { null }

internal object NotflixSettingsHelpRegistry {

    @StringRes
    fun sectionHelpRes(section: NotflixSettingsSection): Int = when (section) {
        NotflixSettingsSection.PROFILE -> R.string.notflix_settings_help_section_profile
        NotflixSettingsSection.PLAYBACK -> R.string.notflix_settings_help_section_playback
        NotflixSettingsSection.SUBTITLES -> R.string.notflix_settings_help_section_subtitles
        NotflixSettingsSection.HOME -> R.string.notflix_settings_help_section_home
        NotflixSettingsSection.LAUNCHER -> R.string.notflix_settings_help_section_launcher
        NotflixSettingsSection.ACCOUNTS -> R.string.notflix_settings_help_section_accounts
        NotflixSettingsSection.ADDONS -> R.string.notflix_settings_help_section_addons
        NotflixSettingsSection.SYSTEM -> R.string.notflix_settings_help_section_system
    }

    @StringRes
    fun helpResFor(settingId: String?): Int? {
        val id = settingId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return when {
            id == "navigate.PROFILE" -> R.string.notflix_settings_help_section_profile
            id == "navigate.PLAYBACK" -> R.string.notflix_settings_help_section_playback
            id == "navigate.SUBTITLES" -> R.string.notflix_settings_help_section_subtitles
            id == "navigate.HOME" -> R.string.notflix_settings_help_section_home
            id == "navigate.LAUNCHER" -> R.string.notflix_settings_help_section_launcher
            id == "navigate.ACCOUNTS" -> R.string.notflix_settings_help_section_accounts
            id == "navigate.ADDONS" -> R.string.notflix_settings_help_section_addons
            id == "navigate.SYSTEM" -> R.string.notflix_settings_help_section_system
            id.endsWith("_ADVANCED") -> R.string.notflix_settings_help_advanced
            id == "navigate.UP_NEXT" || id.contains("auto_play_next", ignoreCase = true) -> R.string.notflix_settings_help_up_next
            id == "navigate.SKIP" || id.contains("skip_intro", ignoreCase = true) -> R.string.notflix_settings_help_skip
            id == "navigate.P2P" || id.contains("p2p", ignoreCase = true) || id.contains("torrent", ignoreCase = true) -> R.string.notflix_settings_help_p2p
            id == "navigate.BUFFER" || id.contains("buffer", ignoreCase = true) -> R.string.notflix_settings_help_buffer
            id == "navigate.TRAILERS" || id.contains("trailer", ignoreCase = true) -> R.string.notflix_settings_help_trailers
            id == "navigate.CUSTOM_POSTERS" || id.contains("poster", ignoreCase = true) -> R.string.notflix_settings_help_custom_posters
            id == "experience_mode" || id == "navigate.EXPERIENCE" -> R.string.notflix_settings_help_experience
            id.contains("direct_play", ignoreCase = true) || id.contains("directPlay", ignoreCase = true) -> R.string.notflix_settings_help_direct_play
            id == "navigate.SOURCES" || id.contains("priority", ignoreCase = true) -> R.string.notflix_settings_help_priority
            else -> null
        }
    }

    fun resolveEntry(
        id: String,
        title: String,
        subtitle: String?,
        curatedDescription: String?
    ): NotflixSettingsHelpEntry? {
        val body = curatedDescription?.trim()?.takeIf { it.isNotEmpty() }
            ?: subtitle?.trim()?.takeIf { it.isNotEmpty() }
            ?: return null
        val heading = title.trim().takeIf { it.isNotEmpty() } ?: return null
        return NotflixSettingsHelpEntry(id = id, title = heading, description = body)
    }
}

@Composable
internal fun NotflixSettingsHelpPanel(
    state: NotflixSettingsHelpState,
    modifier: Modifier = Modifier
) {
    val entry = state.focused
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .padding(top = 42.dp)
            .testTag("notflix-settings-help-panel"),
        contentAlignment = Alignment.TopStart
    ) {
        Crossfade(
            targetState = entry,
            animationSpec = tween(durationMillis = 140),
            label = "notflix-settings-help"
        ) { current ->
            if (current != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF141416), shape)
                        .border(1.dp, Color.White.copy(alpha = 0.08f), shape)
                        .padding(horizontal = 18.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(28.dp)
                            .height(3.dp)
                            .background(Spec.Accent, RoundedCornerShape(2.dp))
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null,
                            tint = Spec.Secondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = stringResource(R.string.notflix_settings_help_kicker),
                            color = Spec.Secondary,
                            fontFamily = Spec.BodyFont,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(
                        text = current.title,
                        color = Spec.Text,
                        fontFamily = Spec.BodyFont,
                        fontSize = 17.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = current.description,
                        color = Spec.Secondary,
                        fontFamily = Spec.BodyFont,
                        fontSize = 14.sp,
                        lineHeight = 20.sp
                    )
                }
            }
        }
    }
}
