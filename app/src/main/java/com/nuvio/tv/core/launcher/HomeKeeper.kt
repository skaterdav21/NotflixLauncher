package com.nuvio.tv.core.launcher

import android.content.Context
import android.net.ConnectivityManager
import android.provider.Settings
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.nuvio.tv.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Keeps Home opening this app. After an update it looks whether Home still does, when it did before, and puts it back
 * by itself where it can (an update can drop Android's Home choice or switch the Home button override off). It also
 * looks, at every start, for a TV whose own launcher is off while Google's setup screen has Home: a restart there ends
 * on a black screen. What it can't fix is offered to the user ([problem], HomeProblemDialog).
 */
internal object HomeKeeper {
    enum class Problem { LOST_AFTER_UPDATE, SETUP_SCREEN_IS_HOME }

    private const val TAG = "HomeKeeper"
    private const val WORKED = "home_worked"
    private const val CHECKED_VERSION = "last_seen_version_code"
    private const val UPDATE_PENDING = "home_check_pending"
    private const val PROBLEM = "home_problem"
    private const val DISMISSED_VERSION = "home_problem_dismissed_version"
    /** Android can switch the override off a moment after an update has started. */
    private const val NETWORK_WAIT_MS = 45_000L

    /** How long the TV gets to settle after a start, and a repair to take effect. Only tests shorten them. */
    @VisibleForTesting internal var settleMs = 8_000L
    @VisibleForTesting internal var takesEffectMs = 8_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()
    private val mutableProblem = MutableStateFlow<Problem?>(null)
    val problem = mutableProblem.asStateFlow()

    private fun prefs(context: Context) = LauncherSetup.preferences(context)

    /** Remembers whether Home opens this app, so only a real loss counts after an update, never the user's own choice. */
    fun note(context: Context) {
        val worked = worked(context)
        if (LauncherSetup.homeWorks(context)) {
            if (!worked || !prefs(context).contains(WORKED)) prefs(context).edit().putBoolean(WORKED, true).apply()
        } else if (worked && !updatedSinceCheck(context) && !LauncherAccessibilityService.isServiceEnabled(context)) {
            forget(context)
        }
    }

    /** The user went back to the TV's own launcher: nothing to restore after the next update. */
    fun forget(context: Context) = prefs(context).edit().putBoolean(WORKED, false).apply()

    // Before this was noted, the override having been on or a native Home seen says as much.
    private fun worked(context: Context): Boolean = prefs(context).let {
        it.getBoolean(WORKED, it.getBoolean("override_was_on", false) || LauncherSetup.wasNativeHome(context))
    }

    /** From the update broadcast; a reinstall of the same version counts too. */
    fun markUpdated(context: Context) = prefs(context).edit().putBoolean(UPDATE_PENDING, true).apply()

    private fun updatedSinceCheck(context: Context): Boolean = prefs(context).let {
        it.getBoolean(UPDATE_PENDING, false) ||
            it.getLong(CHECKED_VERSION, BuildConfig.VERSION_CODE.toLong()) != BuildConfig.VERSION_CODE.toLong()
    }

    /** The TV's own launcher is off and Google's setup screen, which only shows black, is what Home opens. */
    fun setupScreenIsHome(context: Context): Boolean = LauncherSetup.homePackage(context) in DeviceCommands.SETUP_FALLBACKS

    /** Looks, and repairs what it can, in the background: at app start, after a restart and after an update. */
    fun start(context: Context) {
        val app = context.applicationContext
        scope.launch { runCatching { lock.withLock { check(app) } }.onFailure { Log.w(TAG, "Home check failed", it) } }
    }

    private suspend fun check(context: Context) {
        val updated = updatedSinceCheck(context)
        if (updated || setupScreenIsHome(context)) {
            delay(settleMs)
            if (setupScreenIsHome(context)) {
                adb(context, DeviceAction.FIX_HOME)
                takesEffect { !setupScreenIsHome(context) }
            }
            if (updated && worked(context) && !LauncherSetup.homeWorks(context)) restore(context)
            save(context, found(context, updated))
        } else {
            save(context, runCatching { prefs(context).getString(PROBLEM, null)?.let(Problem::valueOf) }.getOrNull()
                ?.takeUnless { LauncherSetup.homeWorks(context) })
        }
    }

    private fun found(context: Context, updated: Boolean): Problem? = when {
        setupScreenIsHome(context) -> Problem.SETUP_SCREEN_IS_HOME
            .takeIf { prefs(context).getInt(DISMISSED_VERSION, 0) != BuildConfig.VERSION_CODE }
        updated && worked(context) && !LauncherSetup.homeWorks(context) -> Problem.LOST_AFTER_UPDATE
        else -> null
    }

    private fun save(context: Context, found: Problem?) {
        prefs(context).edit().putString(PROBLEM, found?.name).putBoolean(UPDATE_PENDING, false)
            .putLong(CHECKED_VERSION, BuildConfig.VERSION_CODE.toLong()).apply()
        mutableProblem.value = found
    }

    /** The user chose what to do about [problem]. */
    fun dismiss(context: Context) {
        val edit = prefs(context).edit().remove(PROBLEM)
        if (problem.value == Problem.SETUP_SCREEN_IS_HOME) edit.putInt(DISMISSED_VERSION, BuildConfig.VERSION_CODE)
        edit.apply()
        mutableProblem.value = null
    }

    private suspend fun restore(context: Context) {
        Log.i(TAG, "The update took Home away; putting it back")
        if (LauncherSetup.wasNativeHome(context)) {
            adb(context, DeviceAction.MAKE_HOME)
            if (takesEffect { LauncherSetup.isDefaultHome(context) }) return
        }
        LauncherSetup.allowAccessibilityFallback(context)
        AccessibilityWatchdog.ensureEnabled(context)
        if (takesEffect { LauncherSetup.homeWorks(context) }) return
        // Android can refuse the override after an update (restricted settings) until it's allowed again over ADB.
        if (!AccessibilityWatchdog.isOptedIn(context)) return
        adb(context, DeviceAction.ENABLE_OVERRIDE)
        takesEffect { LauncherSetup.homeWorks(context) }
    }

    private suspend fun takesEffect(done: () -> Boolean): Boolean =
        withTimeoutOrNull(takesEffectMs) { while (!done()) delay(500); true } == true

    /** Runs [action] on a TV that was paired by the phone setup; quietly nothing on any other. */
    private suspend fun adb(context: Context, action: DeviceAction) {
        if (!LauncherSelfSetup.wasSetUpFromPhone(context)) return
        val setup = runCatching { LocalAdbSetupFactory.create(context) }.getOrNull() ?: return
        // Right after a restart the TV isn't on the network yet, and Wireless debugging needs it.
        withTimeoutOrNull(NETWORK_WAIT_MS) {
            while (context.getSystemService(ConnectivityManager::class.java)?.activeNetwork == null) delay(1_000)
        }
        val result = withWirelessDebugging(context) { setup.run(action, null) }
        Log.i(TAG, "$action: ${result.fold({ it }, { "failed: ${it.message}" })}")
    }

    /**
     * Runs [block] with Wireless debugging on, on a TV that was paired before: it goes off at a restart on many TVs.
     * Switched on only with the permission the setup got (WRITE_SECURE_SETTINGS), and off again afterwards.
     */
    suspend fun <T> withWirelessDebugging(context: Context, block: suspend () -> T): T {
        val switchOn = DebuggingStatus.usesWirelessDebugging(context) && !DebuggingStatus.wirelessDebuggingOn(context) &&
            LauncherSelfSetup.wasSetUpFromPhone(context) && AccessibilityWatchdog.canWriteSecureSettings(context)
        if (!switchOn) return block()
        fun set(on: Int) = runCatching { Settings.Global.putInt(context.contentResolver, DebuggingStatus.WIRELESS_DEBUGGING, on) }
        set(1)
        return try {
            block()
        } finally {
            set(0)
        }
    }
}
