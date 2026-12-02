package com.notflix.mobile.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notflix.mobile.appearance.isNotflixAppearance
import com.notflix.mobile.settings.OrderedPicker
import com.notflix.mobile.shell.NotflixFullScreen
import com.notflix.mobile.shell.NotflixEditorDraft
import com.notflix.mobile.shell.NotflixOpenScreens
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.settings.SettingsNavigationRow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_player_speed
import nuvio.composeapp.generated.resources.notflix_player_button_tv_only
import nuvio.composeapp.generated.resources.notflix_tv_cd_aspect_ratio
import nuvio.composeapp.generated.resources.notflix_tv_cd_episodes
import nuvio.composeapp.generated.resources.notflix_tv_cd_notflix_sharpen_off
import nuvio.composeapp.generated.resources.notflix_tv_cd_open_external_player
import nuvio.composeapp.generated.resources.notflix_tv_cd_sources
import nuvio.composeapp.generated.resources.notflix_tv_cd_stream_info
import nuvio.composeapp.generated.resources.notflix_tv_cd_switch_player_engine
import nuvio.composeapp.generated.resources.notflix_tv_next_episode_label
import nuvio.composeapp.generated.resources.notflix_tv_party_title
import nuvio.composeapp.generated.resources.notflix_tv_player_audio_subtitles
import nuvio.composeapp.generated.resources.notflix_tv_player_buttons
import nuvio.composeapp.generated.resources.notflix_tv_player_buttons_help
import nuvio.composeapp.generated.resources.notflix_tv_player_chapters
import nuvio.composeapp.generated.resources.notflix_tv_player_more
import nuvio.composeapp.generated.resources.notflix_tv_player_report_issue
import nuvio.composeapp.generated.resources.notflix_tv_player_row_order
import nuvio.composeapp.generated.resources.notflix_tv_skip_intro
import nuvio.composeapp.generated.resources.notflix_tv_subtitle_reset_defaults
import org.jetbrains.compose.resources.stringResource

/**
 * The player's buttons in the order the profile chose (and the rest behind «More»). With the Nuvio
 * appearance, or when nothing was chosen yet on this phone, the row is NuvioMobile's own (5 and a chevron).
 */
@Composable
fun <T : Any> arrangePlayerActions(items: List<T>, idOf: (T) -> String?): Pair<List<T>, Int> {
    if (!isNotflixAppearance) return items to 5
    val profile by ProfileRepository.state.collectAsStateWithLifecycle()
    val revision by NotflixPlayerButtonsRepository.revision.collectAsStateWithLifecycle()
    val profileId = profile.activeProfile?.profileIndex ?: ProfileRepository.activeProfileId
    val ids = remember(revision, profileId) { NotflixPlayerButtonsRepository.ids(profileId) }
    return NotflixPlayerActions.arrange(items, ids, idOf)
}

/** A player button with its text under the icon, as in the reference app. */
@Composable
fun NotflixLabeledPlayerAction(
    label: String,
    onClick: () -> Unit,
    icon: ImageVector?,
    painter: Painter?,
    iconSize: Dp,
    tint: Color,
) {
    Column(
        modifier = Modifier
            .widthIn(min = 64.dp)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        val size = if (iconSize > 28.dp) 28.dp else iconSize
        if (painter != null) {
            Icon(painter, null, tint = tint, modifier = Modifier.size(size))
        } else if (icon != null) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(size))
        }
        Text(
            text = label,
            color = tint.copy(alpha = 0.9f),
            fontSize = 11.sp,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun NotflixPlayerAction.label(): String = when (this) {
    NotflixPlayerAction.AUDIO_SUBTITLES -> stringResource(Res.string.notflix_tv_player_audio_subtitles)
    NotflixPlayerAction.EPISODES -> stringResource(Res.string.notflix_tv_cd_episodes)
    NotflixPlayerAction.NEXT_EPISODE -> stringResource(Res.string.notflix_tv_next_episode_label)
    NotflixPlayerAction.SPEED -> stringResource(Res.string.compose_player_speed)
    NotflixPlayerAction.SOURCES -> stringResource(Res.string.notflix_tv_cd_sources)
    NotflixPlayerAction.ASPECT -> stringResource(Res.string.notflix_tv_cd_aspect_ratio)
    NotflixPlayerAction.STREAM_INFO -> stringResource(Res.string.notflix_tv_cd_stream_info)
    NotflixPlayerAction.CHAPTERS -> stringResource(Res.string.notflix_tv_player_chapters)
    NotflixPlayerAction.SKIP_SEGMENT -> stringResource(Res.string.notflix_tv_skip_intro)
    NotflixPlayerAction.SHARPEN -> stringResource(Res.string.notflix_tv_cd_notflix_sharpen_off)
    NotflixPlayerAction.PARTY -> stringResource(Res.string.notflix_tv_party_title)
    NotflixPlayerAction.ENGINE -> stringResource(Res.string.notflix_tv_cd_switch_player_engine)
    NotflixPlayerAction.EXTERNAL -> stringResource(Res.string.notflix_tv_cd_open_external_player)
    NotflixPlayerAction.REPORT -> stringResource(Res.string.notflix_tv_player_report_issue)
    NotflixPlayerAction.MORE -> stringResource(Res.string.notflix_tv_player_more)
}

/** Settings row «Player buttons» (shows how many are chosen; More is always there). */
@Composable
internal fun NotflixPlayerButtonsRow(isTablet: Boolean, onClick: () -> Unit) {
    val profile by ProfileRepository.state.collectAsStateWithLifecycle()
    val revision by NotflixPlayerButtonsRepository.revision.collectAsStateWithLifecycle()
    val profileId = profile.activeProfile?.profileIndex ?: ProfileRepository.activeProfileId
    val count = remember(revision, profileId) { NotflixPlayerButtonsRepository.ids(profileId).size }
    SettingsNavigationRow(
        title = stringResource(Res.string.notflix_tv_player_buttons),
        description = (count + 1).toString(),
        isTablet = isTablet,
        onClick = onClick,
    )
}

/**
 * Chooses and orders the player buttons (up to 5; More stays last). The saved list is the TV's
 * `notflix_player_buttons`: buttons that make no sense on the phone are marked, kept and not drawn.
 */
@Composable
internal fun NotflixPlayerButtonsDialog(onDismiss: () -> Unit) {
    val profile by ProfileRepository.state.collectAsStateWithLifecycle()
    val profileId = profile.activeProfile?.profileIndex ?: ProfileRepository.activeProfileId
    val draft = remember(profile) {
        NotflixOpenScreens.buttonsDraft?.takeIf { it.isCurrent() } ?: NotflixEditorDraft(
            NotflixPlayerButtonsRepository.ids(profileId),
        ).also { NotflixOpenScreens.buttonsDraft = it }
    }
    var working by draft::working
    val tvOnly = stringResource(Res.string.notflix_player_button_tv_only)
    val labels = NotflixPlayerActions.configurable.associate { action ->
        action.id to (action.label() + if (action.id in NotflixPlayerActions.notOnPhone) " ($tvOnly)" else "")
    }
    // A screen of its own; going back saves, like the TV's side panel.
    NotflixFullScreen(
        title = stringResource(Res.string.notflix_tv_player_buttons),
        onBack = {
            if (draft.isCurrent() && working != draft.initial) NotflixPlayerButtonsRepository.save(working, draft.profileId)
            if (NotflixOpenScreens.buttonsDraft === draft) NotflixOpenScreens.buttonsDraft = null
            onDismiss()
        },
    ) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                stringResource(Res.string.notflix_tv_player_buttons_help, NotflixPlayerActions.MAX_SELECTED),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OrderedPicker(
                title = stringResource(Res.string.notflix_tv_player_row_order),
                hint = null,
                all = NotflixPlayerActions.configurable.map { it.id },
                selected = working,
                label = { labels.getValue(it) },
                onChange = { working = NotflixPlayerActions.normalize(it) },
                max = NotflixPlayerActions.MAX_SELECTED,
            )
            Text(
                NotflixPlayerAction.MORE.label(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            androidx.compose.material3.TextButton(onClick = { working = NotflixPlayerActions.defaults }) {
                Text(stringResource(Res.string.notflix_tv_subtitle_reset_defaults))
            }
        }
    }
}
