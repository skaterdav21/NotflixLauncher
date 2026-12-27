package com.nuvio.tv.ui.screens.home

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.nuvio.tv.MAX_SUPPORTED_FONT_SCALE
import com.nuvio.tv.mobile.rememberIsMobileView
import kotlin.math.abs
import kotlin.math.ceil
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Settings → Layout → Home Layout, Interface Size and Text Size: how big everything on Home is, and its text on top of that, in percent.
 * The Apps row's and posters' own card sizes still apply; this scales the result.
 */
internal data class HomeSize(val interfacePercent: Int = 100, val textPercent: Int = 100) {

    /** The density Home draws with. Text stays within the largest size the app's layouts hold. */
    fun density(base: Density) = Density(
        density = base.density * interfacePercent / 100f,
        fontScale = (base.fontScale * textPercent / 100f).coerceAtMost(maxOf(MAX_SUPPORTED_FONT_SCALE, base.fontScale))
    )

    /** A screen side in Home's dp. Rounded up, so a full-screen picture never stops short of the edge. */
    fun screenDp(dp: Int): Int = ceil(dp * 100.0 / interfacePercent).toInt()

    companion object {
        /** The steps of both sliders. */
        val OPTIONS = listOf(75, 80, 90, 100, 110)

        /** The step for a saved size, which may be from before these steps; halfway goes to the one nearer 100%. */
        fun nearestOption(percent: Int): Int = OPTIONS.minWith(compareBy({ abs(it - percent) }, { abs(it - 100) }))

        private const val PREFS = "launcher_home_size"
        private const val KEY_INTERFACE = "interface_percent"
        private const val KEY_TEXT = "text_percent"
        private val _size = MutableStateFlow<HomeSize?>(null)

        private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        fun get(context: Context): HomeSize = _size.value ?: prefs(context).let {
            HomeSize(
                interfacePercent = nearestOption(it.getInt(KEY_INTERFACE, 100)),
                textPercent = nearestOption(it.getInt(KEY_TEXT, 100))
            )
        }.also { _size.value = it }

        fun set(context: Context, size: HomeSize) {
            prefs(context).edit().putInt(KEY_INTERFACE, size.interfacePercent).putInt(KEY_TEXT, size.textPercent).apply()
            _size.value = size
        }

        /** Settings Sync wrote this from another TV: read it again. */
        fun reload(context: Context) { _size.value = null; get(context) }

        @Composable
        fun remembered(): HomeSize {
            val context = LocalContext.current
            val size by _size.collectAsState()
            return size ?: get(context)
        }
    }
}

/**
 * Draws Home at the chosen [HomeSize]. Menus and panels opened from Home are windows of their own, so they keep their
 * normal size. The phone view has its own layout and isn't scaled.
 */
@Composable
internal fun HomeSizeScope(content: @Composable () -> Unit) {
    val size = if (rememberIsMobileView()) HomeSize() else HomeSize.remembered()
    val baseDensity = LocalDensity.current
    val baseConfiguration = LocalConfiguration.current
    val density = remember(size, baseDensity) { size.density(baseDensity) }
    // Home sizes its hero and rows from the screen size in dp, so that has to match the density.
    val configuration = remember(size, baseConfiguration) {
        Configuration(baseConfiguration).apply {
            screenWidthDp = size.screenDp(baseConfiguration.screenWidthDp)
            screenHeightDp = size.screenDp(baseConfiguration.screenHeightDp)
        }
    }
    CompositionLocalProvider(LocalDensity provides density, LocalConfiguration provides configuration, content = content)
}
