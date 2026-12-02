package com.notflix.mobile.appearance

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.notflix.mobile.streams.NotflixProfileStorage

/** Theme colour choices; red is the Notflix default. Same list and stored names as the TV app. */
enum class NotflixAccentColor(val argb: Long) {
    RED(0xFFE50914),
    BLUE(0xFF2D7FF9),
    GREEN(0xFF1DB954),
    PURPLE(0xFF8B5CF6),
    ORANGE(0xFFF5761A),
    PINK(0xFFE5197F);

    val color: Color get() = Color(argb)
}

/**
 * The accent every Notflix screen reads ([NotflixColors.Accent]). Backed by Compose state, so
 * changing it re-themes the running app.
 */
object NotflixAccent {
    // shortcut: one app-wide choice stored under profile 0; per-profile colours would need a reload on profile switch.
    private const val STORAGE_PROFILE = 0
    private const val KEY = "notflix_accent_color"

    private var loaded = false
    private var selectedState by mutableStateOf(NotflixAccentColor.RED)

    val selected: NotflixAccentColor get() = selectedState

    val color: Color get() = selected.color

    /** Darker shade for pressed states and secondary fills (the red's was #B20710). */
    val dark: Color get() = lerp(color, Color.Black, 0.22f)

    private val BaseBackground = Color(0xFF0B0B0D)
    private val BaseSurface = Color(0xFF18181D)
    private val BaseCard = Color(0xFF222228)
    private val BaseDivider = Color(0xFF26262C)

    /** Subtle dark tint matching the chosen accent (classic neutral dark for Red). */
    val background: Color get() = if (selected == NotflixAccentColor.RED) BaseBackground else lerp(BaseBackground, color, 0.08f)
    val surface: Color get() = if (selected == NotflixAccentColor.RED) BaseSurface else lerp(BaseSurface, color, 0.08f)
    val card: Color get() = if (selected == NotflixAccentColor.RED) BaseCard else lerp(BaseCard, color, 0.08f)
    val divider: Color get() = if (selected == NotflixAccentColor.RED) BaseDivider else lerp(BaseDivider, color, 0.08f)

    fun select(choice: NotflixAccentColor) {
        loaded = true
        selectedState = choice
        NotflixProfileStorage.save(STORAGE_PROFILE, KEY, choice.name)
    }

    fun ensureLoaded() {
        if (loaded) return
        reload()
    }

    fun reload() {
        loaded = true
        val stored = NotflixProfileStorage.load(STORAGE_PROFILE, KEY)
        val choice = NotflixAccentColor.entries.firstOrNull { it.name == stored } ?: NotflixAccentColor.RED
        if (choice != selectedState) selectedState = choice
    }

    fun hex(): String = "#" + (selected.argb and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()
}
