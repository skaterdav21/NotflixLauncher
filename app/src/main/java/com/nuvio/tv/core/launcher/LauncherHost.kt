package com.nuvio.tv.core.launcher

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import dagger.Lazy
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import com.nuvio.tv.ui.screens.ambient.AmbientIdleController
import com.nuvio.tv.core.party.ActiveParty
import com.nuvio.tv.core.party.PartyRepository
import com.nuvio.tv.ui.navigation.Screen
import kotlinx.coroutines.flow.MutableStateFlow

/** Lets [LauncherHost] reach the Button Mapper without `MainActivity` needing an `@Inject` field for it. */
@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface LauncherHostEntryPoint {
    fun buttonMapperProvider(): Lazy<ButtonKeyEventHandler>
    fun partyRepository(): PartyRepository
}

/**
 * Everything the launcher needs from the activity, kept out of `MainActivity.kt` so that file stays
 * close to Nuvio One's and merges cleanly. `MainActivity` owns one of these and forwards its lifecycle
 * and key callbacks; see `docs/LAUNCHER_RULES.md`.
 *
 * Holds: Home key and Apps key handling, the Home/Apps/mapped-route requests Navigation observes, the
 * Home role offer, and the Button Mapper's foreground hooks.
 *
 * Create it as an activity property (it registers an activity-result launcher, which must happen before
 * the activity is STARTED).
 */
class LauncherHost(
    private val activity: ComponentActivity,
    /** Lazy, because `MainActivity` declares its ambient controller after this property. */
    private val ambient: () -> AmbientIdleController,
) {
    private val buttonMapperProvider: Lazy<ButtonKeyEventHandler> by lazy {
        EntryPointAccessors.fromApplication(
            activity.applicationContext,
            LauncherHostEntryPoint::class.java
        ).buttonMapperProvider()
    }

    internal val pendingMappedRouteRequest = MutableStateFlow<String?>(null)
    internal val pendingMappedRouteNonce = MutableStateFlow(0)

    /** Set when a mapped Previous Channel was pressed where no channel is on. */
    internal val pendingLastChannel = MutableStateFlow(false)

    /**
     * Incremented on every HOME request (the Home key via the Home app role or the launcher's
     * accessibility service, or a plain HOME-category launch). Navigation observes it and returns to the
     * top of Home.
     */
    internal val pendingHomeRequestNonce = MutableStateFlow(0)

    /** Fork: the Home request last acted on, so rebuilding the screens (a profile switch) doesn't repeat it. */
    internal var handledHomeRequestNonce = 0

    /** Set when Home is double-tapped; consumed once the profile switcher is shown. */
    internal val pendingProfileSwitchRequest = MutableStateFlow(false)

    /** Bumped when the remote's Apps button (or an ALL_APPS intent) asks for the Apps page. */
    internal val pendingOpenAppsNonce = MutableStateFlow(0)

    /** Bumped when the remote's Settings button asks for the gear panel (opened once Home is showing). */
    internal val pendingQuickSettingsNonce = MutableStateFlow(0)

    /** Set when a mapped button (holding Home, unless changed) asks for the gear panel over the screen showing. */
    internal val pendingGearPanel = MutableStateFlow(false)

    /** The party to watch with, asked for by the gear panel over another app. */
    internal val pendingParty = MutableStateFlow<ActiveParty?>(null)

    /** The gear panel over another app asked for the screensaver: it starts once Nuvio is in front. */
    private var pendingScreensaver = false

    /** Single vs. double tap detection for Home pressed while the launcher is in front. */
    private val homeKeyGesture = HomeKeyGesture.shared

    /**
     * True while this app is the device's launcher: the system's Home app, or the accessibility
     * override is on. Then Back must never leave the app, and Home is handled here.
     */
    @Volatile
    var handlesHomeKey = false
        private set

    /** One-time offer of the native Home role after an update; the result is re-checked, never trusted. */
    private val homeRoleOfferLauncher = activity.registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        LauncherSetup.recordRoleRequestResult(activity)
        refreshHomeRole()
    }

    // ---- Lifecycle ----

    /** A first launch from the Home button counts as the first press (a restore does not); the Home role is re-read. */
    fun onCreate(savedInstanceState: Bundle?, intent: Intent?) {
        LauncherInFront.observe(activity)
        LauncherWatchedGameAlerts.start(activity)
        if (savedInstanceState == null) {
            captureHomeRequestIntent(intent, fromNewIntent = false)
            captureAppsRequest(intent)
        }
        refreshHomeRole()
    }

    fun onResume() {
        refreshHomeRole()
        LauncherSetup.takePendingRoleOffer(activity)?.let { offer ->
            runCatching { homeRoleOfferLauncher.launch(offer) }
                .onFailure { LauncherSetup.recordRoleRequestResult(activity, launchFailed = true) }
        }
        HomeForegroundDelivery.attach(this, ::handleHomeKeyPress)
        if (pendingScreensaver) {
            pendingScreensaver = false
            // Not at once: coming back to the front (and to Home) ends a screensaver.
            activity.window?.decorView?.postDelayed({ ambient().show() }, SCREENSAVER_DELAY_MS)
        }
        // After the first frame, so the Button Mapper is never built on the way to the launcher showing.
        activity.window?.decorView?.post {
            if (activity.isFinishing || activity.isDestroyed) return@post
            runCatching {
                buttonMapperProvider.get().actionExecutor.attachForegroundHandler(activity, foregroundButtonHandler)
            }
        }
    }

    fun onNewIntent(intent: Intent?) {
        captureHomeRequestIntent(intent)
        captureAppsRequest(intent)
    }

    fun onPause() {
        LauncherSafeMode.started(activity) // Home was used: this start went fine
        HomeForegroundDelivery.detach(this)
        detachMapper()
    }

    fun onDestroy() {
        detachMapper()
    }

    fun onWindowFocusChanged(hasFocus: Boolean) {
        if (!hasFocus) builtMapper()?.cancelPendingGestures() else WakeFocusRescue.check(WakeFocusRescue.AFTER_WINDOW_FOCUS_MS)
    }

    /** As the launcher, Back never leaves the app and there is no "press back again to exit" prompt. */
    @Suppress("FunctionOnlyReturningConstant")
    fun suppressAppExit(): Boolean = true

    private fun detachMapper() {
        builtMapper()?.let {
            it.actionExecutor.detachForegroundHandler(activity)
            it.cancelPendingGestures()
        }
    }

    // ---- Keys ----

    /**
     * First look at a key event, before the ambient handler. Returns true when the launcher consumed it:
     * the Button Mapper while it is learning a button, the remote's Apps button, or the Home key.
     */
    fun onDispatchKeyEvent(event: KeyEvent): Boolean {
        WakeFocusRescue.onKey(event)
        // Button Mapper: while the user is teaching it a button (Settings), that press belongs to it.
        val mapper = builtMapper()
        if (mapper != null && mapper.captureController.isListening()) {
            if (forwardToMapper(mapper, event)) return true
        }
        // Picture-in-picture: holding Back goes to the small window, and the arrows move it while it's being moved.
        if (!ambient().isShowing.value && com.nuvio.tv.launcher.PipWindow.onKey(event)) return true
        // The remote's Apps button opens the launcher's own Apps page instead of the TV's app list.
        if (AppsKeyStore.matches(activity, event.keyCode)) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                ambient().dismiss()
                pendingOpenAppsNonce.value += 1
            }
            return true
        }
        // HOME is checked before the ambient handler: while the slideshow is up a Home press should end it
        // and go home. Some firmware delivers raw HOME keys; most send a HOME intent or let the
        // accessibility service filter the key, so this is a fallback, not the only path.
        if (event.keyCode == KeyEvent.KEYCODE_HOME) refreshHomeRole()
        if (event.keyCode == KeyEvent.KEYCODE_HOME && handlesHomeKey) {
            val idle = ambient()
            idle.onInteraction()
            if (event.action == KeyEvent.ACTION_DOWN && idle.isShowing.value) {
                idle.dismiss()
            }
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                handleHomeKeyPress(event.eventTime)
            }
            return true
        }
        return false
    }

    /** Last look at a key event: a remote button the user gave actions to (only when it has an enabled mapping). */
    fun onMappedKeyEvent(event: KeyEvent): Boolean {
        val mapper = builtMapper() ?: return false
        if (event.keyCode == KeyEvent.KEYCODE_HOME) return false
        if (mapper.repository.activeMappingFor(event.keyCode, isGlobal = false) == null) return false
        return forwardToMapper(mapper, event)
    }

    private fun forwardToMapper(mapper: ButtonKeyEventHandler, event: KeyEvent): Boolean =
        mapper.onKeyEvent(
            event = event,
            source = ButtonEventSource.FOREGROUND,
            accessibilityEnabled = LauncherAccessibilityService.isServiceEnabled(activity),
            nativeHomeActive = LauncherSetup.isDefaultHome(activity)
        )

    // ---- Home / Apps / mapped-button requests ----

    /** Home pressed while the launcher is already in front: a single tap goes to the top of Home, two open the profile switcher. */
    private fun handleHomeKeyPress(pressedAtMs: Long) {
        // A Home button the user changed in Button Mapper runs their actions; otherwise it is the usual
        // tap (top of Home) / double tap (profiles).
        val mapper = customHomeMapper()
        if (mapper != null) {
            mapper.onHomePress(pressedAtMs = pressedAtMs, source = ButtonEventSource.FOREGROUND)
            return
        }
        applyHomeKeyPress(homeKeyGesture.onPress(pressedAtMs))
    }

    /** The Button Mapper, once it has been built; it is never built by asking. */
    private fun builtMapper(): ButtonKeyEventHandler? = ButtonKeyEventHandler.currentInstance()

    /** The Button Mapper, but only when the user has changed what the Home button does. */
    private fun customHomeMapper(): ButtonKeyEventHandler? {
        val mapper = builtMapper() ?: return null
        val mapping = mapper.repository.activeMappingFor(KeyEvent.KEYCODE_HOME, isGlobal = false) ?: return null
        return if (mapping.hasFactoryHomeTaps()) null else mapper
    }

    /** What a mapped button asks the launcher to do while it is in front. */
    private val foregroundButtonHandler = object : ForegroundButtonActionHandler {
        override fun onExecuteAction(action: ButtonAction): Boolean = executeForegroundButtonAction(action)

        /**
         * A plain Back press on a Back button that also has a long or double press mapped: the press was held to see
         * which it was, so it's this app's own Back now. Without this it went to the accessibility service's global
         * Back, which does nothing while that service is off, so single Back stopped working.
         */
        override fun onPassthroughBack(): Boolean {
            activity.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }
            return true
        }
    }

    private fun openMappedRoute(route: String) {
        pendingMappedRouteRequest.value = route
        pendingMappedRouteNonce.value += 1
    }

    private fun executeForegroundButtonAction(action: ButtonAction): Boolean {
        ambient().dismiss()
        return when (action) {
            ButtonAction.GoToTopOfHome -> {
                pendingHomeRequestNonce.value += 1
                true
            }
            ButtonAction.OpenProfileSwitcher -> {
                pendingHomeRequestNonce.value += 1
                pendingProfileSwitchRequest.value = true
                true
            }
            ButtonAction.OpenHome -> { openMappedRoute(Screen.Home.route); true }
            ButtonAction.OpenSearch -> { openMappedRoute(Screen.Search.route); true }
            ButtonAction.OpenLibrary -> { openMappedRoute(Screen.Library.route); true }
            ButtonAction.OpenSettings -> { openMappedRoute(Screen.Settings.route); true }
            ButtonAction.OpenApps -> {
                // "Go to Apps Row": Home, scrolled to its Apps row with the first app focused.
                com.nuvio.tv.ui.screens.home.AppsRowJump.request()
                openMappedRoute(Screen.Home.route)
                true
            }
            ButtonAction.OpenAppDrawer -> {
                pendingOpenAppsNonce.value += 1
                true
            }
            ButtonAction.OpenTvGuide -> { openMappedRoute(Screen.LiveTv.route); true }
            ButtonAction.PreviousChannel -> {
                if (!PreviousChannelButton.press(activity)) pendingLastChannel.value = true
                true
            }
            ButtonAction.OpenLiveTv -> {
                com.nuvio.tv.livetv.calendar.CalendarNav.openLiveTv()
                true
            }
            is ButtonAction.OpenPage -> {
                // nuTube playing on as audio opens on that video again, as from the side menu.
                val reopened = action.page == MappablePage.NUTUBE &&
                    com.nuvio.tv.youtube.NuTubeBackground.reopenFromMenu()
                if (!reopened) openMappedRoute(action.page.route)
                true
            }
            ButtonAction.OpenQuickSettings -> {
                pendingGearPanel.value = true
                true
            }
            ButtonAction.OpenNowPlaying -> {
                ButtonMapperExtraActions.openInAppNowPlaying()
                true
            }
            else -> false
        }
    }

    private fun applyHomeKeyPress(press: HomeKeyPress, openProfileSelection: Boolean = false) {
        if (press == HomeKeyPress.IGNORED) return
        ambient().dismiss()
        pendingHomeRequestNonce.value += 1
        if (press == HomeKeyPress.DOUBLE || openProfileSelection) {
            pendingProfileSwitchRequest.value = true
        }
    }

    private fun captureAppsRequest(intent: Intent?) {
        if (LauncherHomeRequest.isAppsRequest(intent)) {
            ambient().dismiss()
            pendingOpenAppsNonce.value += 1
        }
        if (intent?.getBooleanExtra(LauncherHomeRequest.EXTRA_OPEN_QUICK_SETTINGS, false) == true) {
            ambient().dismiss()
            pendingQuickSettingsNonce.value += 1
        }
        val target = intent?.getStringExtra(LauncherHomeRequest.EXTRA_GEAR_PANEL_TARGET) ?: return
        intent.removeExtra(LauncherHomeRequest.EXTRA_GEAR_PANEL_TARGET)
        when (GearPanelTarget.entries.firstOrNull { it.name == target }) {
            GearPanelTarget.SETTINGS -> openMappedRoute(Screen.Settings.route)
            GearPanelTarget.LIBRARY -> openMappedRoute(Screen.Library.route)
            GearPanelTarget.WATCH_PARTY ->
                pendingParty.value = EntryPointAccessors.fromApplication(activity.applicationContext, LauncherHostEntryPoint::class.java)
                    .partyRepository().state.value.party
            GearPanelTarget.SCREENSAVER -> { openMappedRoute(Screen.Home.route); pendingScreensaver = true }
            null -> Unit
        }
    }

    private fun refreshHomeRole() {
        handlesHomeKey = runCatching { LauncherSetup.handlesHome(activity) }.getOrDefault(false)
        HomeKeeper.note(activity)
    }

    /**
     * Raw keys, native HOME launches and accessibility requests all use the same tap detector. A cold
     * native HOME launch records the first press but leaves startup/onboarding alone.
     */
    private fun captureHomeRequestIntent(intent: Intent?, fromNewIntent: Boolean = true) {
        // A mapped button pressed in another app asked the launcher to do something (open Search ...).
        if (!intent?.getStringExtra(AndroidButtonActionPlatformBridge.EXTRA_BUTTON_MAPPER_ACTION).isNullOrBlank()) {
            val handled = runCatching {
                buttonMapperProvider.get().onActivityIntent(intent, SystemClock.uptimeMillis(), fromNewIntent)
            }.getOrDefault(false)
            if (handled) return
        }
        if (intent?.getBooleanExtra(StartPageReturn.EXTRA_START_PAGE, false) == true) {
            intent.removeExtra(StartPageReturn.EXTRA_START_PAGE)
            StartPageReturn.startedByLauncher() // Fork: the launcher brought itself up
        }
        val press = LauncherHomeRequest.onIntent(
            intent = intent,
            gesture = homeKeyGesture,
            nowMs = SystemClock.uptimeMillis(),
            fromNewIntent = fromNewIntent
        )
        applyHomeKeyPress(press, LauncherHomeRequest.isProfileSelectionRequested(intent))
    }

    private companion object {
        const val SCREENSAVER_DELAY_MS = 500L
    }
}
