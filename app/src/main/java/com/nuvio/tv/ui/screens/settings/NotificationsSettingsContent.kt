package com.nuvio.tv.ui.screens.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.alerts.AlertKind
import com.nuvio.tv.alerts.AlertSettings
import com.nuvio.tv.alerts.AlertSources
import com.nuvio.tv.alerts.AlertStore
import com.nuvio.tv.alerts.PhoneAlerts
import com.nuvio.tv.livetv.ui.formatClock
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.youtube.NuTubeAlertFeed
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class NotificationsDialog { CHANNELS, FROM, TO }

/** Settings › Notifications, on a phone or tablet only (alerts/PhoneAlerts.kt). The choices stay on the device. */
@Composable
internal fun NotificationsSettingsContent(initialFocusRequester: FocusRequester? = null) {
    val context = LocalContext.current
    val stored by remember { AlertStore.settings(context) }.collectAsStateWithLifecycle()
    val settings = stored ?: AlertSettings()
    var allowed by remember { mutableStateOf(allowedByAndroid(context)) }
    var dialog by remember { mutableStateOf<NotificationsDialog?>(null) }
    val scoresHidden by produceState(false) { value = runCatching { AlertSources(context).sportsSettings().hideScores }.getOrDefault(false) }
    fun change(edit: (AlertSettings) -> AlertSettings) {
        AlertStore.update(context, edit)
        PhoneAlerts.settingsChanged(context)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = allowedByAndroid(context) }
    // Back from Android's own page.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = allowedByAndroid(context) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
    ) {
        SettingsDetailHeader(stringResource(R.string.notifications_title), stringResource(R.string.alerts_page_sub))
        SettingsGroupCard {
            SettingsToggleRow(
                title = stringResource(R.string.alerts_allow), subtitle = stringResource(R.string.alerts_allow_sub), checked = settings.on,
                onToggle = {
                    val on = !settings.on
                    change { it.copy(on = on, since = if (on) System.currentTimeMillis() else it.since) }
                    if (on && !allowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                },
                modifier = if (initialFocusRequester != null) Modifier.focusRequester(initialFocusRequester) else Modifier
            )
            if (settings.on && !allowed) {
                SettingsActionRow(stringResource(R.string.alerts_blocked), stringResource(R.string.alerts_blocked_sub), onClick = { openAndroidSettings(context) })
            }
        }
        if (!settings.on) return@Column
        SettingsGroupCard(title = stringResource(R.string.alerts_about)) {
            AlertKind.entries.forEach { kind ->
                val hidden = kind == AlertKind.SCORES && scoresHidden
                SettingsToggleRow(
                    title = stringResource(kind.title), subtitle = stringResource(if (hidden) R.string.alerts_scores_hidden else kind.detail),
                    checked = kind in settings.kinds && !hidden, enabled = !hidden,
                    onToggle = { change { it.copy(kinds = if (kind in it.kinds) it.kinds - kind else it.kinds + kind) } }
                )
                if (kind == AlertKind.VIDEOS && kind in settings.kinds) {
                    SettingsActionRow(
                        title = stringResource(R.string.alerts_channels), subtitle = stringResource(R.string.alerts_channels_sub),
                        value = if (settings.channels.isEmpty()) stringResource(R.string.iptv_settings_all_channels) else settings.channels.size.toString(),
                        onClick = { dialog = NotificationsDialog.CHANNELS }
                    )
                }
            }
        }
        SettingsGroupCard {
            SettingsToggleRow(
                title = stringResource(R.string.alerts_quiet), subtitle = stringResource(R.string.alerts_quiet_sub), checked = settings.quiet,
                onToggle = { change { it.copy(quiet = !it.quiet) } }
            )
            if (settings.quiet) {
                SettingsActionRow(stringResource(R.string.alerts_quiet_from), null, hourText(context, settings.quietFrom), onClick = { dialog = NotificationsDialog.FROM })
                SettingsActionRow(stringResource(R.string.alerts_quiet_to), null, hourText(context, settings.quietTo), onClick = { dialog = NotificationsDialog.TO })
            }
        }
    }

    when (dialog) {
        NotificationsDialog.CHANNELS -> ChannelsDialog(settings, { picked -> change { it.copy(channels = picked) } }) { dialog = null }
        NotificationsDialog.FROM -> HourDialog(R.string.alerts_quiet_from, settings.quietFrom, { hour -> change { it.copy(quietFrom = hour) } }) { dialog = null }
        NotificationsDialog.TO -> HourDialog(R.string.alerts_quiet_to, settings.quietTo, { hour -> change { it.copy(quietTo = hour) } }) { dialog = null }
        null -> Unit
    }
}

/** The channels subscribed to on nuTube. A picked one stays in the list even when it can't be loaded now. */
@Composable
private fun ChannelsDialog(settings: AlertSettings, onPicked: (Map<String, String>) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var loaded by remember { mutableStateOf(false) }
    var channels by remember { mutableStateOf(settings.channels.toList()) }
    LaunchedEffect(Unit) {
        val list = withContext(Dispatchers.IO) { NuTubeAlertFeed.channels(context) }.orEmpty()
        channels = (list + settings.channels.toList()).distinctBy { it.first }
        loaded = true
    }
    SettingsMultiChoiceDialog(
        title = stringResource(R.string.alerts_channels),
        options = channels.map { (id, name) -> SettingsPickerOption(id, name) },
        selectedValues = settings.channels.keys.toList(),
        onValuesSelected = { ids ->
            onPicked(channels.filter { it.first in ids }.toMap())
            onDismiss()
        },
        onDismiss = onDismiss,
        subtitle = stringResource(
            when {
                !loaded -> R.string.iptv_gx_loading
                channels.isEmpty() -> R.string.alerts_channels_sign_in
                else -> R.string.alerts_channels_sub
            }
        )
    )
}

@Composable
private fun HourDialog(title: Int, hour: Int, onPicked: (Int) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    SettingsSingleChoiceDialog(
        title = stringResource(title),
        options = (0..23).map { SettingsPickerOption(it, hourText(context, it)) },
        selectedValue = hour,
        onOptionSelected = { onPicked(it); onDismiss() },
        onDismiss = onDismiss
    )
}

private fun hourText(context: Context, hour: Int): String = formatClock(
    Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, 0) }.timeInMillis, DateFormat.is24HourFormat(context)
)

private fun allowedByAndroid(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

private fun openAndroidSettings(context: Context) {
    val page = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    } else {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null))
    }
    runCatching { context.startActivity(page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
