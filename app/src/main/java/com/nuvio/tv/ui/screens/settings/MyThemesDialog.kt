package com.nuvio.tv.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.mobile.MobileTouchDialog
import com.nuvio.tv.ui.components.NuvioMenuDialog
import com.nuvio.tv.ui.components.NuvioMenuRow
import com.nuvio.tv.ui.theme.MyTheme

/** Who made it, on its card and in the list. */
@Composable
internal fun MyTheme.madeBy(): String =
    if (theme.author.isEmpty()) stringResource(R.string.my_themes_yours) else stringResource(R.string.my_themes_by, theme.author)

/** The profile's added themes: add one from a phone or computer, or take one out. */
@Composable
internal fun MyThemesDialog(onDismiss: () -> Unit, viewModel: MyThemesViewModel = hiltViewModel()) {
    val themes by viewModel.themes.collectAsStateWithLifecycle()
    val upload by viewModel.upload.collectAsStateWithLifecycle()
    MyThemesMenu(themes ?: return, onAdd = viewModel::open, onRemove = viewModel::remove, onDismiss = onDismiss)
    upload?.let {
        MobileTouchDialog(onDismissRequest = viewModel::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            ThemeUploadPage(it, onClose = viewModel::close)
        }
    }
}

@Composable
internal fun MyThemesMenu(themes: List<MyTheme>, onAdd: () -> Unit, onRemove: (MyTheme) -> Unit, onDismiss: () -> Unit) {
    var removing by remember { mutableStateOf<MyTheme?>(null) }
    NuvioMenuDialog(onDismiss = onDismiss, title = stringResource(R.string.my_themes), subtitle = stringResource(R.string.my_themes_about), suppressFirstKeyUp = false) {
        NuvioMenuRow(stringResource(R.string.my_themes_add), onClick = onAdd)
        themes.forEach { mine ->
            NuvioMenuRow(mine.theme.name, onClick = { removing = mine }, description = mine.madeBy())
        }
    }
    removing?.let { mine ->
        NuvioMenuDialog(onDismiss = { removing = null }, title = mine.theme.name, subtitle = stringResource(R.string.my_themes_remove_about), suppressFirstKeyUp = false) {
            NuvioMenuRow(stringResource(R.string.sub_font_remove, mine.theme.name), onClick = { onRemove(mine); removing = null })
            NuvioMenuRow(stringResource(R.string.action_cancel), onClick = { removing = null })
        }
    }
}
