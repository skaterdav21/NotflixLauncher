package com.nuvio.tv.core.launcher

import android.accessibilityservice.AccessibilityServiceInfo
import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * [ComponentActivity.setContent] with the accessibility tree switched off while nothing reads it.
 *
 * Compose keeps an accessibility tree up to date whenever any accessibility service is running, and the launcher's own
 * Home-button override is one. Nothing reads that tree for the override (it only filters key presses and never
 * retrieves window content), yet keeping it current took about 38% of main-thread time while scrolling Home
 * (PERFORMANCE_PLAN.md). So while this app's own services are the only ones running and touch exploration is off, the
 * whole screen is marked as having nothing for accessibility, and Compose skips that work (Projectivy's key-only service counts as harmless too). Nothing on screen changes,
 * and focus and key handling don't use this tree. As soon as TalkBack or any other app's service is on, the full tree
 * is back, with all its labels.
 */
fun setLauncherContent(activity: ComponentActivity, content: @Composable () -> Unit) = activity.setContent {
    val hide = rememberOnlyOwnAccessibilityServices()
    // Android's own focus click stays off: NavigationSounds plays the app's softer one.
    val view = LocalView.current
    SideEffect { view.isSoundEffectsEnabled = false }
    // propagateMinConstraints: the content is measured exactly as it was at the root of the window.
    Box(if (hide) Modifier.clearAndSetSemantics {} else Modifier, propagateMinConstraints = true) {
        CompositionLocalProvider(LocalAccessibilityTreeHidden provides hide, content = content)
    }
}

/** True while nothing can read the screen ([setLauncherContent]): no need to lay out text off screen for a screen reader. */
internal val LocalAccessibilityTreeHidden = compositionLocalOf { false }

/** True while accessibility is on only for this app's own services, with no screen reader (touch exploration off). */
@Composable
private fun rememberOnlyOwnAccessibilityServices(): Boolean {
    val context = LocalContext.current
    val manager = remember { context.getSystemService(AccessibilityManager::class.java) }
    val pkg = context.packageName
    var onlyOwn by remember { mutableStateOf(onlyOwnServices(manager, pkg)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(manager, lifecycleOwner) {
        val update = { onlyOwn = onlyOwnServices(manager, pkg) }
        val stateListener = AccessibilityManager.AccessibilityStateChangeListener { update() }
        val touchListener = AccessibilityManager.TouchExplorationStateChangeListener { update() }
        manager?.addAccessibilityStateChangeListener(stateListener)
        manager?.addTouchExplorationStateChangeListener(touchListener)
        val servicesListener = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && manager != null) {
            AccessibilityManager.AccessibilityServicesStateChangeListener { update() }
                .also { manager.addAccessibilityServicesStateChangeListener(context.mainExecutor, it) }
        } else null
        // Before Android 13 there is no listener for the list of services: look again whenever the app comes back.
        val resumeObserver = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) update() }
        lifecycleOwner.lifecycle.addObserver(resumeObserver)
        onDispose {
            manager?.removeAccessibilityStateChangeListener(stateListener)
            manager?.removeTouchExplorationStateChangeListener(touchListener)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && servicesListener != null) {
                manager?.removeAccessibilityServicesStateChangeListener(servicesListener)
            }
            lifecycleOwner.lifecycle.removeObserver(resumeObserver)
        }
    }
    return onlyOwn
}

private fun onlyOwnServices(manager: AccessibilityManager?, pkg: String): Boolean = runCatching {
    if (manager == null || !manager.isEnabled || manager.isTouchExplorationEnabled) return@runCatching false
    val services = manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
    services.isNotEmpty() && services.all { it.resolveInfo?.serviceInfo?.packageName.let { p -> p != null && (p == pkg || p in KEY_ONLY_SERVICES) } }
}.getOrDefault(false)

/**
 * Other launchers' services that only handle keys and never read this app's screen, often left on by people who
 * switched from them. Add a package only once it is known what its service reads.
 */
private val KEY_ONLY_SERVICES = setOf("com.spocky.projengmenu") // Projectivy Launcher
