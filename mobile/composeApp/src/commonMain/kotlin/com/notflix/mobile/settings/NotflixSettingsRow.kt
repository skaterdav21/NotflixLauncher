package com.notflix.mobile.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.notflix_settings_help_button
import org.jetbrains.compose.resources.stringResource
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Moving focus must not rebuild the page. Only its saved-state snapshot is observable. */
internal class NotflixSettingsFocusMemory {
    val rows = mutableMapOf<String, String>()
    val requesters = mutableMapOf<Pair<String, String>, FocusRequester>()
    fun restore(route: String) {
        val row = rows[route] ?: return
        requesters[route to row]?.let { runCatching { it.requestFocus() } }
    }
    companion object {
        val Saver = mapSaver<NotflixSettingsFocusMemory>(save = { it.rows }, restore = { saved ->
            NotflixSettingsFocusMemory().also { memory -> saved.forEach { (key, value) -> memory.rows[key] = value as String } }
        })
    }
}

@Composable
internal fun NotflixSettingsRow(title: String, value: String?, enabled: Boolean,
    id: String?, trailing: (@Composable RowScope.() -> Unit)?, selected: Boolean = false, onClick: () -> Unit) {
    val frame = LocalNotflixSettingsFrame.current!!
    val route = frame.route
    val row = id ?: title
    val requester = remember { FocusRequester() }
    DisposableEffect(frame, route, row, requester, enabled) {
        if (enabled) frame.focus.requesters[route to row] = requester
        onDispose {
            if (frame.focus.requesters[route to row] === requester) frame.focus.requesters.remove(route to row)
        }
    }
    LaunchedEffect(route, row, enabled, frame.active) {
        withFrameNanos { }
        if (enabled && frame.active && frame.openLayers == 0 && frame.route == route && frame.focus.rows[route] == row) requester.requestFocus()
    }
    Column(
        Modifier.fillMaxWidth().testTag("setting.${id ?: title}")
            .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = .16f) else Color.Transparent, RoundedCornerShape(8.dp))
            .semantics { if (id?.startsWith("sidebar.") == true) this.selected = selected }
            .focusRequester(requester)
            .onFocusChanged { if (it.hasFocus) frame.focus.rows[route] = row }
            .clickable(enabled = enabled, role = Role.Button) {
                frame.focus.rows[route] = row
                onClick()
            }
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else .45f))
            val helpRes = remember(id) { NotflixSettingsHelpRegistry.helpResFor(id) }
            if (helpRes != null) {
                val helpText = stringResource(helpRes)
                IconButton(
                    onClick = { frame.helpSheet = NotflixSettingsHelpEntry(row, title, helpText) },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = stringResource(Res.string.notflix_settings_help_button),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            trailing?.invoke(this)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
        if (!value.isNullOrBlank()) Text(value, Modifier.fillMaxWidth(),
            maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else .45f))
    }
}
