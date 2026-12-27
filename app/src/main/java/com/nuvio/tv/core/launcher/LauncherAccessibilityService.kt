package com.nuvio.tv.core.launcher

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.nuvio.tv.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class LauncherAccessibilityService : AccessibilityService() {
    private var delivery = HomeFallbackPolicy()
    private var boundAtElapsed = 0L
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recheckPending = false
    /** Fire TV only: covers Amazon's home and launches past Android's 5-second hold (see [FireTvHomeCover]). */
    private var fireCover: FireTvHomeCover? = null
    /** Wake-up Recovery (TCL): looks after each wake for the TV's own home screen in front (see [WakeHomeRecovery]). */
    private var wake: WakeHomeRecovery? = null
    private val recheckHome = Runnable {
        recheckPending = false
        if (HomeForegroundDelivery.isResumed) return@Runnable
        if (LauncherSetup.isDefaultHome(this) || !LauncherSetup.accessibilityFallbackAllowed(this)) return@Runnable
        if (!delivery.consumeRecheck()) return@Runnable
        launchHome(SystemClock.uptimeMillis())
        // Verify the relaunch actually won; bounded by the per-press budget.
        scheduleHomeRecheck()
    }

    /**
     * The system also starts the stock launcher for each HOME press and that start can land after
     * ours. Look again shortly after a press and take the screen back only if Nuvio still isn't in
     * front. Latest press wins, so a double tap is judged from its last press.
     */
    private fun scheduleHomeRecheck() {
        mainHandler.removeCallbacks(recheckHome)
        recheckPending = true
        mainHandler.postDelayed(recheckHome, HomeFallbackPolicy.RECHECK_DELAY_MS)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        StartupTiming.mark(this, "accessibility service connected")
        activeServiceRef = java.lang.ref.WeakReference(this)
        boundAtElapsed = SystemClock.elapsedRealtime()
        delivery = HomeFallbackPolicy()
        try {
            val info = serviceInfo ?: AccessibilityServiceInfo()
            info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            info.flags = LauncherKeyFilter.serviceFlags(this)
            serviceInfo = info
            fireCover = FireTvHomeCover.forThisTv(this)?.also { it.attach() }
            if (fireCover == null) wake = WakeHomeRecovery(this) { launchHome(SystemClock.uptimeMillis()) }.also { it.attach() }
            LauncherSetup.observeNativeHome(this, LauncherSetup.isDefaultHome(this))
            operational.value = true
            HomeKeeper.note(this)
            openAfterBoot()
            // With this launcher as the Home app (and no mapped button needing it) this service only costs frame time.
            HomeOverridePolicy.switchOffIfUnneeded(this)
            // The user was sent to Settings to turn this on: bring the setup back in front of them.
            if (LauncherSetup.consumeAwaitingSettings(this)) LauncherSetup.bringToFront(this)
        } catch (e: Exception) {
            operational.value = false
            Log.e(TAG, "Error configuring AccessibilityServiceInfo", e)
        }
    }

    /**
     * After a power cycle the firmware's own launcher comes up. When Nuvio is only the accessibility
     * fallback (not the system's default launcher), bring Nuvio to the front once the service is up
     * shortly after boot, as a default launcher would be.
     */
    private fun openAfterBoot() {
        // A TV stuck on Google's setup screen restarts Android without a power cycle, so its uptime says nothing.
        if (SystemClock.elapsedRealtime() > BOOT_WINDOW_MS && !HomeKeeper.setupScreenIsHome(this)) return
        if (LauncherSetup.isDefaultHome(this) || !LauncherSetup.accessibilityFallbackAllowed(this)) return
        // Notflix Launcher: already in front means nothing to take back. Delivering it anyway counted as a
        // Home press, and each service reconnect in the boot window sent Home back to the top mid-browse.
        Handler(Looper.getMainLooper()).postDelayed({
            if (!HomeForegroundDelivery.isResumed) fireCover?.onWindow(FireTvHomeCover.AMAZON_LAUNCHER) ?: launchHome(SystemClock.uptimeMillis())
        }, BOOT_OPEN_DELAY_MS)
    }

    /**
     * Only the Home button is touched; every other key (Back, D-pad, media, Volume) passes straight
     * through. With Nuvio as the system's Home app Android delivers HOME to it directly and this does
     * nothing; otherwise the press is taken here and Nuvio is brought to the front, so Home always
     * lands on the launcher's home page and a quick second press reaches the profile switcher.
     */
    override fun onKeyEvent(event: KeyEvent): Boolean {
        // Held volume buttons lose their repeats when keys pass through this service: change the volume here.
        wake?.onKey(event)
        if (LauncherVolumeKeys.handle(this, event)) return true
        if (mappedKeyHandled(event)) return true
        if (AppsKeyStore.matches(this, event.keyCode)) return onAppsKey(event)
        if (event.keyCode == KeyEvent.KEYCODE_SETTINGS) return onSettingsKey(event)
        if (event.keyCode != KeyEvent.KEYCODE_HOME) return super.onKeyEvent(event)
        // isDefaultHome is a PackageManager binder call: only pay for it for the Home key.
        val nativeHome = LauncherSetup.isDefaultHome(this)
        LauncherSetup.observeNativeHome(this, nativeHome)
        if (nativeHome || !LauncherSetup.accessibilityFallbackAllowed(this)) {
            // Native HOME is preferred. In particular, don't fight a working HOME role.
            return super.onKeyEvent(event)
        }
        // Consume the whole sequence, but only forward uncanceled releases, never held-key DOWNs.
        if (delivery.acceptKeyRelease(event.eventTime, event.action == KeyEvent.ACTION_UP, event.isCanceled)) {
            launchHome(event.eventTime, fromKeyPress = true)
            // Not tied to a stock-launcher window event: re-fronting its existing task may not emit one.
            scheduleHomeRecheck()
        }
        return true
    }

    /**
     * Button Mapper, for every app: a remote button the user gave actions to (or that is being taught in
     * Settings) is taken here, so Android TV can't act on it first. Only buttons that can be mapped at all
     * reach the mapper (never the D-pad, Back, volume or power), and nothing is built until one of them is pressed.
     * Home is taken too, as holding it opens the gear panel: inside Nuvio by the mapper, over other apps by
     * [onHomeOverOtherApp] unless the user changed what Home does.
     */
    private fun mappedKeyHandled(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (!RemoteButtonCatalog.isMappableKey(code)) return false
        val mapper = ButtonKeyEventHandler.fromContext(this) ?: return false
        val foreground = HomeForegroundDelivery.isResumed
        val source = if (foreground) ButtonEventSource.FOREGROUND else ButtonEventSource.GLOBAL
        // Teaching a button in Settings: the press belongs to the capture.
        if (mapper.captureController.isCapturingOrReleasing(code, event.action)) {
            return mapper.onKeyEvent(event = event, source = source, accessibilityEnabled = true, nativeHomeActive = LauncherSetup.isDefaultHome(this))
        }
        val mapping = mapper.repository.activeMappingFor(code, isGlobal = !foreground) ?: return false
        if (code == KeyEvent.KEYCODE_HOME && mapping.hasFactoryHomeTaps()) {
            if (mapping.longAction == ButtonAction.None) return false
            // Out of the box only holding Home needs more than the handling below: it opens the gear panel, while Home is Nuvio's.
            if (mapping.matchesFactoryHomeDefaults()) {
                val homeIsOurs = LauncherSetup.isDefaultHome(this) || LauncherSetup.accessibilityFallbackAllowed(this)
                if (!homeIsOurs) return false
                if (event.action == KeyEvent.ACTION_UP) mainHandler.removeCallbacks(homeHold)
                if (!foreground || homeHoldFired) return onHomeOverOtherApp(event, mapper.repository.currentSnapshot().timingConfig.longPressThresholdMs)
                // As for any Home press: the TV's own launcher can still come up over Nuvio.
                if (delivery.acceptKeyRelease(event.eventTime, event.action == KeyEvent.ACTION_UP, event.isCanceled)) scheduleHomeRecheck()
            }
        }
        val handled = mapper.onKeyEvent(event = event, source = source, accessibilityEnabled = true, nativeHomeActive = LauncherSetup.isDefaultHome(this))
        if (handled && code == KeyEvent.KEYCODE_HOME) delivery.onLaunch(SystemClock.uptimeMillis())
        return handled
    }

    /** Home is being held over another app: the gear panel, with that app still visible behind it. */
    private val homeHold = Runnable {
        homeHoldFired = true
        // The TV's own launcher coming up for this press isn't a Home press.
        delivery.onLaunch(SystemClock.uptimeMillis())
        com.nuvio.tv.ui.screens.home.GearPanelActivity.open(this)
    }

    /** [homeHold] ran for the press still going on: its release does nothing. */
    private var homeHoldFired = false

    /**
     * Home over another app: held, it opens the gear panel there; a shorter press brings Nuvio's Home up. Taken here
     * also with Nuvio as the Home app, since Android would otherwise act on the press as well as on the hold.
     */
    private fun onHomeOverOtherApp(event: KeyEvent, holdMs: Long): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (event.repeatCount == 0) {
                homeHoldFired = false
                mainHandler.removeCallbacks(homeHold)
                mainHandler.postDelayed(homeHold, holdMs)
            }
            return true
        }
        val held = homeHoldFired
        homeHoldFired = false
        if (!held && delivery.acceptKeyRelease(event.eventTime, event.action == KeyEvent.ACTION_UP, event.isCanceled)) {
            launchHome(event.eventTime, fromKeyPress = true)
            scheduleHomeRecheck()
        }
        return true
    }

    /**
     * The remote's Apps button. In front of the launcher it is handled by the app; with another app
     * on screen it would open the TV's own app list, so it is taken here and opens the Apps page.
     */
    private fun onAppsKey(event: KeyEvent): Boolean {
        if (HomeForegroundDelivery.isResumed) return super.onKeyEvent(event)
        if (!LauncherSetup.isDefaultHome(this) && !LauncherSetup.accessibilityFallbackAllowed(this)) return super.onKeyEvent(event)
        if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
            runCatching {
                startActivity(
                    Intent(this, MainActivity::class.java).apply {
                        putExtra(LauncherHomeRequest.EXTRA_OPEN_APPS, true)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                )
            }.onFailure { Log.e(TAG, "Failed to open Apps", it) }
        }
        return true
    }

    /**
     * The remote's Settings button. Google TV answers it with its own quick settings, a panel in its launcher's
     * window, which the takeover then saw as the stock launcher and covered: it flashed and was gone. Taken here
     * while Nuvio has Home, it opens Nuvio's gear panel over Home instead.
     */
    private fun onSettingsKey(event: KeyEvent): Boolean {
        if (!LauncherSetup.isDefaultHome(this) && !LauncherSetup.accessibilityFallbackAllowed(this)) return super.onKeyEvent(event)
        if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
            runCatching {
                startActivity(
                    Intent(this, MainActivity::class.java).apply {
                        putExtra(LauncherHomeRequest.EXTRA_OPEN_QUICK_SETTINGS, true)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                )
            }.onFailure { Log.e(TAG, "Failed to open the gear panel", it) }
        }
        return true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val className = event.className?.toString() ?: return
        wake?.onWindow(pkg, className)
        if (pkg == packageName) {
            delivery.onOtherApplicationWindow()
            return
        }
        com.nuvio.tv.core.apps.RecentApps.note(this, pkg)
        fireCover?.let { cover ->
            // Fire TV never makes this the Home app: Amazon's home is always covered and replaced.
            if (LauncherSetup.accessibilityFallbackAllowed(this)) cover.onWindow(pkg)
            return
        }
        // Runs for every window change in every app, on the main thread. When Nuvio is the native
        // HOME (the normal case) nothing below applies, so do one cheap resolver check and stop
        // before the full capability scan (several PackageManager/RoleManager binder calls).
        if (HomeForegroundDelivery.isResumed) return
        val nativeHome = LauncherSetup.isDefaultHome(this)
        LauncherSetup.observeNativeHome(this, nativeHome)
        if (nativeHome || !LauncherSetup.accessibilityFallbackAllowed(this)) return
        // Fast path: a known stock launcher's window. Start Nuvio straight away, with no further
        // package-manager scans, so the takeover is not delayed by anything else.
        // Google's setup recovery screen is not a launcher to take over from: it closes itself at once.
        if (pkg in DeviceCommands.SETUP_FALLBACKS) return
        if (pkg in KNOWN_STOCK_LAUNCHERS) {
            val now = SystemClock.uptimeMillis()
            if (delivery.acceptLauncherWindow(now)) {
                launchHome(now)
            } else if (delivery.shouldScheduleRecheck(now) && !recheckPending) {
                scheduleHomeRecheck()
            } else if (!recheckPending && delivery.grantReassert(now)) {
                // The stock launcher came up after our start and we are not in front: look again shortly.
                scheduleHomeRecheck()
            }
            return
        }
        val capabilities = LauncherCapabilities.detect(this)
        val component = ComponentName(pkg, className)
        if (component in capabilities.selectedHomeActivities) {
            // A launcher activity transition is only a last resort when firmware withholds HOME
            // keys. Dialogs, SystemUI and arbitrary windows in the launcher package are not HOME.
            val now = SystemClock.uptimeMillis()
            if (delivery.acceptLauncherWindow(now)) {
                launchHome(now)
            } else if (delivery.shouldScheduleRecheck(now) && !recheckPending) {
                scheduleHomeRecheck()
            }
        } else if (isApplicationActivity(pkg, className)) {
            // Do not rearm on transient system panels/dialogs; they can accompany the same HOME.
            delivery.onOtherApplicationWindow()
        }
    }

    private fun isApplicationActivity(pkg: String, className: String): Boolean = runCatching {
        @Suppress("DEPRECATION")
        packageManager.getActivityInfo(ComponentName(pkg, className), 0)
        true
    }.getOrDefault(false)

    // Interrupt means feedback was interrupted, not that Android unbound this service.
    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        fireCover?.detach()
        fireCover = null
        wake?.detach()
        wake = null
        cancelHomeRecheck()
        operational.value = false
        if (activeServiceRef?.get() === this) {
            activeServiceRef = null
        }
        return super.onUnbind(intent)
    }

    private fun cancelHomeRecheck() {
        mainHandler.removeCallbacks(homeHold)
        mainHandler.removeCallbacks(recheckHome)
        recheckPending = false
    }

    override fun onDestroy() {
        fireCover?.detach()
        fireCover = null
        wake?.detach()
        wake = null
        cancelHomeRecheck()
        operational.value = false
        if (activeServiceRef?.get() === this) {
            activeServiceRef = null
        }
        super.onDestroy()
    }

    /** When the service last started the launcher, to spot a loop (see [launchHome]). */
    private val recentLaunches = ArrayDeque<Long>()

    /**
     * [fromKeyPress]: the start was asked for by a real Home button release. Those are already spaced out
     * ([HomeFallbackPolicy.acceptKeyRelease]) and are never a loop, so they are neither counted nor refused;
     * otherwise three quick presses in five seconds made the next one do nothing. Only starts the service
     * decides on its own (window events, re-checks, after boot) are counted against the loop limit.
     */
    private fun launchHome(pressedAtMs: Long, fromKeyPress: Boolean = false) {
        // A window that closes itself and is reopened by Android (Google's setup recovery screen when the TV's own
        // launcher is gone) would make this start Nuvio again and again until the system crashed. Three automatic
        // starts within five seconds is a loop, not a Home press: stop and let it settle.
        val now = SystemClock.uptimeMillis()
        if (!fromKeyPress) {
            while (recentLaunches.isNotEmpty() && now - recentLaunches.first() > 5_000L) recentLaunches.removeFirst()
            if (recentLaunches.size >= 3) {
                Log.w(TAG, "Takeover loop: ${recentLaunches.size} starts in 5 s; skipping")
                return
            }
            recentLaunches.addLast(now)
        }
        try {
            if (!HomeForegroundDelivery.deliver(pressedAtMs)) {
                // As a Home start (MAIN + HOME), like Android's own: on a TCL Google TV a plain component start left
                // Home on screen with the remote dead after standby (Aperture's fix, Dec 20).
                val intent = Intent(Intent.ACTION_MAIN, null, this, MainActivity::class.java).addCategory(Intent.CATEGORY_HOME).apply {
                    putExtra(LauncherHomeRequest.EXTRA_GO_HOME, true)
                    putExtra(LauncherHomeRequest.EXTRA_HOME_PRESS_UPTIME_MS, pressedAtMs)
                    if (!fromKeyPress) putExtra(StartPageReturn.EXTRA_START_PAGE, true) // Fork: not a Home press
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                startActivity(intent)
            }
            delivery.onLaunch(SystemClock.uptimeMillis())
            StartupTiming.mark(this, "takeover: startActivity done")
            Log.i(TAG, "Takeover: started the launcher ${SystemClock.elapsedRealtime() - boundAtElapsed} ms after the service bound")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch home activity", e)
        }
    }

    companion object {
        private const val TAG = "LauncherAccessibility"
        /** Firmware launchers seen on Google TV / Android TV; the Home-resolver scan covers any others. */
        private val KNOWN_STOCK_LAUNCHERS = setOf(
            "com.google.android.apps.tv.launcherx",
            "com.google.android.tvlauncher",
            "com.google.android.leanbacklauncher"
        )
        private const val BOOT_WINDOW_MS = 5 * 60 * 1000L
        private const val BOOT_OPEN_DELAY_MS = 200L
        private val operational = MutableStateFlow(false)
        @Volatile
        private var activeServiceRef: java.lang.ref.WeakReference<LauncherAccessibilityService>? = null

        /** Live binding/configuration, not proof this firmware actually delivers HOME keys. */
        internal val isOperational = operational.asStateFlow()

        fun performGlobalBack(): Boolean = runCatching {
            activeServiceRef?.get()?.performGlobalAction(GLOBAL_ACTION_BACK) == true
        }.getOrDefault(false)

        /** Android's recent apps screen (Button Mapper's Recent Apps); false where the TV has none or the override is off. */
        fun performGlobalRecents(): Boolean = runCatching {
            activeServiceRef?.get()?.performGlobalAction(GLOBAL_ACTION_RECENTS) == true
        }.getOrDefault(false)

        /** Re-reads "Leave Remote Buttons to the TV" into the running service (LauncherKeyFilter). */
        fun applyKeyFilter() {
            val service = activeServiceRef?.get() ?: return
            runCatching {
                val info = service.serviceInfo ?: return
                info.flags = LauncherKeyFilter.serviceFlags(service)
                service.serviceInfo = info
            }.onFailure { Log.e(TAG, "Failed to update key filtering", it) }
        }

        internal fun containsEnabledComponent(enabledServices: String?, target: ComponentName): Boolean =
            enabledServices?.split(':')?.any { ComponentName.unflattenFromString(it) == target } == true

        fun isServiceEnabled(context: Context): Boolean = runCatching {
            Settings.Secure.getInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1 &&
                containsEnabledComponent(
                    Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
                    ComponentName(context, LauncherAccessibilityService::class.java)
                )
        }.getOrDefault(false)

        /** Straight to this service's own page (Android 14+), otherwise the general Accessibility screen. */
        fun openAccessibilitySettings(context: Context) {
            // User-initiated opt-in only; this does not grant or enable Accessibility authorization.
            LauncherSetup.allowAccessibilityFallback(context)
            LauncherSetup.markAwaitingSettings(context)
            LauncherSetup.markOverrideAttempt(context)
            val service = ComponentName(context, LauncherAccessibilityService::class.java)
            val opened = android.os.Build.VERSION.SDK_INT >= 34 && runCatching {
                context.startActivity(
                    Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
                        .putExtra(Intent.EXTRA_COMPONENT_NAME, service.flattenToString())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                )
            }.isSuccess
            // A fresh Settings task (what Projectivy does). Reusing one the user left open earlier (e.g. Developer
            // options) sent Back to that page, and MULTIPLE_TASK fixed Back but left the remote dead on the
            // Notification access page (no focus, Down/OK do nothing). Tested on Chromecast with Google TV:
            // with CLEAR_TASK the remote works there and one Back returns to this app.
            if (!opened) runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                )
            }
        }
    }
}
