@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.home

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import com.nuvio.tv.ui.theme.NuvioButtonColors
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.notification.LauncherNotificationItem
import com.nuvio.tv.core.notification.LauncherNotificationListenerService
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading
import com.nuvio.tv.ui.util.tryRequestFocus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val FADE_MS = 260

/**
 * The gear panel's Notifications section, below its settings tiles (like Android's quick settings): one full-width card
 * per notification with an X on its right that fades the card out and closes the gap. OK on a card opens the
 * notification. Without notification access it is a single card that opens Android's access page. With access and
 * nothing waiting, it isn't drawn at all. [firstFocus] is the panel's first tile, where focus goes when the last
 * card is gone.
 */
@Composable
internal fun QuickSettingsNotifications(
    firstFocus: FocusRequester,
    onDismissPanel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hasAccess = remember(context) { LauncherNotificationListenerService.isAccessGranted(context) }
    val notifications by LauncherNotificationListenerService.notifications.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { LauncherNotificationListenerService.instance?.refreshActiveNotifications() }

    // Cards on their way out, until the system reports them gone.
    val fading = remember { mutableStateListOf<String>() }
    LaunchedEffect(notifications) { fading.removeAll { gone -> notifications.none { it.key == gone } } }
    val bodyFocus = remember { mutableMapOf<String, FocusRequester>() }

    fun fadeThen(keys: List<String>, then: () -> Unit) {
        fading.addAll(keys.filter { it !in fading })
        // Closing the panel inside the fade still clears them: the finally runs on cancel too.
        scope.launch { try { delay(FADE_MS.toLong()) } finally { then() } }
    }

    if (hasAccess && notifications.isEmpty()) return
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = NuvioTheme.spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                stringResource(R.string.notifications_title),
                style = MaterialTheme.typography.titleSmall,
                color = NuvioTheme.colors.TextSecondary,
                modifier = Modifier.spokenHeading()
            )
            if (hasAccess) {
                ClearNotificationsButton({
                    fadeThen(notifications.map { it.key }) { LauncherNotificationListenerService.instance?.dismissAll() }
                    firstFocus.tryRequestFocus()
                })
            }
        }
        if (!hasAccess) {
            Surface(
                onClick = {
                    LauncherNotificationListenerService.openAccessSettings(context)
                    onDismissPanel()
                },
                modifier = Modifier.fillMaxWidth(),
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(NuvioTheme.radii.lg)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = NuvioTheme.colors.BackgroundCard,
                    contentColor = NuvioButtonColors.content,
                    focusedContainerColor = NuvioButtonColors.focusedContainer,
                    focusedContentColor = NuvioButtonColors.focusedContent
                ),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                border = ClickableSurfaceDefaults.border(
                    border = Border(BorderStroke(NuvioTheme.strokes.hairline, NuvioTheme.colors.Border)),
                    focusedBorder = Border.None
                )
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(NuvioTheme.spacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
                ) {
                    Icon(Icons.Default.Notifications, contentDescription = null, tint = LocalContentColor.current, modifier = Modifier.size(20.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.notification_access_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = LocalContentColor.current,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            stringResource(R.string.notification_open_settings),
                            style = MaterialTheme.typography.bodySmall,
                            color = LocalContentColor.current.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            return@Column
        }
        notifications.forEachIndexed { index, item ->
            key(item.key) {
                val bodyRequester = bodyFocus.getOrPut(item.key) { FocusRequester() }
                AnimatedVisibility(
                    visible = item.key !in fading,
                    enter = fadeIn(tween(FADE_MS)),
                    exit = fadeOut(tween(FADE_MS)) + shrinkVertically(tween(FADE_MS))
                ) {
                    NotificationCard(
                        item = item,
                        bodyRequester = bodyRequester,
                        onOpen = {
                            activateNotification(context, item)
                            onDismissPanel()
                        },
                        onDismiss = {
                            // Focus moves on first, while the card is still there to leave: the next card, the one
                            // before it, or the panel's first tile when it was the last.
                            val others = notifications.filter { it.key != item.key && it.key !in fading }
                            val next = others.firstOrNull { notifications.indexOf(it) > index } ?: others.lastOrNull()
                            (next?.let { bodyFocus[it.key] } ?: firstFocus).tryRequestFocus()
                            fadeThen(listOf(item.key)) { LauncherNotificationListenerService.instance?.dismiss(item.key) }
                        }
                    )
                }
            }
        }
    }
}

/** Clears every notification: beside the heading here, and in the bell's panel ([NotificationsDrawer]). */
@Composable
internal fun ClearNotificationsButton(onClick: () -> Unit, modifier: Modifier = Modifier) = Surface(
    onClick = onClick,
    modifier = modifier,
    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(NuvioTheme.radii.sm)),
    colors = ClickableSurfaceDefaults.colors(
        containerColor = NuvioTheme.colors.BackgroundCard,
        contentColor = NuvioButtonColors.content,
        focusedContainerColor = NuvioButtonColors.focusedContainer,
        focusedContentColor = NuvioButtonColors.focusedContent
    ),
    scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    border = ClickableSurfaceDefaults.border(
        border = Border(BorderStroke(NuvioTheme.strokes.hairline, NuvioTheme.colors.Border)),
        focusedBorder = Border.None
    )
) {
    Text(
        stringResource(R.string.notifications_clear_all),
        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
        color = LocalContentColor.current,
        modifier = Modifier.padding(horizontal = NuvioTheme.spacing.md, vertical = NuvioTheme.spacing.xs)
    )
}

/** One notification, here and in the bell's panel. */
@Composable
internal fun NotificationCard(
    item: LauncherNotificationItem,
    bodyRequester: FocusRequester,
    onOpen: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    // The gap under the card is part of the card, so it closes with it.
    Box(Modifier.padding(bottom = NuvioTheme.spacing.sm)) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(NuvioTheme.radii.lg),
            colors = SurfaceDefaults.colors(containerColor = NuvioTheme.colors.BackgroundCard),
            border = Border(BorderStroke(NuvioTheme.strokes.hairline, NuvioTheme.colors.Border))
        ) {
            Row(
                Modifier.fillMaxWidth().padding(NuvioTheme.spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)
            ) {
                Surface(
                    onClick = onOpen,
                    modifier = Modifier.weight(1f).focusRequester(bodyRequester),
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(NuvioTheme.radii.md)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = androidx.compose.ui.graphics.Color.Transparent,
                        contentColor = NuvioButtonColors.content,
                        focusedContainerColor = NuvioButtonColors.focusedContainer,
                        focusedContentColor = NuvioButtonColors.focusedContent
                    ),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                    border = ClickableSurfaceDefaults.border(
                        border = Border.None,
                        focusedBorder = Border.None
                    )
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(NuvioTheme.spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
                            if (item.appIcon != null) {
                                Image(
                                    bitmap = item.appIcon,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp).clip(RoundedCornerShape(NuvioTheme.radii.xxs))
                                )
                            } else {
                                Icon(Icons.Default.Android, contentDescription = null, tint = LocalContentColor.current.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
                            }
                            Text(
                                item.appName,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = LocalContentColor.current.copy(alpha = 0.7f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                formatPostTime(context, item.postTime),
                                style = MaterialTheme.typography.labelSmall,
                                color = LocalContentColor.current.copy(alpha = 0.55f)
                            )
                        }
                        if (item.title.isNotBlank()) {
                            Text(
                                item.title,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                color = LocalContentColor.current,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (item.text.isNotBlank()) {
                            Text(
                                item.text,
                                style = MaterialTheme.typography.bodySmall,
                                color = LocalContentColor.current.copy(alpha = 0.7f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Surface(
                    onClick = onDismiss,
                    modifier = Modifier.size(36.dp),
                    shape = ClickableSurfaceDefaults.shape(CircleShape),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = NuvioTheme.colors.SurfaceVariant,
                        contentColor = NuvioButtonColors.content,
                        focusedContainerColor = NuvioButtonColors.focusedContainer,
                        focusedContentColor = NuvioButtonColors.focusedContent
                    ),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                    border = ClickableSurfaceDefaults.border(
                        border = Border.None,
                        focusedBorder = Border.None
                    )
                ) {
                    Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = stringResource(R.string.notifications_dismiss),
                            tint = LocalContentColor.current,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

internal fun activateNotification(context: Context, item: LauncherNotificationItem) {
    val sentPendingIntent = runCatching {
        val pendingIntent = item.contentIntent ?: return@runCatching false
        if (Build.VERSION.SDK_INT >= 34) {
            val options = ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                )
                .toBundle()
            pendingIntent.send(context, 0, null, null, null, null, options)
        } else {
            pendingIntent.send()
        }
        true
    }.getOrDefault(false)

    if (!sentPendingIntent) {
        val pm = context.packageManager
        val launchIntent = pm.getLeanbackLaunchIntentForPackage(item.packageName)
            ?: pm.getLaunchIntentForPackage(item.packageName)
        val launchedApp = if (launchIntent != null) {
            runCatching {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
                true
            }.getOrDefault(false)
        } else {
            false
        }
        if (!launchedApp) {
            runCatching {
                val settingsIntent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", item.packageName, null)
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(settingsIntent)
            }
        }
    }
    if (item.isClearable) {
        LauncherNotificationListenerService.instance?.dismiss(item.key)
    }
}

/** The time a notification came in, in the launcher's 12 or 24-hour setting. */
internal fun formatPostTime(context: Context, postTime: Long): String = runCatching {
    DateTimeFormatter.ofPattern(if (LauncherClockFormat.is24(context)) "HH:mm" else "h:mm a")
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(postTime))
}.getOrDefault("")
