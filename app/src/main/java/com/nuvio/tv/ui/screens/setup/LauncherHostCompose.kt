package com.nuvio.tv.ui.screens.setup

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.nuvio.tv.core.launcher.LauncherHost
import com.nuvio.tv.core.launcher.LauncherSetup
import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.ui.screens.home.HomeViewModel

/**
 * The launcher's Compose hooks for `MainActivity`, kept here so `MainActivity.kt` only needs a call to each.
 * See `LAUNCHER_RULES.md`.
 */

/**
 * The first-run setup (Home app, Home button, notifications), with Nuvio sign-in at its start when [needsSignIn]
 * ([onSignInFinished]: the caller's sign-in follow-up, which starts the account sync). An update can quietly
 * switch the Home button override off: if it was on and is off now, the setup reopens at the checklist with
 * a notice instead of leaving Home on the stock launcher.
 *
 * Draws the wizard while it is needed and returns true; the caller shows nothing else then.
 */
@Composable
fun LauncherSetupGate(activity: ComponentActivity, needsSignIn: Boolean, onSignInFinished: () -> Unit): Boolean {
    if (com.nuvio.tv.mobile.rememberIsMobileView()) {
        // The mobile view has no launcher setup (no Home button to take over). Mark it done, so turning
        // the phone sideways later does not bring the wizard up either.
        LaunchedEffect(Unit) { LauncherSetupWizardPrefs.markDone(activity) }
        return false
    }
    var showLauncherSetup by remember {
        LauncherSetup.checkOverrideLost(activity)
        mutableStateOf(!LauncherSetupWizardPrefs.isDone(activity))
    }
    // Settings → Launcher → Home Button opens the whole setup again (LauncherSetupWizardPrefs.openFromStart).
    // Only requests made after this point: an activity restart must not replay an old one.
    val handledRequests = remember { LauncherSetupWizardPrefs.openRequests.value }
    val openRequest by LauncherSetupWizardPrefs.openRequests.collectAsState()
    LaunchedEffect(openRequest) { if (openRequest > handledRequests) showLauncherSetup = true }
    if (showLauncherSetup) {
        LauncherSetupWizard(
            needsSignIn = needsSignIn,
            onSignInFinished = onSignInFinished,
            onFinished = {
                LauncherSetupWizardPrefs.markDone(activity)
                showLauncherSetup = false
            }
        )
    }
    return showLauncherSetup
}

/**
 * Navigation reacts to the launcher's requests: the Home key / a HOME launch always lands on Home, scrolled
 * to the top, whatever screen (tab, detail page, search, settings, player) is showing; the Apps button opens
 * the Apps page; a remote button mapped to open a page (Search, Library, Settings, the TV guide) goes there.
 */
@Composable
fun LauncherNavigationEffects(
    host: LauncherHost,
    navController: NavHostController,
    layoutChosen: Boolean?,
    actualRoute: String?,
    /** Fork: the profile in use's "Open the App On" page (or Home), for a wake-up (StartPageReturn). */
    startRoute: () -> String = { Screen.Home.route },
) {
    SideEffect { com.nuvio.tv.core.launcher.NavigationSounds.route = actualRoute }
    LauncherWakeFocusRescue(navController, layoutChosen)
    val homeRequestNonce by host.pendingHomeRequestNonce.collectAsStateWithLifecycle()
    var pendingHomeScrollReset by remember { mutableStateOf(false) }
    // Notflix Launcher: this effect also re-runs when layoutChosen changes, which replayed the last Home press
    // at random moments (Home jumped back to the top mid-browse). Each press is handled once.
    LaunchedEffect(homeRequestNonce, layoutChosen) {
        if (homeRequestNonce == 0 || layoutChosen != true) return@LaunchedEffect
        // Fork: a request already acted on isn't repeated when the screens are rebuilt. After a profile
        // switch they open on that profile's own page, which this used to replace with Home.
        if (homeRequestNonce == host.handledHomeRequestNonce) return@LaunchedEffect
        host.handledHomeRequestNonce = homeRequestNonce
        // Fork: the Home the TV sends as it wakes opens the start page instead (StartPageReturn).
        if (com.nuvio.tv.core.launcher.StartPageReturn.takeWake() || com.nuvio.tv.core.launcher.StartPageReturn.partOfWake()) {
            val target = startRoute()
            if (target != Screen.Home.route) {
                com.nuvio.tv.core.launcher.StartPageReturn.open(navController, target)
                return@LaunchedEffect
            }
        }
        if (navController.currentDestination?.route == Screen.Home.route) {
            requestHomeScrollToTop(navController)
            return@LaunchedEffect
        }
        // Reset only once Home is the current destination; Home restores its own saved
        // scroll position, so the reset has to land after that restore.
        pendingHomeScrollReset = true
        val popped = navController.popBackStack(Screen.Home.route, inclusive = false)
        if (!popped) {
            navController.navigate(Screen.Home.route) {
                popUpTo(navController.graph.startDestinationId) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }
    // Fork: woken with no Home from the TV: open the start page once the screen is on and the launcher shows.
    val wakePending by com.nuvio.tv.core.launcher.StartPageReturn.pending.collectAsStateWithLifecycle()
    val screenOn by com.nuvio.tv.core.launcher.StartPageReturn.screenOn.collectAsStateWithLifecycle()
    LaunchedEffect(wakePending, screenOn, layoutChosen) {
        if (!wakePending || !screenOn || layoutChosen != true) return@LaunchedEffect
        if (!com.nuvio.tv.core.launcher.StartPageReturn.takeWake()) return@LaunchedEffect
        val target = startRoute()
        // Home as the start page: the usual Home request (top of Home), which sees it's part of the wake.
        if (target == Screen.Home.route) host.pendingHomeRequestNonce.value += 1
        else com.nuvio.tv.core.launcher.StartPageReturn.open(navController, target)
    }
    val openAppsNonce by host.pendingOpenAppsNonce.collectAsStateWithLifecycle()
    LaunchedEffect(openAppsNonce, layoutChosen) {
        if (openAppsNonce == 0 || layoutChosen != true) return@LaunchedEffect
        if (navController.currentDestination?.route == Screen.Apps.route) return@LaunchedEffect
        navController.navigate(Screen.Apps.route) {
            popUpTo(navController.graph.startDestinationId) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    // The remote's Settings button: Home (as it was, not scrolled back) with the gear panel open over it.
    val quickSettingsNonce by host.pendingQuickSettingsNonce.collectAsStateWithLifecycle()
    LaunchedEffect(quickSettingsNonce, layoutChosen) {
        if (quickSettingsNonce == 0 || layoutChosen != true) return@LaunchedEffect
        if (navController.currentDestination?.route != Screen.Home.route &&
            !navController.popBackStack(Screen.Home.route, inclusive = false)
        ) {
            navController.navigate(Screen.Home.route) {
                popUpTo(navController.graph.startDestinationId) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
        com.nuvio.tv.core.launcher.GearPanelRequest.openMenu()
    }
    val mappedRoute by host.pendingMappedRouteRequest.collectAsStateWithLifecycle()
    val mappedRouteNonce by host.pendingMappedRouteNonce.collectAsStateWithLifecycle()
    LaunchedEffect(mappedRoute, mappedRouteNonce, layoutChosen) {
        val targetRoute = mappedRoute ?: return@LaunchedEffect
        if (layoutChosen != true) return@LaunchedEffect
        host.pendingMappedRouteRequest.value = null
        if (navController.currentDestination?.route == targetRoute) return@LaunchedEffect
        if (!navController.popBackStack(targetRoute, inclusive = false)) {
            navController.navigate(targetRoute) {
                popUpTo(navController.graph.startDestinationId) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }
    LaunchedEffect(pendingHomeScrollReset, actualRoute) {
        if (!pendingHomeScrollReset || actualRoute != Screen.Home.route) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        requestHomeScrollToTop(navController)
        pendingHomeScrollReset = false
    }
}

/**
 * Double-tapping Home asks for the profile switcher. Consumed on read so a later recomposition (or
 * returning from the switcher) cannot repeat it. [onSwitch] decides whether switching makes sense.
 */
@Composable
fun LauncherProfileSwitchEffect(host: LauncherHost, onSwitch: () -> Unit) {
    val profileSwitchRequested by host.pendingProfileSwitchRequest.collectAsStateWithLifecycle()
    LaunchedEffect(profileSwitchRequested) {
        if (!profileSwitchRequested) return@LaunchedEffect
        host.pendingProfileSwitchRequest.value = false
        onSwitch()
    }
}

/**
 * Asks Home to drop its saved scroll/focus state and scroll back to the first row. Safe to call when Home
 * is not the current destination: the reset is stored on the Home ViewModel and applied the next time its
 * content is composed.
 */
private fun requestHomeScrollToTop(navController: NavHostController) {
    val homeEntry = try {
        navController.getBackStackEntry(Screen.Home.route)
    } catch (_: IllegalArgumentException) {
        // "home" not yet on the back stack (e.g. nav graph not fully initialized).
        return
    }
    // HomeViewModel is @HiltViewModel, so it must come from Hilt's factory: a plain
    // ViewModelProvider(entry) only works if the Home screen already created the instance.
    var context = navController.context
    while (context is android.content.ContextWrapper && context !is androidx.activity.ComponentActivity) {
        context = context.baseContext
    }
    val activity = context as? androidx.activity.ComponentActivity ?: return
    val factory = dagger.hilt.android.internal.lifecycle.HiltViewModelFactory.createInternal(
        activity,
        homeEntry,
        homeEntry.arguments,
        homeEntry.defaultViewModelProviderFactory,
    )
    androidx.lifecycle.ViewModelProvider(
        homeEntry.viewModelStore,
        factory,
        homeEntry.defaultViewModelCreationExtras,
    )[HomeViewModel::class.java].requestScrollToTop()
}

/**
 * Puts focus back on Home when the TV has woken (or the window has regained focus) and Home is resumed with nothing
 * focused, so the remote works without a second Home press. It looks only after a wake, a window regaining focus or
 * a first remote key, and acts only when Home is showing, the window has focus and nothing at all is focused: a
 * focused item, a dialog or another page is left alone ([com.nuvio.tv.core.launcher.WakeFocusRescue]).
 */
@Composable
private fun LauncherWakeFocusRescue(navController: NavHostController, layoutChosen: Boolean?) {
    val context = LocalContext.current
    LaunchedEffect(layoutChosen) {
        if (layoutChosen != true) return@LaunchedEffect
        val activity = generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }
            .firstNotNullOfOrNull { it as? ComponentActivity } ?: return@LaunchedEffect
        com.nuvio.tv.core.launcher.WakeFocusRescue.checks.collectLatest { afterMs ->
            delay(afterMs)
            if (com.nuvio.tv.core.launcher.WakeFocusRescue.anyFocused) return@collectLatest
            if (navController.currentDestination?.route != Screen.Home.route) return@collectLatest
            if (!activity.hasWindowFocus()) return@collectLatest
            if (!activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return@collectLatest
            requestHomeScrollToTop(navController)
        }
    }
}
