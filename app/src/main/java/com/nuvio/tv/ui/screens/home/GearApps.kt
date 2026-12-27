@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.home

import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.nuvio.tv.music.MusicNoteTile
import com.nuvio.tv.radio.RadioGearPins
import com.nuvio.tv.radio.RadioLogos
import com.nuvio.tv.radio.RadioPlayback
import com.nuvio.tv.ui.theme.NuvioTheme
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import com.nuvio.tv.core.apps.MenuApp
import com.nuvio.tv.core.apps.RecentApps
import com.nuvio.tv.launcher.launcherApps
import com.nuvio.tv.ui.theme.NuvioButtonColors
import kotlinx.coroutines.delay

/** Recent Apps is one line. */
internal const val RECENT_APPS_SHOWN = 6

/** The names and icons of [packages] as the side menu shows them; one that isn't installed is left out. */
@Composable
internal fun rememberMenuApps(packages: List<String>): List<MenuApp> {
    val context = LocalContext.current
    return produceState(initialValue = emptyList(), packages) {
        val repo = launcherApps(context)
        value = packages.mapNotNull { repo.menuApp(it) }
    }.value
}

/** What's pinned to the panel: apps, and radio stations as if they were apps ([RadioGearPins]). */
@Composable
internal fun rememberGearPins(ids: List<String>): List<MenuApp> {
    val context = LocalContext.current
    return produceState(initialValue = ids.mapNotNull(lastPins::get), ids) { value = loadGearPins(context, ids) }.value
}

/** The pins as last read, so the panel opens with them in place instead of its tiles moving down once they're read again. */
private val lastPins = mutableMapOf<String, MenuApp>()

private suspend fun loadGearPins(context: Context, ids: List<String>): List<MenuApp> {
    RadioLogos.init(context)
    return ids.mapNotNull { id ->
        val pin = RadioGearPins.station(context, id)?.let { MenuApp(id, it.name, null, glyph = false, picture = RadioLogos.logoFor(it)) } ?: launcherApps(context).menuApp(id)
        if (pin == null) lastPins.remove(id) else lastPins[id] = pin
        pin
    }
}

/** Reads the pins once Home has settled, so they're also in place the first time the panel opens. */
@Composable
internal fun WarmGearPins() {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        delay(WARM_AFTER_MS)
        loadGearPins(context, HomeGearPins.get(context))
    }
}

private const val WARM_AFTER_MS = 4_000L

/** Opens a pin: the app, or the station starts playing. False when the app can't be opened. */
internal fun openGearPin(context: Context, id: String): Boolean {
    val station = RadioGearPins.station(context, id) ?: return launcherApps(context).launch(id)
    RadioPlayback.play(context, listOf(station), 0)
    return true
}

/** The panel is open over another app. */
internal fun Context.isGearPanelOverApp(): Boolean =
    generateSequence(this) { (it as? ContextWrapper)?.baseContext }.any { it is GearPanelActivity }

/** The apps used last, newest first. Over another app that one is left out, as it's already there behind the panel. */
@Composable
internal fun rememberRecentApps(): List<MenuApp> {
    val context = LocalContext.current
    val overApp = remember(context) { context.isGearPanelOverApp() }
    val repo = remember { launcherApps(context) }
    val recent by remember { RecentApps.packages(context) }.collectAsStateWithLifecycle()
    val installed by repo.apps.collectAsStateWithLifecycle(initialValue = emptyList())
    val packages = remember(recent, installed, overApp) {
        val listed = installed.filterNot { it.hiddenInGear }.mapTo(mutableSetOf()) { it.packageName }
        recent.filter { it in listed }.drop(if (overApp) 1 else 0).take(RECENT_APPS_SHOWN)
    }
    return rememberMenuApps(packages)
}

/** One line of app icons, [RECENT_APPS_SHOWN] places wide. */
@Composable
internal fun RecentAppsLine(
    apps: List<MenuApp>,
    firstModifier: Modifier,
    onOpen: (packageName: String) -> Unit,
    onLongClick: (packageName: String) -> Unit
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        apps.forEachIndexed { index, app ->
            key(app.packageName) {
                GearTile(
                    onClick = { onOpen(app.packageName) },
                    onLongClick = { onLongClick(app.packageName) },
                    modifier = Modifier.weight(1f).height(48.dp).then(if (index == 0) firstModifier else Modifier),
                    shape = RoundedCornerShape(NuvioTheme.radii.md)
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { MenuAppIcon(app, 32.dp) }
                }
            }
        }
        repeat(RECENT_APPS_SHOWN - apps.size) { Spacer(Modifier.weight(1f)) }
    }
}

/** The frame of a carried tile or pin: the same accent as an app being moved. */
@Composable
private fun gearTileBorder(moving: Boolean, shape: Shape): Border =
    if (moving) Border(BorderStroke(4.dp, NuvioTheme.colors.Secondary), shape = shape) else Border.None

/** What the gear panel is built of: Nuvio's button colours, white with dark text when highlighted. [moving]: it is being carried. */
@Composable
internal fun GearTile(
    onClick: () -> Unit,
    modifier: Modifier,
    shape: Shape,
    onLongClick: (() -> Unit)? = null,
    rest: Color = NuvioButtonColors.container,
    moving: Boolean = false,
    lift: Float = 1f,
    content: @Composable ColumnScope.() -> Unit
) = Card(
    onClick = onClick,
    onLongClick = onLongClick,
    modifier = modifier,
    shape = CardDefaults.shape(shape),
    colors = CardDefaults.colors(
        containerColor = rest,
        contentColor = NuvioButtonColors.content,
        focusedContainerColor = NuvioButtonColors.focusedContainer,
        focusedContentColor = NuvioButtonColors.focusedContent
    ),
    border = CardDefaults.border(focusedBorder = gearTileBorder(moving, shape)),
    scale = CardDefaults.scale(focusedScale = lift),
    content = content
)

/** Places in one line of the gear panel's pins. */
internal const val GEAR_PINS_PER_ROW = 6

/** The gear panel's pinned apps and stations: icons in one bar, more lines when they don't fit one. Hold OK for a pin's menu. */
@Composable
internal fun GearPinsRow(pins: List<MenuApp>, carrying: String?, onOpen: (MenuApp) -> Unit, onLongClick: (MenuApp) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().background(NuvioButtonColors.container, RoundedCornerShape(PANEL_CORNER)).padding(8.dp),
        maxItemsInEachRow = GEAR_PINS_PER_ROW,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        pins.forEach { app ->
            key(app.packageName) {
                GearTile(
                    onClick = { onOpen(app) },
                    onLongClick = { onLongClick(app) },
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(NuvioTheme.radii.md),
                    rest = NuvioButtonColors.content.copy(alpha = 0.12f),
                    moving = carrying == app.packageName
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { MenuAppIcon(app, 32.dp) }
                }
            }
        }
        // The last line keeps the others' places.
        repeat((GEAR_PINS_PER_ROW - pins.size % GEAR_PINS_PER_ROW) % GEAR_PINS_PER_ROW) { Spacer(Modifier.weight(1f)) }
    }
}

/** An app's side-menu icon; a one-colour one takes the text's colour. */
@Composable
internal fun MenuAppIcon(app: MenuApp, size: Dp) {
    if (app.picture != null) {
        coil3.compose.AsyncImage(
            model = app.picture,
            contentDescription = app.label,
            contentScale = ContentScale.Crop,
            error = painterResource(MusicNoteTile.drawable(app.label)),
            modifier = Modifier.size(size).clip(RoundedCornerShape(NuvioTheme.radii.xs))
        )
        return
    }
    val icon = remember(app.icon) { app.icon?.asImageBitmap() }
    if (icon != null) {
        Image(
            icon,
            contentDescription = app.label,
            modifier = Modifier.size(size),
            colorFilter = if (app.glyph) ColorFilter.tint(LocalContentColor.current) else null
        )
    } else {
        Icon(Icons.Default.Apps, contentDescription = app.label, tint = LocalContentColor.current, modifier = Modifier.size(size))
    }
}
