package com.nuvio.tv.ui.screens.party

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.party.ActiveParty
import com.nuvio.tv.core.party.PARTY_CODE_LENGTH
import com.nuvio.tv.core.party.PartyMedia
import com.nuvio.tv.core.party.PartyPreview
import com.nuvio.tv.core.party.PartyRepository
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.screens.settings.SettingsActionRow
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Watch Party inside the gear panel: everything [PartyScreen] does, in the panel's width. Entering a code joins the
 * party; in a party it shows the code, who's there and the host's settings. [onWatch] opens what the party watches.
 */
@Composable
internal fun PartyDrawerContent(
    onWatch: (ActiveParty) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PartyViewModel = hiltViewModel(),
) {
    val repository = viewModel.party
    val state by repository.state.collectAsStateWithLifecycle()
    val party = state.party
    var joined by remember { mutableStateOf<ActiveParty?>(null) }
    // The code page stays until its join is done, though the party is there a moment before.
    var joining by remember { mutableStateOf(party == null) }
    LaunchedEffect(party == null) { if (party == null) joining = true }
    // Nuvio's own screen checks this too, but may not have been opened yet since the TV started.
    LaunchedEffect(repository) { repository.refreshAvailability() }
    LaunchedEffect(joined) {
        if (joined == null) return@LaunchedEffect
        delay(1600)
        joined = null
        repository.state.value.party?.let(onWatch)
    }

    Column(modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
        Text(
            stringResource(R.string.party_title),
            style = MaterialTheme.typography.headlineSmall,
            color = NuvioTheme.colors.TextPrimary,
        )
        val justJoined = joined
        when {
            justJoined != null -> FocusHolder(Modifier.weight(1f)) { JoinedContent(party ?: justJoined) }
            party != null && !joining -> DrawerParty(repository, party, onWatch)
            else -> DrawerJoin(repository, busy = state.busy, onJoined = { joining = false; joined = it })
        }
    }
}

/** Takes the highlight where there's nothing to press, so the panel still gets the remote's keys. */
@Composable
private fun FocusHolder(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocusAfterFrames() }
    Box(modifier.focusRequester(focus).focusable()) { content() }
}

@Composable
private fun DrawerJoin(repository: PartyRepository, busy: Boolean, onJoined: (ActiveParty) -> Unit) {
    val join = rememberPartyJoinState(repository, initialCode = "", onJoined = onJoined)
    val blocked = join.blockedError
    if (blocked != null) {
        FocusHolder { PartyNote(stringResource(blocked.messageRes)) }
        return
    }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
        val preview = join.preview
        val media = preview?.media
        if (media != null) {
            DrawerPreview(preview, media)
        } else {
            Text(
                stringResource(R.string.party_join_description),
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextSecondary,
            )
        }
        CodeSlots(
            code = join.code,
            activeIndex = if (busy) null else join.code.length.coerceAtMost(PARTY_CODE_LENGTH - 1),
            modifier = Modifier.graphicsLayer { translationX = join.shake.value.dp.toPx() },
        )
        // One line for both, so the keypad doesn't jump.
        val error = join.error
        Text(
            stringResource(error?.messageRes ?: R.string.party_host_hint),
            style = MaterialTheme.typography.bodySmall,
            color = if (error != null) NuvioTheme.colors.Error else NuvioTheme.colors.TextTertiary,
        )
        PartyJoinKeypad(join, busy = busy, keyHeight = 38.dp)
        ExperimentalNote()
    }
}

@Composable
private fun DrawerPreview(preview: PartyPreview, media: PartyMedia) {
    Column(verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)) {
        DrawerMediaTitle(media)
        Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            preview.host?.let { host ->
                PartyAvatar(member = host, size = 24.dp)
                Text(
                    stringResource(R.string.party_hosted_by, host.displayName),
                    modifier = Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.bodySmall,
                    color = NuvioTheme.colors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                stringResource(R.string.party_seats, preview.members, preview.maxMembers),
                style = MaterialTheme.typography.bodySmall,
                color = NuvioTheme.colors.TextTertiary,
            )
        }
    }
}

@Composable
private fun DrawerMediaTitle(media: PartyMedia) {
    Text(
        media.displayTitle(),
        style = MaterialTheme.typography.titleMedium,
        color = NuvioTheme.colors.TextPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun DrawerParty(repository: PartyRepository, party: ActiveParty, onWatch: (ActiveParty) -> Unit) {
    val watchFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    LaunchedEffect(Unit) { watchFocus.requestFocusAfterFrames() }

    DrawerMediaTitle(party.media)
    CodeSection(code = party.code, connected = party.connected, slotHeight = 40.dp)
    Column(Modifier.fillMaxWidth().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
        SettingsActionRow(
            title = stringResource(R.string.party_watch_with_party),
            subtitle = null,
            onClick = { onWatch(party) },
            leadingIcon = Icons.Rounded.PlayArrow,
            modifier = Modifier.focusRequester(watchFocus),
        )
        MembersSection(
            party = party,
            ringColor = NuvioTheme.colors.BackgroundElevated,
            onRemove = { member -> repository.removeMember(member.id) },
        )
        if (party.isHost) {
            HostSettings(party = party, onHostOnlyChange = repository::setHostOnly, onSharingChange = repository::setSharing)
        } else if (party.hostOnly) {
            HostOnlyNote()
        }
        // The note under the last row can't take the highlight: scroll it into view with the rows above it.
        Box(Modifier.onFocusChanged { if (it.hasFocus) scope.launch { scroll.animateScrollTo(scroll.maxValue) } }) {
            PartyActions(party = party, onLeave = repository::leave, onEnd = repository::end)
        }
    }
}
