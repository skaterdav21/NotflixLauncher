package com.nuvio.tv.ui.appearance

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import com.nuvio.tv.domain.model.NotflixCardSize
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Notflix Launcher: how Home browses, the Netflix way. Every behaviour here has a switch in
 * Settings > Home > Browsing. Defaults favour smooth browsing: rows stay put, no art behind them.
 */
object NotflixBrowseStyle {
    /** How rows move as focus travels. */
    enum class Glide { NETFLIX, CLASSIC }
    /** How long a glide takes. */
    enum class Speed(val millis: Int) { RELAXED(420), NORMAL(320), QUICK(220) }
    /** The art box of an expanded card. */
    enum class ExpandShape { WIDESCREEN, TALL }
    /** When the trailer starts on an expanded card. */
    enum class TrailerStart { QUICK, NORMAL }

    private const val PREFS = "notflix_browse_style"
    private var prefs: SharedPreferences? = null

    private val _glide = MutableStateFlow(Glide.CLASSIC)
    val glide: StateFlow<Glide> = _glide.asStateFlow()
    private val _speed = MutableStateFlow(Speed.NORMAL)
    val speed: StateFlow<Speed> = _speed.asStateFlow()
    private val _expandShape = MutableStateFlow(ExpandShape.WIDESCREEN)
    val expandShape: StateFlow<ExpandShape> = _expandShape.asStateFlow()
    private val _expandOnHover = MutableStateFlow(true)
    val expandOnHover: StateFlow<Boolean> = _expandOnHover.asStateFlow()
    private val _trailerStart = MutableStateFlow(TrailerStart.QUICK)
    val trailerStart: StateFlow<TrailerStart> = _trailerStart.asStateFlow()
    private val _immersive = MutableStateFlow(false)
    val immersiveBackground: StateFlow<Boolean> = _immersive.asStateFlow()
    private val _downIntoButtons = MutableStateFlow(true)
    /** Down on an open card steps into its buttons (true) or moves to the next row (false, Netflix). */
    val downIntoButtons: StateFlow<Boolean> = _downIntoButtons.asStateFlow()
    private val _dimOthers = MutableStateFlow(true)
    /** Cards around an expanded card dim a little so the open one stands out. */
    val dimAroundExpanded: StateFlow<Boolean> = _dimOthers.asStateFlow()

    fun initialize(context: Context) {
        val sp = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = sp
        // Notflix Launcher 1.0.64: rows stay put and the art behind the rows is off (smoother, lighter).
        // Applied once to every install, including ones that saved the old defaults with Reset.
        if (!sp.getBoolean("defaults_v2", false)) {
            sp.edit().putString("glide", Glide.CLASSIC.name).putBoolean("immersive_background", false)
                .putBoolean("defaults_v2", true).apply()
        }
        _glide.value = enumOr(sp.getString("glide", null), Glide.CLASSIC)
        _speed.value = enumOr(sp.getString("speed", null), Speed.NORMAL)
        _expandShape.value = enumOr(sp.getString("expand_shape", null), ExpandShape.WIDESCREEN)
        _expandOnHover.value = sp.getBoolean("expand_on_hover", true)
        _trailerStart.value = enumOr(sp.getString("trailer_start", null), TrailerStart.QUICK)
        _immersive.value = sp.getBoolean("immersive_background", false)
        _dimOthers.value = sp.getBoolean("dim_around_expanded", true)
        // v2 key: Down now steps into an open card's buttons by default (Left/Right then walk them).
        _downIntoButtons.value = sp.getBoolean("down_into_buttons_v2", true)
    }

    fun setGlide(value: Glide) { _glide.value = value; prefs?.edit()?.putString("glide", value.name)?.apply() }
    fun setSpeed(value: Speed) { _speed.value = value; prefs?.edit()?.putString("speed", value.name)?.apply() }
    fun setExpandShape(value: ExpandShape) { _expandShape.value = value; prefs?.edit()?.putString("expand_shape", value.name)?.apply() }
    fun setExpandOnHover(value: Boolean) { _expandOnHover.value = value; prefs?.edit()?.putBoolean("expand_on_hover", value)?.apply() }
    fun setTrailerStart(value: TrailerStart) { _trailerStart.value = value; prefs?.edit()?.putString("trailer_start", value.name)?.apply() }
    fun setImmersiveBackground(value: Boolean) { _immersive.value = value; prefs?.edit()?.putBoolean("immersive_background", value)?.apply() }
    fun setDownIntoButtons(value: Boolean) { _downIntoButtons.value = value; prefs?.edit()?.putBoolean("down_into_buttons_v2", value)?.apply() }
    fun setDimAroundExpanded(value: Boolean) { _dimOthers.value = value; prefs?.edit()?.putBoolean("dim_around_expanded", value)?.apply() }

    /** Back to the Netflix-style defaults (Settings > Home > Browsing > Reset). */
    fun resetToDefaults() {
        setGlide(Glide.CLASSIC); setSpeed(Speed.NORMAL); setExpandShape(ExpandShape.WIDESCREEN)
        setExpandOnHover(true); setTrailerStart(TrailerStart.QUICK); setImmersiveBackground(false); setDimAroundExpanded(true); setDownIntoButtons(true)
        setDownIntoButtons(false)
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: fallback

    /**
     * True when this key should step into an open card's buttons. With the Netflix default, Down from the
     * card itself moves rows; once the buttons are entered (Down setting on), they behave as before.
     */
    internal fun entersButtons(key: com.nuvio.tv.ui.screens.home.NotflixCardKey, inButtons: Boolean): Boolean =
        inButtons || key != com.nuvio.tv.ui.screens.home.NotflixCardKey.DOWN || _downIntoButtons.value

    /** Netflix's TV ease: a quick start that settles softly, never an overshoot. */
    val NetflixEase = CubicBezierEasing(0.25f, 0.1f, 0.0f, 1.0f)

    /** The glide for a single press. */
    fun glideSpec(): AnimationSpec<Float> = tween(_speed.value.millis, easing = NetflixEase)

    /** A held key keeps gliding, just faster, so focus never waits on the animation. */
    fun heldGlideSpec(): AnimationSpec<Float> =
        tween((_speed.value.millis * 0.45f).toInt().coerceAtLeast(90), easing = androidx.compose.animation.core.LinearOutSlowInEasing)

    /**
     * Width of an expanded card whose art box is exactly 16:9 (trailers fit without cropping) while the
     * info panel under it keeps the room it needs. Never wider than the tall card, never narrower than its minimum.
     */
    fun widescreenExpandedWidth(size: NotflixCardSize): Int {
        val height = NotflixVisualSpec.expandedHeight(size)
        val panel = NotflixVisualSpec.PANEL_MIN_CONTENT_HEIGHT + NotflixVisualSpec.PANEL_PADDING * 2
        val fromHeight = ((height - panel) * 16f / 9f).toInt()
        return fromHeight.coerceIn(NotflixVisualSpec.EXPANDED_MIN_WIDTH, NotflixVisualSpec.expandedWidth(size))
    }

    /** The expanded width Home actually uses for the current shape. */
    fun expandedWidth(size: NotflixCardSize): Int =
        if (_expandShape.value == ExpandShape.WIDESCREEN) widescreenExpandedWidth(size) else NotflixVisualSpec.expandedWidth(size)

    /** Trailer dwell: Quick starts the clip shortly after the card opens. */
    fun previewDwellMs(openDelayMs: Long): Long = when (_trailerStart.value) {
        TrailerStart.QUICK -> maxOf(900L, openDelayMs + 350L)
        TrailerStart.NORMAL -> maxOf(NotflixVisualSpec.PREVIEW_DWELL_MS, openDelayMs + NotflixVisualSpec.PREVIEW_AFTER_OPEN_MS)
    }
}
