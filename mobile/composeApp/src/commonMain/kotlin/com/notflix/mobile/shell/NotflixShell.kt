package com.notflix.mobile.shell

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.notflix.mobile.appearance.NotflixColors
import com.notflix.mobile.appearance.isNotflixAppearance
import com.nuvio.app.AppScreenTab
import com.nuvio.app.core.ui.LocalNuvioBottomNavigationOverlayPadding
import com.nuvio.app.core.ui.LocalNuvioNavBarScrollState
import com.nuvio.app.core.ui.rememberNuvioNavBarScrollState
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.notflix_brand
import nuvio.composeapp.generated.resources.notflix_nav_home
import nuvio.composeapp.generated.resources.notflix_nav_my
import nuvio.composeapp.generated.resources.notflix_nav_search
import nuvio.composeapp.generated.resources.notflix_nav_settings
import nuvio.composeapp.generated.resources.notflix_wordmark
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** The three Notflix destinations. "Mi Notflix" gathers Nuvio's Library and Settings tabs. */
enum class NotflixDestination { HOME, SEARCH, MY_NOTFLIX }

/** Pure mapping between the Notflix bar and Nuvio's four tabs. */
object NotflixNavigation {
    fun destinationOf(tab: AppScreenTab): NotflixDestination = when (tab) {
        AppScreenTab.Home -> NotflixDestination.HOME
        AppScreenTab.Search -> NotflixDestination.SEARCH
        AppScreenTab.Library, AppScreenTab.Settings -> NotflixDestination.MY_NOTFLIX
    }

    /** Tab a bar item opens. Tapping "Mi Notflix" always lands on the library (Mi lista). */
    fun tabFor(destination: NotflixDestination): AppScreenTab = when (destination) {
        NotflixDestination.HOME -> AppScreenTab.Home
        NotflixDestination.SEARCH -> AppScreenTab.Search
        NotflixDestination.MY_NOTFLIX -> AppScreenTab.Library
    }

    /** Side rail instead of the bottom bar when the window is wider than tall (a phone on its side). */
    fun useRail(widthDp: Float, heightDp: Float): Boolean = widthDp > heightDp && heightDp < 600f
}

private data class NotflixBarItem(
    val destination: NotflixDestination,
    val icon: ImageVector,
    val label: StringResource,
)

private val BarItems = listOf(
    NotflixBarItem(NotflixDestination.HOME, Icons.Filled.Home, Res.string.notflix_nav_home),
    NotflixBarItem(NotflixDestination.SEARCH, Icons.Filled.Search, Res.string.notflix_nav_search),
    NotflixBarItem(NotflixDestination.MY_NOTFLIX, Icons.Filled.Person, Res.string.notflix_nav_my),
)

/** The NotFlix TV wordmark, in the width and height available on mobile. */
@Composable
fun NotflixWordmark(modifier: Modifier = Modifier, sizeSp: Int = 30) {
    Image(
        painter = painterResource(Res.drawable.notflix_wordmark),
        contentDescription = stringResource(Res.string.notflix_brand),
        contentScale = ContentScale.Fit,
        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(com.notflix.mobile.appearance.NotflixColors.Accent),
        modifier = modifier.height((sizeSp * 0.72f).dp).testTag("notflix-wordmark"),
    )
}

/**
 * Wraps Nuvio's tab host so it keeps its state (open settings page, search text, scroll) when it
 * changes container: bar to rail on rotation, Notflix bar to Nuvio bar on an appearance switch.
 */
@Composable
fun rememberNotflixMovableTabs(tabs: @Composable (Modifier) -> Unit): @Composable (Modifier) -> Unit {
    val currentTabs by rememberUpdatedState(tabs)
    return remember { movableContentOf<Modifier> { modifier -> currentTabs(modifier) } }
}

/**
 * Notflix main tabs: Inicio · Buscar · Mi Notflix. Nuvio's tab host is passed in as [tabs] and
 * drawn unchanged; only the bar around it is Notflix.
 */
@Composable
fun NotflixMainTabs(
    selectedTab: AppScreenTab,
    visible: Boolean,
    maxWidth: Dp,
    maxHeight: Dp,
    onTabSelected: (AppScreenTab) -> Unit,
    onSwitchProfile: (() -> Unit)? = null,
    tabs: @Composable (Modifier) -> Unit,
) {
    val rail = NotflixNavigation.useRail(maxWidth.value, maxHeight.value)
    val selected = NotflixNavigation.destinationOf(selectedTab)
    val navBarScrollState = rememberNuvioNavBarScrollState()
    val onSelect: (NotflixDestination) -> Unit = { onTabSelected(NotflixNavigation.tabFor(it)) }

    // [tabs] is movable (rememberNotflixMovableTabs): turning the phone swaps the bottom bar for
    // the side rail, and the tab host travels with its state instead of being rebuilt.
    val body: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier) {
            CompositionLocalProvider(
                // The Notflix bar takes real layout space, so screens need no overlay padding.
                LocalNuvioBottomNavigationOverlayPadding provides 0.dp,
                LocalNuvioNavBarScrollState provides navBarScrollState,
                LocalNotflixSwitchProfile provides onSwitchProfile,
                LocalNotflixOpenSettings provides { onTabSelected(AppScreenTab.Settings) },
            ) {
                tabs(Modifier.fillMaxSize())
            }
            com.notflix.mobile.hidden.NotflixHiddenUndoBar(
                Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp, vertical = 12.dp),
            )
            // "Mi Notflix" is the library; its settings sit behind a gear, as App Settings does
            // in the reference app.
            if (selectedTab == AppScreenTab.Library) {
                NotflixSettingsShortcut(
                    onClick = { onTabSelected(AppScreenTab.Settings) },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.End))
                        .padding(top = 6.dp, end = 12.dp),
                )
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(NotflixColors.Background)
            .alpha(if (visible) 1f else 0f)
            .testTag("notflix-shell"),
    ) {
        if (rail) {
            Row(Modifier.fillMaxSize()) {
                NotflixRail(selected, onSelect)
                body(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                body(Modifier.weight(1f).fillMaxWidth())
                NotflixBottomBar(selected, onSelect)
            }
        }
    }
}

@Composable
private fun NotflixSettingsShortcut(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(Res.string.notflix_nav_settings)
    Box(
        modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .testTag("notflix-settings-shortcut"),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.Settings, contentDescription = null, tint = NotflixColors.Text)
    }
}

@Composable
private fun NotflixBottomBar(selected: NotflixDestination, onSelect: (NotflixDestination) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(NotflixColors.Background)
            .testTag("notflix-navigation"),
    ) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(NotflixColors.Divider))
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .height(60.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BarItems.forEach { item ->
                NotflixBarButton(item, item.destination == selected, Modifier.weight(1f)) { onSelect(item.destination) }
            }
        }
    }
}

@Composable
private fun NotflixRail(selected: NotflixDestination, onSelect: (NotflixDestination) -> Unit) {
    Row(Modifier.fillMaxHeight().background(NotflixColors.Background).testTag("notflix-navigation")) {
        Column(
            Modifier
                .fillMaxHeight()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
                .width(84.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BarItems.forEach { item ->
                NotflixBarButton(item, item.destination == selected, Modifier.fillMaxWidth().height(64.dp)) {
                    onSelect(item.destination)
                }
            }
        }
        Box(Modifier.fillMaxHeight().width(1.dp).background(NotflixColors.Divider))
    }
}

@Composable
private fun NotflixBarButton(
    item: NotflixBarItem,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val color = if (selected) NotflixColors.Text else NotflixColors.Secondary.copy(alpha = 0.7f)
    Column(
        modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(item.icon, contentDescription = null, tint = color, modifier = Modifier.size(26.dp))
        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(item.label),
            color = color,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Stand-in for Nuvio's logo image wherever the app shows its brand; fills the slot it is given. */
@Composable
fun NotflixBrandMark(modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        NotflixWordmark(sizeSp = 40)
    }
}
