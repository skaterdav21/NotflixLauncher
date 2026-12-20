package com.notflix.mobile.shell

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import nuvio.composeapp.generated.resources.notflix_nav_trailers
import nuvio.composeapp.generated.resources.notflix_wordmark
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * The Notflix destinations. "Mi Notflix" gathers Nuvio's Library and Settings tabs; "Trailers" is
 * Notflix's own and is drawn over the tab host, so Nuvio's four tabs stay as they are.
 */
enum class NotflixDestination { HOME, SEARCH, TRAILERS, MY_NOTFLIX }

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
        // Never sent to Nuvio: the shell opens the feed itself.
        NotflixDestination.TRAILERS -> AppScreenTab.Home
    }

    /** Side rail instead of the bottom bar when the window is wider than tall (a phone on its side). */
    fun useRail(widthDp: Float, heightDp: Float): Boolean = widthDp > heightDp && heightDp < 600f
}

private data class NotflixBarItem(
    val destination: NotflixDestination,
    val icon: ImageVector,
    val label: StringResource,
)

private val AllBarItems = listOf(
    NotflixBarItem(NotflixDestination.HOME, Icons.Filled.Home, Res.string.notflix_nav_home),
    NotflixBarItem(NotflixDestination.SEARCH, Icons.Filled.Search, Res.string.notflix_nav_search),
    NotflixBarItem(NotflixDestination.TRAILERS, Icons.Filled.VideoLibrary, Res.string.notflix_nav_trailers),
    NotflixBarItem(NotflixDestination.MY_NOTFLIX, Icons.Filled.Person, Res.string.notflix_nav_my),
)

private fun barItems(trailers: Boolean) =
    if (trailers) AllBarItems else AllBarItems.filterNot { it.destination == NotflixDestination.TRAILERS }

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
    active: Boolean = true,
    maxWidth: Dp,
    maxHeight: Dp,
    onTabSelected: (AppScreenTab) -> Unit,
    onSwitchProfile: (() -> Unit)? = null,
    tabs: @Composable (Modifier) -> Unit,
) {
    val rail = NotflixNavigation.useRail(maxWidth.value, maxHeight.value)
    val profileState by com.nuvio.app.features.profiles.ProfileRepository.state.collectAsStateWithLifecycle()
    val rowsRevision by com.notflix.mobile.home.NotflixHomeRowsPreference.revision.collectAsStateWithLifecycle()
    val trailersEnabled = remember(profileState, rowsRevision) {
        com.notflix.mobile.trailers.NotflixTrailerFeed.supported &&
            com.notflix.mobile.home.NotflixHomeRowsPreference.showTrailerFeed(
                com.nuvio.app.features.profiles.ProfileRepository.activeProfileId,
            )
    }
    val floatingNavBar = remember(profileState, rowsRevision) {
        com.notflix.mobile.home.NotflixHomeRowsPreference.floatingNavBar(
            com.nuvio.app.features.profiles.ProfileRepository.activeProfileId,
        )
    }
    var trailersOpen by rememberSaveable { mutableStateOf(false) }
    // Any other way to a tab (settings gear, a deep link) leaves the feed.
    LaunchedEffect(selectedTab) { trailersOpen = false }
    val showTrailers = trailersOpen && trailersEnabled
    val selected = if (showTrailers) NotflixDestination.TRAILERS else NotflixNavigation.destinationOf(selectedTab)
    val items = barItems(trailersEnabled)
    val navBarScrollState = rememberNuvioNavBarScrollState()
    val onSelect: (NotflixDestination) -> Unit = { destination ->
        if (destination == NotflixDestination.TRAILERS) {
            trailersOpen = true
        } else {
            trailersOpen = false
            onTabSelected(NotflixNavigation.tabFor(destination))
        }
    }
    com.nuvio.app.core.ui.PlatformBackHandler(enabled = showTrailers && active) { trailersOpen = false }

    // [tabs] is movable (rememberNotflixMovableTabs): turning the phone swaps the bottom bar for
    // the side rail, and the tab host travels with its state instead of being rebuilt.
    val body: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier) {
            CompositionLocalProvider(
                // Classic bar takes layout space; floating glass pill overlays the bottom edge.
                LocalNuvioBottomNavigationOverlayPadding provides if (!rail && floatingNavBar) 96.dp else 0.dp,
                LocalNuvioNavBarScrollState provides navBarScrollState,
                LocalNotflixSwitchProfile provides onSwitchProfile,
                LocalNotflixOpenSettings provides { onTabSelected(AppScreenTab.Settings) },
            ) {
                tabs(Modifier.fillMaxSize())
            }
            if (showTrailers) {
                com.notflix.mobile.trailers.NotflixTrailerFeedScreen(
                    onOpenDetails = { NotflixNavigationActions.openPreview?.invoke(it) },
                    playing = active,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            com.notflix.mobile.hidden.NotflixHiddenUndoBar(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        top = 12.dp,
                        bottom = if (!rail && floatingNavBar) 92.dp else 12.dp,
                    ),
            )
            // "Mi Notflix" is the library; its settings sit behind a gear, as App Settings does
            // in the reference app.
            if (selectedTab == AppScreenTab.Library && !showTrailers) {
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
                NotflixRail(items, selected, onSelect)
                body(Modifier.weight(1f).fillMaxHeight())
            }
        } else if (floatingNavBar) {
            Box(Modifier.fillMaxSize()) {
                body(Modifier.fillMaxSize())
                NotflixFloatingGlassBottomBar(
                    items = items,
                    selected = selected,
                    onSelect = onSelect,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                body(Modifier.weight(1f).fillMaxWidth())
                NotflixBottomBar(items, selected, onSelect)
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
private fun NotflixFloatingGlassBottomBar(
    items: List<NotflixBarItem>,
    selected: NotflixDestination,
    onSelect: (NotflixDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pillShape = RoundedCornerShape(36.dp)
    val itemPillShape = RoundedCornerShape(28.dp)
    val glassFill = Brush.verticalGradient(
        listOf(
            Color(0xD91E1E24),
            Color(0xEB101014),
        ),
    )
    val glassBorder = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = 0.28f),
            Color.White.copy(alpha = 0.08f),
        ),
    )
    Box(
        modifier
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .height(64.dp)
            .shadow(elevation = 18.dp, shape = pillShape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(pillShape)
            .background(glassFill)
            .border(1.dp, glassBorder, pillShape)
            .padding(horizontal = 6.dp, vertical = 5.dp)
            .testTag("notflix-navigation"),
    ) {
        Row(
            Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { item ->
                val isSelected = item.destination == selected
                val color = if (isSelected) NotflixColors.Text else NotflixColors.Secondary.copy(alpha = 0.78f)
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(itemPillShape)
                        .then(
                            if (isSelected) {
                                Modifier
                                    .background(Color.White.copy(alpha = 0.14f), itemPillShape)
                                    .border(0.5.dp, Color.White.copy(alpha = 0.18f), itemPillShape)
                            } else {
                                Modifier
                            },
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Tab,
                            onClick = { onSelect(item.destination) },
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(item.icon, contentDescription = null, tint = color, modifier = Modifier.size(23.dp))
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(item.label),
                        color = color,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun NotflixBottomBar(items: List<NotflixBarItem>, selected: NotflixDestination, onSelect: (NotflixDestination) -> Unit) {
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
            items.forEach { item ->
                NotflixBarButton(item, item.destination == selected, Modifier.weight(1f)) { onSelect(item.destination) }
            }
        }
    }
}

@Composable
private fun NotflixRail(items: List<NotflixBarItem>, selected: NotflixDestination, onSelect: (NotflixDestination) -> Unit) {
    Row(Modifier.fillMaxHeight().background(NotflixColors.Background).testTag("notflix-navigation")) {
        Column(
            Modifier
                .fillMaxHeight()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
                .width(84.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            items.forEach { item ->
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
