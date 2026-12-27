package com.nuvio.tv.mobile

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import com.nuvio.tv.livetv.ui.PanelControl
import com.nuvio.tv.livetv.ui.spokenTap

/** What a finger does on Live TV's play bar ([com.nuvio.tv.livetv.ui.ModernPlayBar]); null on a TV, whose remote moves a highlight. */
internal class PlayBarTouch(
    val onControl: (PanelControl) -> Unit,
    /** Moves by this many milliseconds; null where the timeline can't be moved. */
    val onSeekBy: ((Long) -> Unit)?,
    val onOpenRow: () -> Unit,
    /** A tile of Quick Channels: 0 is TV Guide, then the channels or games, then Clear. */
    val onRowTile: (Int) -> Unit,
    val onRowList: (String) -> Unit,
)

/** [content] as something a finger presses (and TalkBack names); just [content] when [onTap] is null. */
@Composable
internal fun MobilePressable(onTap: (() -> Unit)?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    if (onTap == null) content() else Box(modifier.mobileTap(onClick = onTap).spokenTap(Role.Button, onTap = onTap)) { content() }
}
