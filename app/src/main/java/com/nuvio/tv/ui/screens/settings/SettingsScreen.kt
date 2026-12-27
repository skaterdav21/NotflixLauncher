@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import androidx.compose.material.icons.filled.Settings
import com.nuvio.tv.ui.components.pageBackground
import com.nuvio.tv.ui.util.isRtlLayout
import com.nuvio.tv.ui.screens.party.PartyViewModel
import com.nuvio.tv.ui.theme.NuvioTheme

import androidx.activity.compose.BackHandler
import androidx.annotation.RawRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ExperimentalTvMaterial3Api
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.R
import com.nuvio.tv.ui.appearance.LocalNotflixPresentation
import com.nuvio.tv.domain.model.ExperienceMode
import com.nuvio.tv.domain.model.SettingsUiStyle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.OndemandVideo

internal data class SettingsSectionSpec(
    val category: SettingsCategory,
    val title: String,
    val icon: ImageVector? = null,
    @param:RawRes val rawIconRes: Int? = null
)

private const val SETTINGS_DETAIL_FOCUS_DELAY_MS = 120L
// The rail gets the same treatment as the options pane: bring the item into view, then keep
// asking for a short while as it settles.
private const val SETTINGS_RAIL_FOCUS_RETRY_WINDOW_MS = 200L

/**
 * Stands for "no attempt handed focus to the rail container". Attempts are numbered from one, so
 * this has to sit outside that range: at zero it matches the number the counter starts on, and the
 * first time the rail takes focus the mark reads as set and the restoration is skipped.
 */
private const val NO_RAIL_FALLBACK = -1L
private const val SETTINGS_RAIL_SELECT_SETTLE_MS = 250L // Fork: see the rail's select effect
private const val SETTINGS_DETAIL_ANIM_IN_DURATION_MS = 200
private const val SETTINGS_DETAIL_ANIM_OUT_DURATION_MS = 180

// The focus window has two parts: SETTINGS_DETAIL_FOCUS_DELAY_MS before the first request, then
// this long retrying once per frame (stopping as soon as it lands), before focus falls back to a
// directional move. At least the enter animation, and long enough for a page's first opening
// (nuTube, Launcher), which can take longer than that to lay out: the fallback move then landed
// on the rail's next section. Timed rather than counted in frames since that assumes a refresh rate.
// Fork: a slow TV box can take several seconds to lay out a page on its first opening (issue: Launcher
// Settings landing on Remote & Buttons), so wait longer, stop as soon as the user presses a key, and never
// fall back to a guessed direction for a page that has its own focus target.
private const val SETTINGS_DETAIL_FOCUS_RETRY_WINDOW_MS = 4000 // well past SETTINGS_DETAIL_ANIM_IN_DURATION_MS
private const val SETTINGS_SEARCH_JUMP_TIMEOUT_MS = 2500L

private sealed interface ExperienceModeLoadState {
    data object Loading : ExperienceModeLoadState
    data class Loaded(val mode: ExperienceMode?) : ExperienceModeLoadState
}

@Composable
private fun settingsSectionSpec(category: SettingsCategory): SettingsSectionSpec = when (category) {
    SettingsCategory.SEARCH -> SettingsSectionSpec(category, stringResource(R.string.main_settings_search_title), Icons.Default.Search)
    SettingsCategory.SHARING -> SettingsSectionSpec(category, stringResource(R.string.settings_sharing_title), Icons.Default.People)
    SettingsCategory.WATCH_PARTY -> SettingsSectionSpec(category, stringResource(R.string.party_title), Icons.Rounded.Groups)
    SettingsCategory.APPEARANCE -> SettingsSectionSpec(category, stringResource(R.string.appearance_title), Icons.Default.Palette)
    SettingsCategory.LAYOUT -> SettingsSectionSpec(category, stringResource(R.string.settings_layout), Icons.Default.GridView)
    SettingsCategory.NOTIFICATIONS -> SettingsSectionSpec(category, stringResource(R.string.notifications_title), Icons.Default.Notifications)
    SettingsCategory.CONTENT_DISCOVERY -> SettingsSectionSpec(category, stringResource(R.string.settings_content_discovery), Icons.Default.Explore)
    SettingsCategory.DISCOVER -> SettingsSectionSpec(category, stringResource(R.string.nav_discover), Icons.Default.Explore)
    SettingsCategory.PLAYBACK -> SettingsSectionSpec(category, stringResource(R.string.settings_playback), Icons.Rounded.PlayArrow)
    SettingsCategory.INTEGRATION -> SettingsSectionSpec(category, stringResource(R.string.settings_integrations_section), Icons.Default.Link)
    SettingsCategory.DEFAULT_LAUNCHER -> SettingsSectionSpec(category, stringResource(R.string.settings_default_launcher), Icons.Default.Home)
    SettingsCategory.YOUTUBE -> SettingsSectionSpec(category, "nuTube", Icons.Default.PlayCircle)
    SettingsCategory.LAUNCHER_BUTTONS -> SettingsSectionSpec(category, stringResource(R.string.settings_remote_buttons), Icons.Default.SettingsRemote)
    SettingsCategory.VPN -> SettingsSectionSpec(category, stringResource(com.nuvio.vpn.android.R.string.vpn_profiles_title), Icons.Default.Shield)
    SettingsCategory.ADVANCED -> SettingsSectionSpec(category, stringResource(R.string.settings_advanced), Icons.Default.Build)
    SettingsCategory.ABOUT -> SettingsSectionSpec(category, stringResource(R.string.about_title), Icons.Default.Info)
    SettingsCategory.DEBUG -> SettingsSectionSpec(category, stringResource(R.string.settings_debug), Icons.Default.BugReport)
    // Live TV fork
    SettingsCategory.LIVE_TV -> SettingsSectionSpec(category, stringResource(R.string.iptv_settings_live_tv), Icons.Default.LiveTv)
    SettingsCategory.ON_DEMAND -> SettingsSectionSpec(category, stringResource(R.string.iptv_settings_on_demand), Icons.Default.Movie)
    SettingsCategory.SPORTS -> SettingsSectionSpec(category, "Sports", Icons.Default.EmojiEvents)
    SettingsCategory.MUSIC -> SettingsSectionSpec(category, stringResource(R.string.media_music_enabled), Icons.Default.MusicNote)
    SettingsCategory.SIDE_MENU -> SettingsSectionSpec(category, stringResource(R.string.iptv_side_menu_menu_features), Icons.Default.Menu)
    SettingsCategory.CALENDAR -> SettingsSectionSpec(category, "Calendar", Icons.Default.DateRange)
    SettingsCategory.EXPERIENCE -> SettingsSectionSpec(category, stringResource(R.string.settings_experience), Icons.Default.Tune)
}

@Composable
fun SettingsScreen(
    showBuiltInHeader: Boolean = true,
    onNavigateToSportsTeams: () -> Unit = {},
    onNavigateToAddons: () -> Unit = {},
    onNavigateToPlugins: () -> Unit = {},
    onNavigateToCatalogOrder: () -> Unit = {},
    onNavigateToCollections: () -> Unit = {},
    onNavigateToDiscoverTaste: () -> Unit = {},
    onNavigateToDiscoverRoute: (String) -> Unit = {},
    onNavigateToAuthQrSignIn: () -> Unit = {},
    onNavigateToManageProfiles: () -> Unit = {},
    onNavigateToSupportersContributors: () -> Unit = {},
    onNavigateToLicensesAttributions: () -> Unit = {},
    onNavigateToWatchParty: () -> Unit = {},
    profileViewModel: ProfileSettingsViewModel = hiltViewModel(),
    experienceModeViewModel: ExperienceModeSettingsViewModel = hiltViewModel(),
    partyViewModel: PartyViewModel = hiltViewModel(),
    collectionManagerReturnToken: Int = 0,
    initialNotflixIntegrations: Boolean = false,
    initialNotflixDestination: String? = null
) {
    val isPrimaryProfileActive by profileViewModel.isPrimaryProfileActive.collectAsStateWithLifecycle()
    val isAddonManagementReadOnly by profileViewModel.isAddonManagementReadOnly.collectAsStateWithLifecycle()
    val isWatchPartyAvailable by partyViewModel.party.available.collectAsStateWithLifecycle()
    val experienceModeState by remember(experienceModeViewModel) {
        experienceModeViewModel.mode.map<ExperienceMode?, ExperienceModeLoadState> {
            ExperienceModeLoadState.Loaded(it)
        }
    }.collectAsStateWithLifecycle(initialValue = ExperienceModeLoadState.Loading)
    val loadedExperienceMode = (experienceModeState as? ExperienceModeLoadState.Loaded)?.mode
    val experienceModeLoaded = experienceModeState is ExperienceModeLoadState.Loaded

    if (!experienceModeLoaded) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pageBackground()
        )
        return
    }

    com.nuvio.tv.mobile.MobileCamerasHost()
    val isEssentialMode = loadedExperienceMode == ExperienceMode.ESSENTIAL

    if (LocalNotflixPresentation.current.active) {
        val settingsProfileId by profileViewModel.settingsProfileId.collectAsStateWithLifecycle()
        // Notflix Launcher: a shortcut into Settings (the Live TV or OneTube gear) opens its launcher page.
        val launchedPage = remember { com.nuvio.tv.launcher.SettingsCategoryLaunch.pending.value?.notflixLauncherPage()?.name }
        LaunchedEffect(Unit) { com.nuvio.tv.launcher.SettingsCategoryLaunch.pending.value = null }
        NotflixSettingsProfileScope(settingsProfileId) {
        NotflixSettingsContent(
            primary = isPrimaryProfileActive, partyAvailable = isWatchPartyAvailable,
            integrationsRequested = initialNotflixIntegrations, showBuiltInHeader = showBuiltInHeader,
            requestedDestination = initialNotflixDestination ?: launchedPage?.let { "launch:$it" },
            onNavigateToSportsTeams = onNavigateToSportsTeams,
            experienceModeViewModel = experienceModeViewModel,
            onNavigateToAddons = onNavigateToAddons, onNavigateToPlugins = onNavigateToPlugins,
            onNavigateToAuthQrSignIn = onNavigateToAuthQrSignIn, onNavigateToManageProfiles = onNavigateToManageProfiles,
            onNavigateToSupportersContributors = onNavigateToSupportersContributors,
            onNavigateToLicensesAttributions = onNavigateToLicensesAttributions,
            onNavigateToWatchParty = onNavigateToWatchParty, onNavigateToCollections = onNavigateToCollections,
            collectionManagerReturnToken = collectionManagerReturnToken
        )
        }
        return
    }

    val isNotflixAppearance = LocalNotflixPresentation.current.active
    val isLayoutAvailable = visibleLayoutSections(
        essentialMode = isEssentialMode,
        focusedPosterHasOptions = true,
        notflixAppearance = isNotflixAppearance
    ).isNotEmpty()

    val mobileSettingsView = com.nuvio.tv.mobile.rememberIsMobileView()
    val phoneDevice = com.nuvio.tv.mobile.rememberIsPhoneDevice()
    val visibleCategories = remember(isEssentialMode, isWatchPartyAvailable, isLayoutAvailable, mobileSettingsView, phoneDevice) {
        visibleSettingsCategories(
            isEssentialMode = isEssentialMode,
            isDebugBuild = BuildConfig.IS_DEBUG_BUILD,
            // On a TV it is in the gear panel, which the phone view does not have.
            isWatchPartyAvailable = isWatchPartyAvailable && mobileSettingsView,
            isPhone = phoneDevice,
            isLayoutAvailable = isLayoutAvailable
        ).filter { !mobileSettingsView || it != SettingsCategory.DEFAULT_LAUNCHER && it != SettingsCategory.LAUNCHER_BUTTONS } // A phone has no launcher role or remote buttons
    }
    val visibleSections = visibleCategories.map { category -> settingsSectionSpec(category) }

    val isRtl = isRtlLayout()
    val isHorizonStyle = NuvioTheme.settingsUiStyle == SettingsUiStyle.HORIZON || com.nuvio.tv.mobile.rememberIsMobileView() // Phone uses the top tab rail
    // M66: entry-scoped request; recreation preserves its destination and selected subsection.
    val notflixIntegrationsRequested = initialNotflixIntegrations
    // A page that sent the user here for one section (nuTube's gear, Home's Launcher settings) opens on it
    // from the first frame, rather than showing the first section and then moving.
    val launchCategory = remember {
        com.nuvio.tv.launcher.SettingsCategoryLaunch.pending.value?.takeIf { wanted -> visibleSections.any { it.category == wanted } }
    }
    var selectedCategory by rememberSaveable {
        mutableStateOf(
            if (notflixIntegrationsRequested && visibleSections.any { it.category == SettingsCategory.INTEGRATION })
                SettingsCategory.INTEGRATION
            else launchCategory
                ?: visibleSections.firstOrNull { it.category != SettingsCategory.SEARCH }?.category ?: SettingsCategory.APPEARANCE
        )
    }
    // Settings kept from an earlier visit (the section last open) would win over the requested one for the first
    // frames: put the requested one in before anything is drawn.
    remember(launchCategory) { if (launchCategory != null) selectedCategory = launchCategory }
    var mobileDetailOpen by rememberSaveable { mutableStateOf(false) } // Phone shows a list first, or the section it was sent to
    remember(launchCategory) { if (launchCategory != null) mobileDetailOpen = true }
    val mobileListState = androidx.compose.foundation.lazy.rememberLazyListState() // Back from a section finds the list where it was
    // One per section for the screen's life: made again when a section appeared late (Watch Party, on the first
    // visit), a focus attempt still holding the old ones missed and the rail stepped on to the section below.
    val railFocusRequesters = remember { SettingsCategory.entries.associateWith { FocusRequester() } }
    val contentFocusRequesters = remember {
        mapOf(
            SettingsCategory.SEARCH to FocusRequester(),
            SettingsCategory.APPEARANCE to FocusRequester(),
            SettingsCategory.EXPERIENCE to FocusRequester(),
            SettingsCategory.SHARING to FocusRequester(),
            SettingsCategory.WATCH_PARTY to FocusRequester(),
            SettingsCategory.LAYOUT to FocusRequester(),
            SettingsCategory.NOTIFICATIONS to FocusRequester(),
            SettingsCategory.CONTENT_DISCOVERY to FocusRequester(),
            SettingsCategory.DISCOVER to FocusRequester(),
            SettingsCategory.INTEGRATION to FocusRequester(),
            SettingsCategory.LIVE_TV to FocusRequester(),
            SettingsCategory.ON_DEMAND to FocusRequester(),
            SettingsCategory.SPORTS to FocusRequester(),
            SettingsCategory.MUSIC to FocusRequester(),
            SettingsCategory.VPN to FocusRequester(),
            SettingsCategory.SIDE_MENU to FocusRequester(),
            SettingsCategory.CALENDAR to FocusRequester(),
            SettingsCategory.LAUNCHER_BUTTONS to FocusRequester(),
            SettingsCategory.YOUTUBE to FocusRequester(),
            SettingsCategory.PLAYBACK to FocusRequester(),
            SettingsCategory.DEFAULT_LAUNCHER to FocusRequester(),
            SettingsCategory.ADVANCED to FocusRequester(),
            SettingsCategory.ABOUT to FocusRequester()
        )
    }
    val railContainerFocusRequester = remember { FocusRequester() }
    val integrationHubFocusRequester = remember { FocusRequester() }
    val integrationDebridFocusRequester = remember { FocusRequester() }
    val integrationUsenetFocusRequester = remember { FocusRequester() }
    val integrationTmdbFocusRequester = remember { FocusRequester() }
    val integrationMdbListFocusRequester = remember { FocusRequester() }
    val integrationAnimeSkipFocusRequester = remember { FocusRequester() }
    val integrationNotflixFocusRequester = remember { FocusRequester() }
    val integrationSectionState = if (notflixIntegrationsRequested) {
        rememberSaveable { mutableStateOf(IntegrationSettingsSection.Notflix) }
    } else {
        remember { mutableStateOf(IntegrationSettingsSection.Hub) }
    }
    var integrationSection by integrationSectionState
    var integrationHubReturnSection by remember { mutableStateOf(IntegrationSettingsSection.Hub) }
    var pendingContentFocusCategory by remember { mutableStateOf<SettingsCategory?>(null) }
    var pendingContentFocusRequestId by remember { mutableLongStateOf(0L) }
    // Saveable so it survives a trip out to one of the screens a category opens. The pane bounces
    // focus back to the rail whenever it gains focus while this is false, so a plain remember made
    // every return from those screens land on the rail rather than where the user had been.
    var allowDetailAutofocus by rememberSaveable { mutableStateOf(false) }
    var settingsQuery by rememberSaveable { mutableStateOf("") }
    var searchJump by remember { mutableStateOf<SettingsSearchJump?>(null) }
    var returnToSearch by remember { mutableStateOf(false) }
    val openSearchResult: (SettingsSearchResult) -> Unit = { result ->
        searchJump = result.destination?.let { SettingsSearchJump(it, result.title) }
        returnToSearch = true
        allowDetailAutofocus = true
        if (result.category == SettingsCategory.INTEGRATION) {
            integrationSection = IntegrationSettingsSection.Hub
            integrationHubReturnSection = IntegrationSettingsSection.Hub
        }
        selectedCategory = result.category
        pendingContentFocusCategory = result.category.takeIf { searchJump == null }
        pendingContentFocusRequestId += 1L
    }
    val searchCategories = visibleSections.filter { it.category != SettingsCategory.SEARCH }.associate { it.category to it.title }
    val context = LocalContext.current
    val onPhone = com.nuvio.tv.mobile.rememberIsPhoneDevice()
    val searchCatalogue = remember(context, searchCategories, isEssentialMode, onPhone) {
        lazy { settingsSearchCatalogue(searchCategories, isEssentialMode, onPhone, context::getString) }
    }
    val searchResults = remember(searchCatalogue, settingsQuery) {
        if (settingsQuery.isBlank()) emptyList() else findSettings(searchCatalogue.value, settingsQuery)
    }
    var openedResult by rememberSaveable { mutableIntStateOf(0) } // Back from a result lands on it again
    val onSettingsQueryChange: (String) -> Unit = {
        if (it != settingsQuery) openedResult = 0
        settingsQuery = it
    }
    val searchPane: @Composable () -> Unit = {
        MainSettingsSearch(
            query = settingsQuery,
            onQueryChange = onSettingsQueryChange,
            results = searchResults,
            focusIndex = openedResult.coerceIn(0, (searchResults.size - 1).coerceAtLeast(0)),
            initialFocusRequester = contentFocusRequesters.getValue(SettingsCategory.SEARCH),
            onResult = { index ->
                openedResult = index
                openSearchResult(searchResults[index])
            }
        )
    }
    var detailHasFocus by remember { mutableStateOf(false) }
    // The rail item that last had focus. Not the same as the selected category: moving along
    // the rail without opening anything does not change the selected one. Saveable so returning from the sidebar, or from
    // a screen a category opened, comes back to the item the user left from.
    var railFocusCategoryName by rememberSaveable { mutableStateOf<String?>(null) }
    // The rail's item kept from the last visit (Remotes & Buttons, say) would otherwise be the one focus goes back
    // to, and focusing it opens it: the requested section is the rail's item too.
    remember(launchCategory) { if (launchCategory != null) railFocusCategoryName = launchCategory.name }
    // A section asked for by another page is held, by name, until the user presses a key: until then focus landing on
    // another rail item (however it gets there) can't open that item, and is sent back to the asked-for one.
    var launchHold by remember { mutableStateOf(launchCategory) }
    val keyPresses = remember { longArrayOf(0L) } // Fork: counts the user's key presses; a focus wait stops on one
    val railFocusCategory = railFocusCategoryName
        ?.let { name -> SettingsCategory.entries.firstOrNull { it.name == name } }
        // The name surviving is not enough. Which categories the rail shows depends on the profile
        // and on essential mode, so the one that was left can be gone by the time it is returned
        // to. Restoring to it would spend the whole retry window on an item that is not there.
        ?.takeIf { category -> visibleSections.any { it.category == category } }
        ?: selectedCategory
    // Already scrolled to that section's place in the list, so nothing scrolls on the way in.
    val railListState = rememberLazyListState(
        initialFirstVisibleItemIndex = launchCategory?.let { c -> (visibleSections.indexOfFirst { it.category == c } - 3).coerceAtLeast(0) } ?: 0
    )
    val railScope = rememberCoroutineScope()
    // Same for the side list's kept scroll position.
    remember(launchCategory) {
        launchCategory?.let { c -> railListState.requestScrollToItem((visibleSections.indexOfFirst { it.category == c } - 3).coerceAtLeast(0)) }
    }

    // The rail is a lazy list, so an item that has scrolled out of view has no attached requester
    // and cannot take focus. Bring it back into view first, then ask, retrying while it composes.
    // Without this, restoring to a scrolled out item silently failed and focus was left to the
    // geometric search, which is how coming back from the sidebar landed on the wrong item.
    var railHadFocus by remember { mutableStateOf(false) }
    var railFocusJob by remember { mutableStateOf<Job?>(null) }
    // The attempt whose fallback handed focus to the rail container, or 0. The container gaining
    // focus is what triggers a restoration, so without this the fallback asks for the same
    // unavailable item again instead of ending the attempt. Numbered rather than a flag so a
    // newer attempt cannot inherit an older one's mark.
    var railFallbackAttempt by remember { mutableLongStateOf(NO_RAIL_FALLBACK) }
    // The category an attempt is currently working towards, so that item can end the attempt when
    // it takes focus by any route. Only that item: cancelling on any other is how an earlier
    // version let the rail's own choice of child kill a restoration and drift away from the user.
    var railRestoringCategory by remember { mutableStateOf<SettingsCategory?>(null) }
    // Identifies an attempt. Cancellation is cooperative, so a stopped attempt can still run as
    // far as its next suspension point, and without this its cleanup would clear state belonging
    // to the attempt that replaced it.
    var railFocusAttempt by remember { mutableLongStateOf(0L) }
    val focusRailCategory: (SettingsCategory) -> Unit = { category ->
        railFocusJob?.cancel()
        railFocusJob = null
        // Cleared here, not only by the attempt that set it. A cancelled attempt is forbidden from
        // clearing it once the number has moved on, and an attempt that lands straight away never
        // sets one, so without this a target could outlive every attempt behind it.
        railRestoringCategory = null
        railFocusAttempt += 1L
        val attempt = railFocusAttempt
        // Try straight away first, without a coroutine: a suspension point before the request
        // leaves a gap for the rail to settle on a child of its own, and that child then records
        // itself as the item to come back to.
        //
        // The rail's own focusRestorer covers the ordinary case, where the item being returned to
        // is still composed and is the one the rail last had focus on. This is for what it cannot
        // do: a target that is off screen and so has no node to restore to, and a target that is
        // not the child the rail last held, such as the category a Back press names. Only those
        // reach the scroll and retry below.
        val landed = railFocusRequesters[category]
            ?.let { runCatching { it.requestFocus() }.getOrDefault(false) } ?: false
        if (!landed) {
            // Set before launching, so the attempt advertises its target from the start.
            railRestoringCategory = category
            railFocusJob = railScope.launch {
                try {
                    val index = visibleSections.indexOfFirst { it.category == category }
                    // Only when it is not on screen at all. An item that is even partly on screen
                    // can usually take focus as it is, and scrollToItem would drag it to the start
                    // of the viewport and move the whole rail under the user for nothing.
                    // Visibility is not the same as having an attached requester, which is what
                    // the retry below is for.
                    if (index >= 0 && !railListState.isItemVisible(index)) {
                        runCatching { railListState.scrollToItem(index) }
                    }
                    val deadline =
                        System.nanoTime() + SETTINGS_RAIL_FOCUS_RETRY_WINDOW_MS * 1_000_000L
                    var focused = false
                    while (!focused && attempt == railFocusAttempt && System.nanoTime() < deadline) {
                        focused = railFocusRequesters[category]
                            ?.let { runCatching { it.requestFocus() }.getOrDefault(false) } ?: false
                        if (!focused) withFrameNanos { }
                    }
                    // Only when the rail does not already hold focus. If it does, focus is
                    // somewhere sensible in it already, and asking the container again would
                    // neither move anything nor produce the transition that clears the mark.
                    if (!focused && !railHadFocus && attempt == railFocusAttempt) {
                        val handedOver = runCatching {
                            railContainerFocusRequester.requestFocus()
                        }.getOrDefault(false)
                        if (handedOver) railFallbackAttempt = attempt
                    }
                } finally {
                    // Also on cancellation, so a stopped attempt does not leave its target or its
                    // job behind, and only if this is still the current attempt.
                    if (attempt == railFocusAttempt) {
                        railRestoringCategory = null
                        railFocusJob = null
                    }
                }
            }
        }
    }

    // Back inside the options pane returns to the category rail before it leaves settings, the
    // way back inside a row returns to the start of that row. Anything the pane declares itself,
    // such as the integrations sub sections, composes later and so is asked first.
    BackHandler(enabled = detailHasFocus) {
        // Cleared up front rather than after the request. The rail reports its own focus a frame
        // later, and until it does a second quick press would be consumed here again instead of
        // leaving settings. The result of the request is deliberately not read: either way this
        // press was the step back, and with the flag already cleared the next one carries on out.
        detailHasFocus = false
        if (returnToSearch) {
            searchJump = null
            returnToSearch = false
            selectedCategory = SettingsCategory.SEARCH
            pendingContentFocusCategory = SettingsCategory.SEARCH
            pendingContentFocusRequestId += 1L
        } else {
            focusRailCategory(railFocusCategory)
        }
    }

    val focusManager = LocalFocusManager.current

    val sharingLaunch by com.nuvio.tv.settings.sharing.SharingLaunch.pending.collectAsStateWithLifecycle()
    LaunchedEffect(sharingLaunch) {
        if (sharingLaunch != null && visibleSections.any { it.category == SettingsCategory.SHARING }) {
            searchJump = null
            returnToSearch = false
            allowDetailAutofocus = true
            selectedCategory = SettingsCategory.SHARING; mobileDetailOpen = true
            pendingContentFocusCategory = SettingsCategory.SHARING
            pendingContentFocusRequestId += 1L
        }
    }

    // Opened at a page from elsewhere (the Sports top bar's gear opens Sports).
    val openAt by SettingsOpenAt.pending.collectAsStateWithLifecycle()
    LaunchedEffect(openAt) {
        val at = openAt ?: return@LaunchedEffect
        if (visibleSections.any { it.category == at }) {
            searchJump = null
            returnToSearch = false
            allowDetailAutofocus = true
            selectedCategory = at
            pendingContentFocusCategory = at
            pendingContentFocusRequestId += 1L
        }
        SettingsOpenAt.pending.value = null
    }

    // A page that sent the user here for one section (nuTube's gear): open on it.
    val requestedCategory by com.nuvio.tv.launcher.SettingsCategoryLaunch.pending.collectAsStateWithLifecycle()
    LaunchedEffect(requestedCategory, visibleSections) {
        val wanted = requestedCategory ?: return@LaunchedEffect
        val section = com.nuvio.tv.launcher.SettingsCategoryLaunch.pendingSection
        com.nuvio.tv.launcher.SettingsCategoryLaunch.pendingSection = null
        if (visibleSections.any { it.category == wanted }) {
            searchJump = section?.let { SettingsSearchJump(SettingsSearchDestination(wanted, it.name), context.getString(it.title)) }
            returnToSearch = false
            allowDetailAutofocus = true
            selectedCategory = wanted; mobileDetailOpen = true
            railFocusCategoryName = wanted.name
            launchHold = wanted
            pendingContentFocusCategory = wanted.takeIf { section == null } // The section takes focus itself
            pendingContentFocusRequestId += 1L
        }
        com.nuvio.tv.launcher.SettingsCategoryLaunch.pending.value = null
    }

    // A VPN file opened from a file manager: show the VPN page, which imports it.
    val openedVpnFile by VpnOpenedFile.pending.collectAsStateWithLifecycle()
    LaunchedEffect(openedVpnFile) {
        if (openedVpnFile != null && visibleSections.any { it.category == SettingsCategory.VPN }) {
            searchJump = null
            returnToSearch = false
            allowDetailAutofocus = true
            selectedCategory = SettingsCategory.VPN; mobileDetailOpen = true
            pendingContentFocusCategory = SettingsCategory.VPN
            pendingContentFocusRequestId += 1L
        }
    }

    LaunchedEffect(visibleSections) {
        if (visibleSections.none { it.category == selectedCategory }) {
            selectedCategory = visibleSections.firstOrNull { it.category != SettingsCategory.SEARCH }?.category ?: SettingsCategory.APPEARANCE
        }
    }

    LaunchedEffect(Unit) {
        // Categories such as plugins and addons open a destination of their own, so Settings leaves
        // composition and comes back with nothing asking for the options pane: the rail is simply
        // the first thing able to take focus. Landing there loses the user's place for a trip they
        // did not take through the rail. The saved flag says the pane was where they were, so aim
        // for it and leave the rail to the case where it really was the last thing focused.
        if (searchJump != null) {
            // Already on its way to one setting.
        } else if (allowDetailAutofocus) {
            pendingContentFocusCategory = selectedCategory
            pendingContentFocusRequestId += 1L
        } else {
            runCatching { railContainerFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(searchJump) {
        val jump = searchJump ?: return@LaunchedEffect
        val opened = withTimeoutOrNull(SETTINGS_SEARCH_JUMP_TIMEOUT_MS) {
            snapshotFlow { jump.landed }.first { it }
        } ?: false
        if (!opened && searchJump === jump) {
            searchJump = null
            pendingContentFocusCategory = selectedCategory
            pendingContentFocusRequestId += 1L
        }
    }

    LaunchedEffect(pendingContentFocusRequestId) {
        val category = pendingContentFocusCategory ?: return@LaunchedEffect
        delay(SETTINGS_DETAIL_FOCUS_DELAY_MS)
        // Asked once per frame until the pane takes focus or the window closes, rather than
        // betting on one fixed delay. The pane is not always laid out when the delay expires,
        // and the fallback below moves by direction, which lands wherever is nearest the rail
        // row the user came from, usually the middle of the options.
        var requested = false
        val target = contentFocusRequesters[category]
        val pressesAtStart = keyPresses[0]
        val deadline = System.nanoTime() + SETTINGS_DETAIL_FOCUS_RETRY_WINDOW_MS * 1_000_000L
        while (target != null && !requested && keyPresses[0] == pressesAtStart && System.nanoTime() < deadline) {
            requested = runCatching { target.requestFocus() }.getOrDefault(false)
            if (!requested) withFrameNanos { }
        }
        if (!requested && keyPresses[0] == pressesAtStart) {
            // The detail pane sits at the END of the rail: to its right in LTR, to its left in RTL.
            focusManager.moveFocus(
                when {
                    isHorizonStyle -> FocusDirection.Down
                    isRtl -> FocusDirection.Left
                    else -> FocusDirection.Right
                }
            )
            // Fork: a move made before the page is laid out can land on the rail's next section instead
            // (Launcher Settings opening on Remote & Buttons). Then keep the user on the section they asked for.
            withFrameNanos { }
            if (!detailHasFocus && keyPresses[0] == pressesAtStart) focusRailCategory(category)
        }
        // A key press while the page was loading means the user moved on: focus stays where they put it.
        pendingContentFocusCategory = null
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) { launchHold = null; keyPresses[0]++ }; false }
            .pageBackground()
            .padding(
                start = com.nuvio.tv.mobile.mobileDp(if (NuvioTheme.skin.sideMenuPill) SKIN_PAGE_START else NuvioTheme.spacing.xxl, 0.dp), // Full width on the phone
                end = com.nuvio.tv.mobile.mobileDp(if (NuvioTheme.skin.sideMenuPill) NuvioTheme.spacing.md else NuvioTheme.spacing.xxl, 0.dp),
                top = com.nuvio.tv.mobile.mobileDp(if (showBuiltInHeader) NuvioTheme.spacing.xl else 68.dp, 0.dp),
                bottom = com.nuvio.tv.mobile.mobileDp(NuvioTheme.spacing.xl, 0.dp)
            )
    ) {
        SettingsWorkspaceSurface(
            modifier = Modifier
                .fillMaxSize()
        ) {

            val onSectionClick: (SettingsSectionSpec) -> Unit = { section ->
                if (section.category != SettingsCategory.SEARCH) onSettingsQueryChange("")
                searchJump = null
                returnToSearch = false
                if (section.category == SettingsCategory.INTEGRATION) {
                    integrationSection = IntegrationSettingsSection.Hub
                    integrationHubReturnSection = IntegrationSettingsSection.Hub
                }
                allowDetailAutofocus = true
                selectedCategory = section.category
                pendingContentFocusCategory = section.category
                pendingContentFocusRequestId += 1L
            }

            var focusedTabCategory by remember { mutableStateOf<SettingsCategory?>(null) }
            val selectFocusedTab: (SettingsCategory) -> Unit = { category ->
                val held = launchHold
                if (held != null && category != held) {
                    runCatching { railFocusRequesters[held]?.requestFocus() }
                } else if (selectedCategory != category) {
                    if (category != SettingsCategory.SEARCH) onSettingsQueryChange("")
                    searchJump = null
                    returnToSearch = false
                    if (category == SettingsCategory.INTEGRATION) {
                        integrationSection = IntegrationSettingsSection.Hub
                        integrationHubReturnSection = IntegrationSettingsSection.Hub
                    }
                    allowDetailAutofocus = false
                    selectedCategory = category
                }
            }

            val onRailItemFocused: (SettingsCategory) -> Unit = { category ->
                val restoringTo = railRestoringCategory
                if (category == restoringTo) {
                    // Cleared here rather than waiting for the attempt to reach its next suspension point. The
                    // attempt is left running: it ends on its own once the request lands, and a directional press
                    // stops it early.
                    railRestoringCategory = null
                    railFocusCategoryName = category.name
                } else if (restoringTo == null) {
                    railFocusCategoryName = category.name
                }
                focusedTabCategory = category
            }

            LaunchedEffect(focusedTabCategory) {
                val category = focusedTabCategory ?: return@LaunchedEffect
                // Fork: always wait for focus to rest. Opening a page straight away after a slow step (every step on
                // a low-powered box) built each page passed through and held up the next key presses.
                delay(SETTINGS_RAIL_SELECT_SETTLE_MS)
                // Nor while the rail is still scrolling to the item: building a page takes long enough to hold up a few
                // frames, which made the slide stop short and jump the rest of the way.
                if (railListState.isScrollInProgress) {
                    snapshotFlow { railListState.isScrollInProgress }.first { !it }
                    if (isHorizonStyle) delay(SETTINGS_RAIL_SELECT_SETTLE_MS) // The tab bar's pill glides on after the scroll
                }
                selectFocusedTab(category)
            }

            if (com.nuvio.tv.mobile.rememberIsMobileView() && !mobileDetailOpen) { // The phone's Settings list (mobile/MobileSettingsList.kt)
                com.nuvio.tv.mobile.MobileSettingsList(
                    state = mobileListState,
                    entries = visibleSections.mapIndexed { index, section ->
                        com.nuvio.tv.mobile.MobileSettingsEntry(
                            title = section.title, icon = section.icon, rawIconRes = section.rawIconRes,
                            startsGroup = visibleCategories.startsNewGroup(index),
                            onClick = { onSectionClick(section); mobileDetailOpen = true },
                        )
                    },
                )
            } else if (isHorizonStyle) {
                var topBarCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
                var focusedTabBounds by remember { mutableStateOf<Rect?>(null) }
                val density = LocalDensity.current

                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (com.nuvio.tv.mobile.rememberIsMobileView()) Modifier.size(0.dp) else Modifier) // No tab rail on the phone
                            .onGloballyPositioned { topBarCoordinates = it }
                    ) {
                        focusedTabBounds?.let { bounds ->
                            val glideSpec = tween<Float>(durationMillis = 250, easing = FastOutSlowInEasing)
                            val pillLeft by animateFloatAsState(bounds.left, glideSpec, label = "pillLeft")
                            val pillTop by animateFloatAsState(bounds.top, glideSpec, label = "pillTop")
                            val pillWidth by animateFloatAsState(bounds.width, glideSpec, label = "pillWidth")
                            val pillHeight by animateFloatAsState(bounds.height, glideSpec, label = "pillHeight")
                            val pillAlpha by animateFloatAsState(
                                targetValue = if (railHadFocus) 1f else 0f,
                                animationSpec = tween(durationMillis = 200),
                                label = "pillAlpha"
                            )
                            Box(
                                modifier = Modifier
                                    .align(AbsoluteAlignment.TopLeft)
                                    .absoluteOffset { IntOffset(pillLeft.roundToInt(), pillTop.roundToInt()) }
                                    .size(
                                        width = with(density) { pillWidth.toDp() },
                                        height = with(density) { pillHeight.toDp() }
                                    )
                                    .graphicsLayer { alpha = pillAlpha }
                                    .clip(RoundedCornerShape(SettingsPillRadius))
                                    .background(NuvioTheme.colors.Secondary)
                            )
                        }
                        LazyRow(
                            state = railListState,
                            modifier = Modifier
                                .settingsRowArrowRoom(railListState)
                                .focusRequester(railContainerFocusRequester)
                                // Lets the rail resolve its own focus enter to the item that was on it when
                                // it last lost focus. Without this the enter is resolved by stepping on from
                                // whatever holds focus, which lands an item further along and drags the rail
                                // with it. It agrees with focusRailCategory rather than competing with it:
                                // both name the item the rail was left on. It cannot restore an item that is
                                // no longer composed, which is what the retry there is for.
                                .focusRestorer()
                                .fillMaxWidth()
                                .onFocusChanged { state ->
                                    val justGainedFocus = !railHadFocus && state.hasFocus
                                    railHadFocus = state.hasFocus
                                    if (justGainedFocus) {
                                        if (railFallbackAttempt == railFocusAttempt) {
                                            railFallbackAttempt = NO_RAIL_FALLBACK
                                        } else {
                                            // Fork: posted, not called inside this focus callback. A request made while Android is still
                                            // handing focus in made it count that hand-in as failed and search on to the next row (Launcher
                                            // Settings landing on Remote & Buttons). It still runs before the next frame.
                                            railScope.launch { focusRailCategory(railFocusCategory) }
                                        }
                                    }
                                }
                                .onPreviewKeyEvent { event ->
                                    // The user moving is the one signal that is unambiguously
                                    // theirs, unlike a focus change, which the rail also produces
                                    // on its own. Stop a restoration still retrying.
                                    if (event.type == KeyEventType.KeyDown && event.key.isDirection()) {
                                        // Retired by number as well as cancelled. The loops check the
                                        // attempt number rather than isActive, so bumping it is what
                                        // actually stops them; the cancel is just the quicker of the
                                        // two.
                                        railFocusAttempt += 1L
                                        railFocusJob?.cancel()
                                        railFocusJob = null
                                        railRestoringCategory = null
                                    }
                                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                                        focusedTabCategory?.let(selectFocusedTab)
                                        allowDetailAutofocus = true
                                    }
                                    false
                                },
                            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm, Alignment.CenterHorizontally),
                            contentPadding = PaddingValues(horizontal = NuvioTheme.spacing.md, vertical = NuvioTheme.spacing.xs)
                        ) {
                            itemsIndexed(
                                items = visibleSections,
                                key = { _, section -> section.category }
                            ) { index, section ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (visibleCategories.startsNewGroup(index)) {
                                        SettingsTopBarDivider()
                                    }
                                    if (section.category == SettingsCategory.SEARCH) {
                                        SettingsSearchField(
                                            query = settingsQuery,
                                            onQueryChange = onSettingsQueryChange,
                                            placeholder = section.title,
                                            focusRequester = railFocusRequesters.getValue(section.category),
                                            onFocused = { onRailItemFocused(section.category) },
                                            onEdit = { selectFocusedTab(section.category) },
                                            onSubmit = { if (searchResults.isNotEmpty()) onSectionClick(section) },
                                            modifier = Modifier.width(SettingsSearchTabWidth),
                                            onFocusedPositioned = { position ->
                                                topBarCoordinates?.let { focusedTabBounds = it.localBoundingBoxOf(position, clipBounds = false) }
                                            }
                                        )
                                    } else {
                                        SettingsTopBarTab(
                                            title = section.title,
                                            icon = section.icon,
                                            rawIconRes = section.rawIconRes,
                                            isSelected = selectedCategory == section.category,
                                            focusRequester = railFocusRequesters[section.category],
                                            onClick = { onSectionClick(section) },
                                            onFocused = { onRailItemFocused(section.category) },
                                            onFocusedTabPositioned = { tabCoordinates ->
                                                topBarCoordinates?.let { container ->
                                                    focusedTabBounds = container.localBoundingBoxOf(tabCoordinates, clipBounds = false)
                                                }
                                            },
                                            suppressSelectedVisual = railHadFocus
                                                && focusedTabCategory != null
                                                && focusedTabCategory != section.category
                                        )
                                    }
                                }
                            }
                        }
                        SettingsHorizontalScrollIndicators(state = railListState)
                    }

                    if (com.nuvio.tv.mobile.rememberIsMobileView()) { // Back arrow and section name above the opened section
                        com.nuvio.tv.mobile.MobileSettingsHeader(
                            title = visibleSections.firstOrNull { it.category == selectedCategory }?.title ?: "",
                            onBack = { mobileDetailOpen = false },
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .onFocusChanged { state ->
                                detailHasFocus = state.hasFocus
                                if (state.hasFocus && !allowDetailAutofocus) {
                                    focusRailCategory(railFocusCategory)
                                }
                            }
                    ) {
                        AnimatedContent(
                            targetState = selectedCategory,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxHeight()
                                .widthIn(max = 880.dp)
                                .fillMaxWidth(),
                            transitionSpec = {
                                val order = visibleSections.map { it.category }
                                val forward = order.indexOf(targetState) >= order.indexOf(initialState)
                                val toStart = forward != isRtl
                                (slideInHorizontally(
                                    animationSpec = tween(SETTINGS_DETAIL_ANIM_IN_DURATION_MS, easing = FastOutSlowInEasing)
                                ) { fullWidth -> if (toStart) fullWidth / 4 else -fullWidth / 4 } +
                                    fadeIn(tween(SETTINGS_DETAIL_ANIM_IN_DURATION_MS)))
                                    .togetherWith(
                                        slideOutHorizontally(
                                            animationSpec = tween(SETTINGS_DETAIL_ANIM_OUT_DURATION_MS, easing = FastOutSlowInEasing)
                                        ) { fullWidth -> if (toStart) -fullWidth / 4 else fullWidth / 4 } +
                                            fadeOut(tween(SETTINGS_DETAIL_ANIM_OUT_DURATION_MS))
                                    )
                            },
                            label = "settingsDetailTransition"
                        ) { animatedCategory ->
                            SettingsDetailPane(
                                selectedCategory = animatedCategory,
                                searchPane = searchPane,
                                searchJump = searchJump?.takeIf { it.destination.category == animatedCategory },
                                isEssentialMode = isEssentialMode,
                                isAddonManagementReadOnly = isAddonManagementReadOnly,
                                allowDetailAutofocus = allowDetailAutofocus,
                                contentFocusRequesters = contentFocusRequesters,
                                experienceModeViewModel = experienceModeViewModel,
                                integrationSection = integrationSection,
                                onSelectIntegrationSection = { section ->
                                    if (section != IntegrationSettingsSection.Hub) {
                                        integrationHubReturnSection = section
                                    }
                                    integrationSection = section
                                },
                                integrationHubReturnSection = integrationHubReturnSection,
                                integrationHubFocusRequester = integrationHubFocusRequester,
                                integrationDebridFocusRequester = integrationDebridFocusRequester,
                                integrationUsenetFocusRequester = integrationUsenetFocusRequester,
                                integrationTmdbFocusRequester = integrationTmdbFocusRequester,
                                integrationMdbListFocusRequester = integrationMdbListFocusRequester,
                                integrationAnimeSkipFocusRequester = integrationAnimeSkipFocusRequester,
                                integrationNotflixFocusRequester = integrationNotflixFocusRequester,
                                onSharingBack = {detailHasFocus=false;allowDetailAutofocus=false;focusRailCategory(SettingsCategory.SHARING)},
                                onNavigateToManageProfiles = onNavigateToManageProfiles,
                                onNavigateToAddons = onNavigateToAddons,
                                onNavigateToPlugins = onNavigateToPlugins,
                                onNavigateToCatalogOrder = onNavigateToCatalogOrder,
                                onNavigateToCollections = onNavigateToCollections,
                                onNavigateToDiscoverTaste = onNavigateToDiscoverTaste,
                                onNavigateToDiscoverRoute = onNavigateToDiscoverRoute,
                                onNavigateToAuthQrSignIn = onNavigateToAuthQrSignIn,
                                onNavigateToSupportersContributors = onNavigateToSupportersContributors,
                                onNavigateToLicensesAttributions = onNavigateToLicensesAttributions,
                                isPrimaryProfile = isPrimaryProfileActive,
                                onNavigateToWatchParty = onNavigateToWatchParty,
                                onNavigateToSportsTeams = onNavigateToSportsTeams,
                                collectionManagerReturnToken = collectionManagerReturnToken
                            )
                        }
                    }
                }
            } else {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)
            ) {
                Box(
                    modifier = Modifier
                        .width(220.dp)
                        .fillMaxHeight()
                ) {
                    LazyColumn(
                        state = railListState,
                        modifier = Modifier
                            .focusRequester(railContainerFocusRequester)
                            // Lets the rail resolve its own focus enter to the item that was on it when
                            // it last lost focus. Without this the enter is resolved by stepping on from
                            // whatever holds focus, which lands an item further along and drags the rail
                            // with it. It agrees with focusRailCategory rather than competing with it:
                            // both name the item the rail was left on. It cannot restore an item that is
                            // no longer composed, which is what the retry there is for.
                            .focusRestorer()
                            // Fork: the launcher's longer rail scrolls and runs the full height, as the settings beside
                            // it do; a cut-off button at an edge shows there is more (no arrows over the buttons).
                            .fillMaxSize()
                            .onFocusChanged { state ->
                                val justGainedFocus = !railHadFocus && state.hasFocus
                                railHadFocus = state.hasFocus
                                if (justGainedFocus) {
                                    if (railFallbackAttempt == railFocusAttempt) {
                                        railFallbackAttempt = NO_RAIL_FALLBACK
                                    } else {
                                        // Fork: posted, not called inside this focus callback. A request made while Android is still
                                        // handing focus in made it count that hand-in as failed and search on to the next row (Launcher
                                        // Settings landing on Remote & Buttons). It still runs before the next frame.
                                        railScope.launch { focusRailCategory(railFocusCategory) }
                                    }
                                }
                            }
                            .onPreviewKeyEvent { event ->
                                // The user moving is the one signal that is unambiguously theirs,
                                // unlike a focus change, which the rail also produces on its own.
                                // Stop a restoration still retrying.
                                if (event.type == KeyEventType.KeyDown && event.key.isDirection()) {
                                    // Retired by number as well as cancelled. The loops check the
                                    // attempt number rather than isActive, so bumping it is what
                                    // actually stops them; the cancel is just the quicker of the
                                    // two.
                                    railFocusAttempt += 1L
                                    railFocusJob?.cancel()
                                    railFocusJob = null
                                    railRestoringCategory = null
                                }
                                val toDetailKey = if (isRtl) Key.DirectionLeft else Key.DirectionRight
                                if (event.type == KeyEventType.KeyDown && event.key == toDetailKey) {
                                    val pendingSection = focusedTabCategory
                                        ?.takeIf { it != selectedCategory || !allowDetailAutofocus }
                                        ?.let { category -> visibleSections.firstOrNull { it.category == category } }
                                    if (focusedTabCategory == SettingsCategory.SEARCH && searchResults.isEmpty()) {
                                        true // Nothing on the page to go to yet
                                    } else if (pendingSection != null) {
                                        onSectionClick(pendingSection)
                                        true
                                    } else {
                                        allowDetailAutofocus = true
                                        false
                                    }
                                } else {
                                    false
                                }
                            },
                        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)
                    ) {
                        itemsIndexed(
                            items = visibleSections,
                            key = { _, section -> section.category }
                        ) { index, section ->
                            Column {
                                if (visibleCategories.startsNewGroup(index)) {
                                    SettingsRailDivider()
                                }
                                if (section.category == SettingsCategory.SEARCH) {
                                    SettingsSearchField(
                                        query = settingsQuery,
                                        onQueryChange = onSettingsQueryChange,
                                        placeholder = section.title,
                                        focusRequester = railFocusRequesters.getValue(section.category),
                                        onFocused = { onRailItemFocused(section.category) },
                                        onEdit = { selectFocusedTab(section.category) },
                                        onSubmit = { if (searchResults.isNotEmpty()) onSectionClick(section) }
                                    )
                                } else {
                                    SettingsRailButton(
                                        onFocused = { onRailItemFocused(section.category) },
                                        title = section.title,
                                        icon = section.icon,
                                        rawIconRes = section.rawIconRes,
                                        isSelected = selectedCategory == section.category,
                                        focusRequester = railFocusRequesters[section.category],
                                        onClick = { onSectionClick(section) },
                                        suppressSelectedVisual = railHadFocus
                                            && focusedTabCategory != null
                                            && focusedTabCategory != section.category
                                    )
                                }
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .onKeyEvent { event ->
                            val toRailKey = if (isRtl) Key.DirectionRight else Key.DirectionLeft
                            if (event.type == KeyEventType.KeyDown && event.key == toRailKey) {
                                val movedLeft = focusManager.moveFocus(if (isRtl) FocusDirection.Right else FocusDirection.Left)
                                if (!movedLeft) {
                                    allowDetailAutofocus = false
                                    focusRailCategory(railFocusCategory)
                                }
                                true
                            } else {
                                false
                            }
                        }
                        .onFocusChanged { state ->
                            detailHasFocus = state.hasFocus
                            if (state.hasFocus && !allowDetailAutofocus) {
                                focusRailCategory(railFocusCategory)
                            }
                        }
                ) {
                    SettingsDetailPane(
                        selectedCategory = selectedCategory,
                        searchPane = searchPane,
                        searchJump = searchJump?.takeIf { it.destination.category == selectedCategory },
                        isEssentialMode = isEssentialMode,
                        isAddonManagementReadOnly = isAddonManagementReadOnly,
                        allowDetailAutofocus = allowDetailAutofocus,
                        contentFocusRequesters = contentFocusRequesters,
                        experienceModeViewModel = experienceModeViewModel,
                        integrationSection = integrationSection,
                        onSelectIntegrationSection = { section ->
                            if (section != IntegrationSettingsSection.Hub) {
                                integrationHubReturnSection = section
                            }
                            integrationSection = section
                        },
                        integrationHubReturnSection = integrationHubReturnSection,
                        integrationHubFocusRequester = integrationHubFocusRequester,
                        integrationDebridFocusRequester = integrationDebridFocusRequester,
                        integrationUsenetFocusRequester = integrationUsenetFocusRequester,
                        integrationTmdbFocusRequester = integrationTmdbFocusRequester,
                        integrationMdbListFocusRequester = integrationMdbListFocusRequester,
                        integrationAnimeSkipFocusRequester = integrationAnimeSkipFocusRequester,
                        integrationNotflixFocusRequester = integrationNotflixFocusRequester,
                        onSharingBack = {detailHasFocus=false;allowDetailAutofocus=false;focusRailCategory(SettingsCategory.SHARING)},
                        onNavigateToManageProfiles = onNavigateToManageProfiles,
                        onNavigateToAddons = onNavigateToAddons,
                        onNavigateToPlugins = onNavigateToPlugins,
                        onNavigateToCatalogOrder = onNavigateToCatalogOrder,
                        onNavigateToCollections = onNavigateToCollections,
                        onNavigateToDiscoverTaste = onNavigateToDiscoverTaste,
                        onNavigateToDiscoverRoute = onNavigateToDiscoverRoute,
                        onNavigateToAuthQrSignIn = onNavigateToAuthQrSignIn,
                        onNavigateToSupportersContributors = onNavigateToSupportersContributors,
                        onNavigateToLicensesAttributions = onNavigateToLicensesAttributions,
                        isPrimaryProfile = isPrimaryProfileActive,
                        onNavigateToWatchParty = onNavigateToWatchParty,
                        onNavigateToSportsTeams = onNavigateToSportsTeams,
                                collectionManagerReturnToken = collectionManagerReturnToken
                    )
                }
            }
            }
        }
    }
}

/**
 * Whether the item at [index] is on screen at all. Used to decide whether the rail has to be
 * scrolled before an item can be reached, not whether the item can take focus: being listed here
 * does not promise an attached requester, which is what the retry after the scroll is for.
 */
private fun LazyListState.isItemVisible(index: Int): Boolean =
    layoutInfo.visibleItemsInfo.any { it.index == index }

/** Whether [this] is one of the directional keys, so a press of it means the user is moving. */
private fun Key.isDirection(): Boolean =
    this == Key.DirectionUp ||
        this == Key.DirectionDown ||
        this == Key.DirectionLeft ||
        this == Key.DirectionRight

/** A Settings page to open on arrival (set just before navigating to Settings). */
internal object SettingsOpenAt {
    val pending = kotlinx.coroutines.flow.MutableStateFlow<SettingsCategory?>(null)
}

/** Glass, Material: the page starts 18 dp under the menu's end, so this leaves 8 dp between the pill and the panel. */
private val SKIN_PAGE_START = 26.dp
