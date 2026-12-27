package com.nuvio.tv.launcher

import android.content.Context
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nuvio.tv.ui.components.LauncherLogo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Settings → Sidebar → Logo: the launcher's logo at the top of the side menu. Off unless switched on, so the pages fill the menu. */
object LauncherMenuLogo {
    private const val PREFS = "launcher_menu_logo"
    private const val KEY_SHOWN = "shown"

    @Volatile private var loaded = false
    private val _shown = MutableStateFlow(false)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun shown(context: Context): StateFlow<Boolean> {
        if (!loaded) reload(context)
        return _shown.asStateFlow()
    }

    /** Settings Sync wrote this from another TV: read it again. */
    fun reload(context: Context) {
        _shown.value = prefs(context).getBoolean(KEY_SHOWN, false)
        loaded = true
    }

    fun setShown(context: Context, on: Boolean) {
        _shown.value = on
        loaded = true
        prefs(context).edit().putBoolean(KEY_SHOWN, on).apply()
    }
}

internal val MENU_LOGO_HEIGHT = 42.dp

@Composable
internal fun rememberMenuLogoShown(): State<Boolean> {
    val context = LocalContext.current
    return remember(context) { LauncherMenuLogo.shown(context) }.collectAsState()
}

/** The launcher logo in the colours picked under App Icon & Banner. The menu builds it each time it opens, so a new pick shows. */
@Composable
internal fun MenuLogo(alpha: Float = 1f) {
    val context = LocalContext.current
    val option = remember(context) { AppIconSplash.selectedOption(context) }
    LauncherLogo(
        // Kept as one picture while the menu slides open, so the logo's layers aren't drawn again every frame.
        modifier = Modifier
            .graphicsLayer {
                this.alpha = alpha
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .height(MENU_LOGO_HEIGHT),
        option = option
    )
}
