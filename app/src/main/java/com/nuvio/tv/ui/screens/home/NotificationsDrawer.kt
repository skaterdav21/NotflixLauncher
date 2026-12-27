@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.ui.util.tryRequestFocus
import com.nuvio.tv.ui.components.NuvioMessage
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.components.NuvioActionButton
import android.content.Context
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.tv.mobile.MobileTouchDialog as Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.notification.LauncherNotificationItem
import com.nuvio.tv.core.notification.LauncherNotificationListenerService
import com.nuvio.tv.ui.screens.ambient.AmbientDialogEffect
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.quietTap
import com.nuvio.tv.ui.util.spokenHeading

@Composable
fun NotificationsDrawer(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val hasAccess = remember(context) { LauncherNotificationListenerService.isAccessGranted(context) }
    val notifications by LauncherNotificationListenerService.notifications.collectAsStateWithLifecycle()
    val initialFocusRequester = remember { FocusRequester() }

    AmbientDialogEffect(onDismiss)

    if (!hasAccess) {
        NotificationAccessDialog(
            onOpenSettings = {
                LauncherNotificationListenerService.openAccessSettings(context)
                onDismiss()
            },
            onDismiss = onDismiss
        )
        return
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        BackHandler { onDismiss() }

        LaunchedEffect(Unit) {
            LauncherNotificationListenerService.instance?.refreshActiveNotifications()
            repeat(2) { withFrameNanos { } }
            runCatching { initialFocusRequester.requestFocus() }
        }

        LaunchedEffect(notifications.isEmpty()) {
            repeat(2) { withFrameNanos { } }
            runCatching { initialFocusRequester.requestFocus() }
        }

        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = NuvioTheme.skin.drawerScrim))
                .onPreviewKeyEvent { event ->
                    val native = event.nativeKeyEvent
                    if (native.keyCode == AndroidKeyEvent.KEYCODE_BACK ||
                        native.keyCode == AndroidKeyEvent.KEYCODE_ESCAPE
                    ) {
                        if (native.action == AndroidKeyEvent.ACTION_UP) {
                            onDismiss()
                        }
                        return@onPreviewKeyEvent true
                    }
                    if (native.keyCode == AndroidKeyEvent.KEYCODE_HOME) {
                        onDismiss()
                        return@onPreviewKeyEvent false
                    }
                    false
                }
                .quietTap(onDismiss)
        ) {
            HomeSidePanel {
                NotificationsDrawerContent(
                    notifications = notifications,
                    onNotificationClick = { item ->
                        activateNotification(context, item)
                        onDismiss()
                    },
                    onDismissItem = { item -> LauncherNotificationListenerService.instance?.dismiss(item.key) },
                    onClearAll = { LauncherNotificationListenerService.instance?.dismissAll() },
                    initialFocusRequester = initialFocusRequester
                )
            }
        }
    }
}

/** Asks for Android's notification access, which the panel needs. */
@Composable
internal fun NotificationAccessDialog(onOpenSettings: () -> Unit, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.tryRequestFocus() }
    NuvioDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.notification_access_title),
        subtitle = stringResource(R.string.notification_access_prompt),
        suppressFirstKeyUp = false
    ) {
        Row(
            Modifier.onPreviewKeyEvent { event ->
                if (event.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_HOME) onDismiss()
                false
            },
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
        ) {
            NuvioActionButton(stringResource(R.string.notification_open_settings), onOpenSettings, Modifier.weight(1f, fill = false).focusRequester(first), primary = true)
            NuvioActionButton(stringResource(R.string.action_cancel), onDismiss)
        }
    }
}

@Composable
internal fun NotificationsDrawerContent(
    notifications: List<LauncherNotificationItem>,
    onNotificationClick: (LauncherNotificationItem) -> Unit,
    onDismissItem: (LauncherNotificationItem) -> Unit,
    onClearAll: () -> Unit,
    initialFocusRequester: FocusRequester
) {
    Column(Modifier.fillMaxSize().padding(20.dp)) { // As the apps list of the quick settings panel
        Row(
            Modifier.fillMaxWidth().padding(bottom = NuvioTheme.spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
        ) {
            Text(
                stringResource(R.string.notifications_title),
                style = MaterialTheme.typography.headlineSmall,
                color = NuvioTheme.colors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).spokenHeading()
            )
            if (notifications.isNotEmpty()) ClearNotificationsButton(onClearAll, Modifier.focusRequester(initialFocusRequester))
        }
        if (notifications.isEmpty()) {
            Box(
                Modifier.fillMaxSize().focusRequester(initialFocusRequester).focusable().semantics(mergeDescendants = true) {}, // theme-check: ok: text the remote rests on, nothing to press
                contentAlignment = Alignment.Center
            ) { NuvioMessage(null, stringResource(R.string.notifications_none), icon = Icons.Default.Notifications) }
            return@Column
        }
        val cards = remember { mutableMapOf<String, FocusRequester>() }
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(notifications, key = { _, item -> item.key }) { index, item ->
                NotificationCard(
                    item = item,
                    bodyRequester = cards.getOrPut(item.key) { FocusRequester() },
                    onOpen = { onNotificationClick(item) },
                    onDismiss = {
                        // The highlight moves on first, while the card is still there to leave.
                        val next = notifications.getOrNull(index + 1) ?: notifications.getOrNull(index - 1)
                        (next?.let { cards[it.key] } ?: initialFocusRequester).tryRequestFocus()
                        onDismissItem(item)
                    }
                )
            }
        }
    }
}
