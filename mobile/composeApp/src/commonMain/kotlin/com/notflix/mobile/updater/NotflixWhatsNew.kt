package com.notflix.mobile.updater

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.notflix.mobile.appearance.NotflixColors
import com.notflix.mobile.shell.NotflixFullScreen
import com.notflix.mobile.streams.NotflixProfileStorage
import com.nuvio.app.core.build.AppVersionConfig
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.notflix_tv_whats_new_ack
import nuvio.composeapp.generated.resources.notflix_tv_whats_new_items
import nuvio.composeapp.generated.resources.notflix_tv_whats_new_title
import nuvio.composeapp.generated.resources.notflix_tv_whats_new_version
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource

/** What to do with the device's last seen version; 0 means it has none yet (the TV's M58). */
internal enum class NotflixWhatsNewAction { NOTHING, MARK_SEEN, SHOW }

/** The TV's `notflixWhatsNewAction`. */
internal fun notflixWhatsNewAction(
    lastSeenVersionCode: Int,
    currentVersionCode: Int,
    items: List<String>,
    enabled: Boolean = true,
    handled: Boolean = false,
    /** The app was updated over an older one (first install time differs from last update time). */
    updatedInstall: Boolean = false,
): NotflixWhatsNewAction {
    if (handled || currentVersionCode <= 0) return NotflixWhatsNewAction.NOTHING
    // A new install stores its version even with nothing to announce; an update over a build that
    // never stored one still shows the notes once.
    if (lastSeenVersionCode <= 0 && !updatedInstall) return NotflixWhatsNewAction.MARK_SEEN
    if (!enabled || items.none { it.isNotBlank() }) return NotflixWhatsNewAction.NOTHING
    return if (lastSeenVersionCode <= 0 || currentVersionCode > lastSeenVersionCode) NotflixWhatsNewAction.SHOW
    else NotflixWhatsNewAction.NOTHING
}

/** True when this install updated an older one. */
internal expect fun notflixUpdatedInstall(): Boolean

internal object NotflixWhatsNewStore {
    /** The TV's `AppOnboardingDataStore` key; per device (outside the profile slots). */
    const val KEY = "notflix_whats_new_version_code"
    private const val DEVICE_SLOT = 0

    fun lastSeen(): Int = runCatching { NotflixProfileStorage.loadInt(DEVICE_SLOT, KEY) }.getOrNull() ?: 0
    fun markSeen(version: Int) {
        runCatching { NotflixProfileStorage.saveInt(DEVICE_SLOT, KEY, version) }
    }
}

/**
 * Automatic «What's new» after an update, once per version, from the Notflix Home. On the phone it
 * is its own screen (promoter's rule: screens, not pop-ups); the TV shows a centred panel.
 */
@Composable
internal fun NotflixWhatsNewHost(enabled: Boolean) {
    val current = AppVersionConfig.VERSION_CODE
    val items = stringArrayResource(Res.array.notflix_tv_whats_new_items)
    var visible by rememberSaveable { mutableStateOf(false) }
    var handled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(enabled, items) {
        when (notflixWhatsNewAction(NotflixWhatsNewStore.lastSeen(), current, items, enabled, handled, notflixUpdatedInstall())) {
            NotflixWhatsNewAction.SHOW -> { visible = true; handled = true; NotflixWhatsNewStore.markSeen(current) }
            NotflixWhatsNewAction.MARK_SEEN -> { handled = true; NotflixWhatsNewStore.markSeen(current) }
            NotflixWhatsNewAction.NOTHING -> Unit
        }
    }
    if (visible) NotflixWhatsNewScreen(AppVersionConfig.VERSION_NAME, items) { visible = false }
}

@Composable
internal fun NotflixWhatsNewScreen(versionName: String, items: List<String>, onDismiss: () -> Unit) {
    NotflixFullScreen(title = stringResource(Res.string.notflix_tv_whats_new_title), onBack = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp).testTag("notflix-whats-new"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(Res.string.notflix_tv_whats_new_version, versionName), color = NotflixColors.Secondary, fontSize = 13.sp)
            items.filter { it.isNotBlank() }.forEach { item ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("•", color = NotflixColors.Accent, fontSize = 15.sp)
                    Text(item, color = NotflixColors.Text, fontSize = 14.sp, lineHeight = 20.sp)
                }
            }
            Box(
                Modifier.padding(top = 12.dp).fillMaxWidth().height(46.dp).clip(RoundedCornerShape(6.dp))
                    .background(NotflixColors.Text).clickable(role = Role.Button, onClick = onDismiss).testTag("notflix-whats-new-ack"),
                contentAlignment = Alignment.Center,
            ) { Text(stringResource(Res.string.notflix_tv_whats_new_ack), color = Color.Black, fontWeight = FontWeight.Bold) }
        }
    }
}
