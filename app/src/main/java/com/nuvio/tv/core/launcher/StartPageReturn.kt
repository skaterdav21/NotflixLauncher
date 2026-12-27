package com.nuvio.tv.core.launcher

import android.content.Context
import android.os.SystemClock
import androidx.navigation.NavHostController
import com.nuvio.tv.livetv.startup.StartPage
import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.sports.SportsSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch

/**
 * Fork: "Open the App On" for a launcher that is never closed. Its page used to be used only when the
 * app started, which a launcher hardly ever does. Now it is also where you land:
 * - after switching profile (the profile you pick opens on its own page), and
 * - when the launcher brings itself up (after boot, or when the Home button takeover reconnects).
 *
 * Pressing Home still goes to Home. Waking the TV from standby changes nothing: whatever was on screen is still
 * there, and the Home some TVs send as they wake is ignored ([partOfWake]).
 */
internal object StartPageReturn {
    /** A Home request arriving this soon after the screen came on was sent by the TV as it woke. */
    private const val WAKE_HOME_GRACE_MS = 3_000L

    private val startPending = MutableStateFlow(false)
    private val screenIsOn = MutableStateFlow(true)

    /** True from the launcher bringing itself up until it has opened the start page. */
    val pending: StateFlow<Boolean> = startPending

    /** Whether the screen is on (the start page is opened once it is, not while the TV is asleep). */
    val screenOn: StateFlow<Boolean> = screenIsOn

    @Volatile private var wokeAtMs: Long? = null

    /** On a start the launcher makes itself (the Home takeover, after boot): open the start page, not Home. */
    const val EXTRA_START_PAGE = "com.nuvio.tv.extra.START_PAGE"

    /** From [LauncherHost], for an intent carrying [EXTRA_START_PAGE]. */
    fun startedByLauncher() {
        startPending.value = true
    }

    /** From [LauncherInFront]'s screen receiver. */
    fun screenChanged(on: Boolean) {
        if (on) wokeAtMs = SystemClock.elapsedRealtime()
        screenIsOn.value = on
    }

    /** Takes the launcher's own start if one is waiting; true if the caller should open the start page. */
    fun takeStart(): Boolean = startPending.compareAndSet(true, false)

    /** The TV is asleep or has only just woken: a request to come up now is the TV's (or the launcher's), not a press of Home. */
    fun partOfWake(): Boolean =
        !screenIsOn.value || wokeAtMs?.let { SystemClock.elapsedRealtime() - it < WAKE_HOME_GRACE_MS } == true

    /**
     * Keeps each profile's "Open the App On" page saved where the first screen can read it instantly.
     * Read fresh for each profile as it becomes active: combining the profile in with the settings
     * could pair the old profile's settings with the new one for a moment, and save the old page as
     * the new profile's.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun keepSaved(
        context: Context,
        scope: CoroutineScope,
        profileId: StateFlow<Int>,
        liveTv: Flow<LiveTvSettings>,
        sports: Flow<SportsSettings>,
    ) {
        scope.launch {
            runCatching {
                profileId.flatMapLatest { pid ->
                    combine(liveTv, sports) { st, sp -> StartPage.routeFor(st, sp.showInSidebar) to pid }
                }.collect { (route, pid) -> StartPage.save(context, route, pid) }
            }
        }
    }

    /** The page the profile in use opens on: its "Open the App On" choice, or Home. */
    fun route(context: Context, profileId: Int): String =
        StartPage.cachedRoute(context, profileId) ?: Screen.Home.route

    /** Goes to [route] as the only page (Back opens the menu there, as when the app starts on it). */
    fun open(navController: NavHostController, route: String) {
        if (navController.currentDestination?.route == route) return
        runCatching {
            navController.navigate(route) {
                popUpTo(navController.graph.id) { inclusive = true }
                launchSingleTop = true
            }
        }
    }
}
