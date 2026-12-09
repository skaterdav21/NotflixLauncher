package com.nuvio.tv.ui.appearance

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.focus.FocusRequester
import com.nuvio.tv.domain.model.NotflixCardOpening
import com.nuvio.tv.domain.model.NotflixCardSize

data class NotflixPresentation(
    val active: Boolean = false,
    val navigation: NotflixNavigationState? = null,
    val reduceHomeMotion: Boolean = false,
    val cardOpening: NotflixCardOpening = NotflixCardOpening.DEFAULT,
    val cardSize: NotflixCardSize = NotflixCardSize.DEFAULT
)
val LocalNotflixPresentation = staticCompositionLocalOf { NotflixPresentation() }
val LocalAppearanceViewModel = staticCompositionLocalOf<AppearanceViewModel?> { null }

/** Session-only focus bridge. Never owns routes, data or a second controller. */
class NotflixNavigationState {
    var topFocused by mutableStateOf(false)
    var homeBrowsing by mutableStateOf(false)
    // Chrome backdrop follows actual Home scroll placement, independently of TV row density.
    var homeAtTop by mutableStateOf(true)
    // La vista grande del tráiler oculta la barra superior para ocupar toda la pantalla.
    var immersive by mutableStateOf(false)
    var interacted = false
    var selectedRoute: String? = null
    val topRequesters = mutableMapOf<String, FocusRequester>()
    var topOrder = emptyList<String>()
    var homeDown: (() -> Unit)? = null
    var homeEntry: (() -> Unit)? = null
    var homeCancelFocus: (() -> Unit)? = null
    var homeNeedsFocusRepair: (() -> Boolean)? = null
    var homeQuickPick by mutableStateOf<(() -> Unit)?>(null)
    var homeQuickPickLabel by mutableStateOf<String?>(null)

    /**
     * Notflix Launcher: false while the launcher's side menu is the navigation instead of Notflix's top bar.
     * Then "go to the top bar" means: stay in the page (Home puts focus back on its billboard), and
     * [leaveContent] (Back on Home, Left at a row's start) opens the side menu with [openMenu].
     */
    var hasTopBar = true
    var openMenu: (() -> Unit)? = null
    private var lastRedirect = 0L

    /** Back on Home, or Left past the first card: the top bar, or the launcher's side menu. */
    fun leaveContent() {
        if (hasTopBar) { focusTop(); return }
        topFocused = true
        homeBrowsing = false
        openMenu?.invoke()
    }

    fun focusTop() {
        if (!hasTopBar) {
            topFocused = false
            // Home's own fallback can land here again; one redirect per moment, never a loop.
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastRedirect > 600) { lastRedirect = now; homeDown?.invoke() }
            return
        }
        topFocused = true
        homeBrowsing = false
        homeEntry?.invoke()
        selectedRoute?.let { route -> topRequesters[route]?.let { runCatching { it.requestFocus() } } }
    }
}
