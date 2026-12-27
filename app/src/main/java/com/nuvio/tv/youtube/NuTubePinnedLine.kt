package com.nuvio.tv.youtube

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioTheme

/** The Pinned line, between the tabs and the cards: channels pinned from their page, playlists from their card's menu. */
@Composable
internal fun NuTubePinnedLine(
    channels: List<NuTubePinnedChannels.Pin>,
    playlists: List<Pair<String, String>>,
    /** On the line's first chip. */
    firstFocus: FocusRequester,
    upFocus: FocusRequester?,
    downFocus: FocusRequester?,
    onDown: () -> Unit,
    onUnpinChannel: (NuTubePinnedChannels.Pin) -> Unit,
    onOpenChannel: (NuTubePinnedChannels.Pin) -> Unit,
    onOpenPlaylist: (id: String, title: String) -> Unit
) {
    LazyRow(
        Modifier.padding(bottom = HEADER_GAP),
        contentPadding = PaddingValues(horizontal = CARD_EDGE),
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        item {
            Icon(
                Icons.Default.PushPin,
                contentDescription = stringResource(R.string.nutube_pinned),
                tint = NuvioTheme.colors.TextSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
        items(channels, key = { "c:" + it.id }) { pin ->
            TabChip(
                pin.name,
                selected = false,
                focusRequester = if (pin == channels.first()) firstFocus else null,
                upFocusRequester = upFocus,
                downFocusRequester = downFocus,
                onDownKey = onDown,
                onLongClick = { onUnpinChannel(pin) },
                lift = false,
                second = true
            ) { onOpenChannel(pin) }
        }
        items(playlists) { (id, title) ->
            TabChip(
                title,
                selected = false,
                focusRequester = if (channels.isEmpty() && id == playlists.first().first) firstFocus else null,
                upFocusRequester = upFocus,
                downFocusRequester = downFocus,
                onDownKey = onDown,
                lift = false,
                second = true
            ) { onOpenPlaylist(id, title) }
        }
    }
}
