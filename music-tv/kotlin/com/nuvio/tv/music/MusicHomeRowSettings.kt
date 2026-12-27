package com.nuvio.tv.music

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.livetv.mui.MuiItem
import com.nuvio.tv.livetv.mui.MuiReorderMenu
import com.nuvio.tv.mobile.rememberIsPhoneDevice

/**
 * The rows of Music's Home: pin your library, and each row in its order. On a TV Left/Right moves a row and OK shows
 * or hides it; on a phone a tap opens a menu with the same choices.
 */
@Composable
internal fun MusicHomeRowSettings(
    profile: Int,
    choice: @Composable (String, String?, List<String>, Int, (Int) -> Unit) -> Unit,
    action: @Composable (String, String?, String?, Modifier, () -> Unit) -> Unit,
    group: @Composable (String, @Composable ColumnScope.() -> Unit) -> Unit,
) {
    val context = LocalContext.current
    LaunchedEffect(profile) {
        MusicHomeRows.init(context)
        MusicHomeRows.useProfile(profile)
    }
    val config by MusicHomeRows.config.collectAsState()
    val phone = rememberIsPhoneDevice()
    var editing by remember(profile) { mutableStateOf<MusicHomeRow?>(null) }

    group(stringResource(R.string.music_mx_h_home)) {
        choice(
            stringResource(R.string.music_settings_pin_library), stringResource(R.string.music_settings_pin_library_detail),
            listOf(stringResource(R.string.music_mx_off), stringResource(R.string.music_mx_on)), if (config.pinLibrary) 1 else 0,
            { MusicHomeRows.setPinLibrary(it == 1) }
        )
        config.order.forEachIndexed { index, row ->
            // Keyed, so the focus goes along with a row that moves.
            key(row.id) {
                val keys = Modifier.onPreviewKeyEvent { event ->
                    val step = when (event.key) {
                        Key.DirectionLeft -> -1
                        Key.DirectionRight -> 1
                        else -> return@onPreviewKeyEvent false
                    }
                    // At either end the key does nothing, so holding it never leaves the list.
                    if (event.type == KeyEventType.KeyDown) MusicHomeRows.move(row, step)
                    true
                }
                action(
                    stringResource(row.labelRes),
                    if (phone) null else stringResource(R.string.music_settings_home_rows_detail),
                    if (row in config.hidden) stringResource(R.string.music_settings_row_hidden)
                    else stringResource(R.string.music_settings_row_position, index + 1, config.order.size),
                    if (phone) Modifier else keys,
                ) { if (phone) editing = row else MusicHomeRows.toggleHidden(row) }
            }
        }
        action(
            stringResource(R.string.music_settings_reset_rows), stringResource(R.string.music_settings_reset_rows_detail),
            null, Modifier,
        ) { MusicHomeRows.reset() }
    }

    editing?.let { row ->
        val hidden = row in config.hidden
        val index = config.position(row)
        MuiReorderMenu(
            title = stringResource(row.labelRes),
            subtitle = stringResource(R.string.music_settings_row_position, index + 1, config.order.size),
            backLabel = stringResource(R.string.cd_move_up),
            forwardLabel = stringResource(R.string.cd_move_down),
            canBack = index > 0,
            canForward = index < config.order.lastIndex,
            onMove = { MusicHomeRows.move(row, it) },
            onClose = { editing = null },
            extra = listOf(
                MuiItem(
                    stringResource(if (hidden) R.string.launcher_settings_show else R.string.launcher_settings_hide),
                    icon = if (hidden) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                ) { MusicHomeRows.toggleHidden(row) }
            ),
        )
    }
}
