package com.nuvio.tv.launcher

import android.content.Context
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.livetv.ui.focusedTextColor
import com.nuvio.tv.livetv.ui.liveCellColors
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.components.appMenuButtonColors
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A pinned app's name in the side menu only (Menu & Features → Pages → the pencil), so a long name such as
 * "Send files to TV" can be shortened there without renaming the app everywhere. Kept on this device.
 */
object LauncherMenuNames {
    private const val PREFS = "launcher_menu_names"

    @Volatile private var loaded = false
    private val _names = MutableStateFlow<Map<String, String>>(emptyMap())

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Settings Sync wrote this from another TV: read it again. */
    fun reload(context: Context) { loaded = false; names(context) }

    /** Package name to its menu name. */
    fun names(context: Context): StateFlow<Map<String, String>> {
        if (!loaded) synchronized(this) {
            if (!loaded) {
                _names.value = prefs(context).all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()
                loaded = true
            }
        }
        return _names.asStateFlow()
    }

    /** [name] blank or null goes back to the app's own name. */
    fun set(context: Context, packageName: String, name: String?) {
        names(context)
        val clean = name?.trim()?.takeIf { it.isNotEmpty() }
        val edit = prefs(context).edit()
        if (clean == null) edit.remove(packageName) else edit.putString(packageName, clean)
        edit.apply()
        _names.value = if (clean == null) _names.value - packageName else _names.value + (packageName to clean)
    }
}

/** Menu & Features → Pages: the pencil beside a pinned app, which renames it in the side menu. */
@Composable
fun MenuNameButton(id: String, pages: PinnedPages) {
    var editing by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val colors = liveCellColors(focused, Color.White.copy(alpha = 0.08f))
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier
            .size(46.dp)
            .clip(shape)
            .background(colors.background)
            .border(if (focused) 2.dp else 0.dp, colors.border, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { editing = true },
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.launcher_mx_menu_rename_a11y), tint = focusedTextColor(focused), modifier = Modifier.size(20.dp))
    }
    if (editing) MenuNameDialog(pages.name(id), onSave = { pages.rename(id, it) }, onDismiss = { editing = false })
}

/** Like the Apps rename: a text box with the menu name; Save keeps it, Reset goes back to the app's name. */
@Composable
private fun MenuNameDialog(current: String, onSave: (String?) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(current) }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
    NuvioDialog(onDismiss = onDismiss, title = stringResource(R.string.launcher_mx_menu_name_title), width = 460.dp) {
        androidx.compose.foundation.text.BasicTextField(
            value = text,
            onValueChange = { text = it.take(24) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = NuvioTheme.colors.TextPrimary),
            cursorBrush = SolidColor(NuvioTheme.colors.TextPrimary),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onSave(text); onDismiss() }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(field)
                .clip(RoundedCornerShape(10.dp))
                .background(NuvioTheme.colors.BackgroundCard)
                .padding(14.dp)
        )
        DialogButton(stringResource(R.string.launcher_mx_save)) { onSave(text); onDismiss() }
        DialogButton(stringResource(R.string.launcher_mx_use_app_name)) { onSave(null); onDismiss() }
        DialogButton(stringResource(R.string.launcher_mx_close), onDismiss)
    }
}

@Composable
private fun DialogButton(text: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth(), colors = appMenuButtonColors()) { Text(text) }
}
