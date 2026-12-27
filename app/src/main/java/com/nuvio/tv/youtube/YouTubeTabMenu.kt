package com.nuvio.tv.youtube

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.AppMoveState
import com.nuvio.tv.ui.components.NuvioMenuDialog
import com.nuvio.tv.ui.components.NuvioMenuRow
import com.nuvio.tv.ui.components.appMoveKeys
import com.nuvio.tv.ui.theme.NuvioStrokes
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * Holding OK on a nuTube tab opens its menu: Move and Hide. Move works as on the Apps row and in the side
 * menu: it picks the tab up, Left and Right carry it along the strip, and OK or Back puts it down. The order
 * is the one in Settings › nuTube › Visible Tabs ([YouTubeSettings.setTabOrder]).
 */
@Composable
internal fun YouTubeTabMenu(
    tab: YtTab,
    showing: List<YtTab>,
    move: AppMoveState,
    onHidden: (List<YtTab>) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    NuvioMenuDialog(title = stringResource(tab.titleRes), onDismiss = onDismiss) {
        NuvioMenuRow(
            stringResource(R.string.app_action_move),
            enabled = showing.size > 1,
            onClick = {
                onDismiss()
                move.pickUp(tab.name)
                Toast.makeText(context, com.nuvio.tv.mobile.touchHint(R.string.nutube_tab_move_hint, R.string.mobile_move_hint_touch), Toast.LENGTH_SHORT).show()
            }
        )
        NuvioMenuRow(
            stringResource(R.string.nutube_tab_hide),
            enabled = showing.size > 1,
            description = stringResource(R.string.nutube_tab_hide_description),
            onClick = {
                onDismiss()
                hideTabFromStrip(context, tab, showing)?.let(onHidden)
            }
        )
    }
}

/**
 * For a tab's modifier: while [tab] is carried it gets the moving outline and the D-pad steps it along the
 * strip; [onMoved] gets the tabs now showing.
 */
@Composable
internal fun Modifier.youTubeTabCarried(
    tab: YtTab,
    showing: List<YtTab>,
    move: AppMoveState,
    onMoved: (List<YtTab>) -> Unit
): Modifier {
    if (move.carrying != tab.name) return this
    val context = LocalContext.current
    return this
        .border(NuvioStrokes.tokens.heavy, NuvioTheme.colors.Secondary, RoundedCornerShape(percent = 50))
        .appMoveKeys(move) { step -> moveTabInStrip(context, tab, step, showing)?.let(onMoved) }
}

/** Puts [tab] just before (or after) the tab next to it in the strip, so hidden tabs are stepped over. */
private fun moveTabInStrip(context: Context, tab: YtTab, step: Int, showing: List<YtTab>): List<YtTab>? {
    val at = showing.indexOf(tab)
    val neighbour = showing.getOrNull(at + step) ?: return null
    val order = YouTubeSettings.tabOrder(context).toMutableList()
    order.remove(tab)
    val n = order.indexOf(neighbour)
    order.add(if (step < 0) n else n + 1, tab)
    YouTubeSettings.setTabOrder(context, order)
    return YouTubeSettings.visibleTabs(context)
}
