package com.nuvio.tv.core.apps

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The shape of the app tiles on the Home Apps row, the Apps page and the gear panel.
 * [BANNER] is the original wide tile; [PILL] is a capsule as wide as a banner with the icon and the name; the
 * others are drawn from each app's square icon at the banner's height. Fork file; InstalledAppCard, the Apps page grid, the icon loader and
 * the Appearance setting use it.
 */
enum class AppTileShape(val key: String) {
    BANNER("banner"),
    ROUNDED_SQUARE("rounded_square"),
    CIRCLE("circle"),
    SQUARE("square"),
    /** The round icon and the app's name side by side in a capsule. */
    PILL("pill");

    /** True for the shapes drawn from the app's square icon rather than its TV banner. */
    val usesIcon: Boolean get() = this != BANNER

    /** The icon is shown in a circle (the circle tile, and the pill's icon), so its art is fitted inside one. */
    val round: Boolean get() = this == CIRCLE || this == PILL

    companion object {
        fun fromKey(key: String?): AppTileShape = values().firstOrNull { it.key == key } ?: BANNER
    }
}

/**
 * Two tile shapes: [shape] for the Home Apps row (circles by default), [menuShape] for the Apps page and the gear
 * panel's Apps (pills by default: they suit a list).
 */
object AppTileShapeStore {
    private const val PREFS = "launcher_app_tile_shape"
    private const val KEY = "shape"
    private const val KEY_MENU = "menu_shape"

    private val _shape = MutableStateFlow(AppTileShape.CIRCLE)
    val shape: StateFlow<AppTileShape> = _shape.asStateFlow()

    private val _menuShape = MutableStateFlow(AppTileShape.PILL)
    val menuShape: StateFlow<AppTileShape> = _menuShape.asStateFlow()

    @Volatile
    private var loaded = false

    /** Reads the saved shapes once. Cheap to call again. */
    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            _shape.value = prefs.getString(KEY, null)?.let { AppTileShape.fromKey(it) } ?: AppTileShape.CIRCLE
            _menuShape.value = prefs.getString(KEY_MENU, null)?.let { AppTileShape.fromKey(it) } ?: AppTileShape.PILL
            loaded = true
        }
    }

    /** Settings Sync wrote this from another TV: read it again. */
    fun reload(context: Context) { loaded = false; ensureLoaded(context) }

    fun set(context: Context, value: AppTileShape, menu: Boolean = false) {
        ensureLoaded(context)
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (menu) {
            prefs.edit().putString(KEY_MENU, value.key).apply()
            _menuShape.value = value
        } else {
            prefs.edit().putString(KEY, value.key).apply()
            _shape.value = value
        }
    }

    /** A tile's width for [shape]: banners and pills keep [bannerWidth]; icon shapes are as tall as the banner would be. */
    fun widthFor(bannerWidth: Dp, shape: AppTileShape): Dp = when (shape) {
        AppTileShape.BANNER, AppTileShape.PILL -> bannerWidth
        else -> bannerWidth * (9f / 16f)
    }
}

/**
 * How wide the Home Apps row's tiles are: the same six widths, and names, as Layout's poster card widths
 * (LayoutPosterCardSection).
 */
enum class AppsRowSize(val key: String, val widthDp: Int) {
    COMPACT("compact", 104),
    DENSE("dense", 112),
    STANDARD("standard", 120),
    BALANCED("balanced", 126),
    COMFORT("comfort", 134),
    LARGE("large", 140);

    companion object {
        private const val PREFS = "launcher_app_tile_shape"
        private const val KEY = "row_size_v2" // sizes changed: earlier choices start again from the default
        private val _size = MutableStateFlow(BALANCED)
        val size: StateFlow<AppsRowSize> = _size.asStateFlow()
        @Volatile private var loaded = false

        fun ensureLoaded(context: Context) {
            if (loaded) return
            val saved = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            // The earlier three sizes: Small (64dp), Medium (128dp) and Large (160dp).
            _size.value = values().firstOrNull { it.key == saved } ?: when (saved) {
                "small" -> COMPACT
                else -> BALANCED
            }
            loaded = true
        }

        /** Settings Sync wrote this from another TV: read it again. */
        fun reload(context: Context) { loaded = false; ensureLoaded(context) }

        fun set(context: Context, value: AppsRowSize) {
            ensureLoaded(context)
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, value.key).apply()
            _size.value = value
        }
    }
}

@Composable
fun rememberAppsRowSize(): AppsRowSize {
    val context = LocalContext.current
    remember(context) { AppsRowSize.ensureLoaded(context) }
    return AppsRowSize.size.collectAsState().value
}

/** Names under the icon tiles (circle, rounded, square) on Home. Banners carry their own name; pills show it inside. */
enum class AppNameMode(val key: String) {
    FOCUSED("focused"),
    ALWAYS("always"),
    OFF("off");

    companion object {
        fun fromKey(key: String?): AppNameMode = values().firstOrNull { it.key == key } ?: FOCUSED
    }
}

object AppNameModeStore {
    private const val PREFS = "launcher_app_tile_shape"
    private const val KEY = "name_mode"

    private val _mode = MutableStateFlow(AppNameMode.FOCUSED)
    val mode: StateFlow<AppNameMode> = _mode.asStateFlow()

    @Volatile
    private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            _mode.value = AppNameMode.fromKey(
                context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            )
            loaded = true
        }
    }

    /** Settings Sync wrote this from another TV: read it again. */
    fun reload(context: Context) { loaded = false; ensureLoaded(context) }

    fun set(context: Context, value: AppNameMode) {
        ensureLoaded(context)
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, value.key).apply()
        _mode.value = value
    }
}

@Composable
fun rememberAppNameMode(): AppNameMode {
    val context = LocalContext.current
    remember(context) { AppNameModeStore.ensureLoaded(context) }
    return AppNameModeStore.mode.collectAsState().value
}

/** The Home row's tile shape, or with [menu] the Apps page's and gear panel's. */
@Composable
fun rememberAppTileShape(menu: Boolean = false): AppTileShape {
    val context = LocalContext.current
    remember(context) { AppTileShapeStore.ensureLoaded(context) }
    val state: State<AppTileShape> = (if (menu) AppTileShapeStore.menuShape else AppTileShapeStore.shape).collectAsState()
    return state.value
}
