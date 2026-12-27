package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.model.AppFont
import com.nuvio.tv.domain.model.AppSkin
import com.nuvio.tv.domain.model.AppTheme
import com.nuvio.tv.domain.model.CustomThemeColors
import com.nuvio.tv.domain.model.SettingsUiStyle
import com.nuvio.tv.domain.model.ThemeChoice
import com.nuvio.tv.domain.model.ThemeSelection
import com.nuvio.tv.ui.theme.MyTheme
import com.nuvio.tv.ui.theme.MyThemes
import com.nuvio.tv.ui.theme.UserTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ThemeDataStore @Inject constructor(
    private val factory: ProfileDataStoreFactory,
    private val profileManager: ProfileManager
) {
    companion object {
        private const val FEATURE = "theme_settings"
    }

    private fun store(profileId: Int = profileManager.activeProfileId.value) =
        factory.get(profileId, FEATURE)

    private val themeKey = stringPreferencesKey("selected_theme")
    private val customThemeColorsKey = stringPreferencesKey("custom_theme_colors")
    private val fontKey = stringPreferencesKey("selected_font")
    private val amoledModeKey = booleanPreferencesKey("amoled_mode")
    private val amoledSurfacesModeKey = booleanPreferencesKey("amoled_surfaces_mode")
    private val settingsUiStyleKey = stringPreferencesKey("settings_ui_style")
    private val launcherSkinKey = stringPreferencesKey("launcher_skin")
    private val settingsSkinKey = stringPreferencesKey("settings_skin")
    private val myThemesKey = stringPreferencesKey("my_themes")

    val themeSelection: Flow<ThemeSelection> = profileManager.activeProfileId.flatMapLatest { pid ->
        factory.get(pid, FEATURE).data.map { prefs ->
            ThemeSelection(
                theme = prefs[themeKey]?.let { name -> AppTheme.entries.firstOrNull { it.name == name } },
                customColors = CustomThemeColors.decode(prefs[customThemeColorsKey])
            )
        }
    }

    val selectedFont: Flow<AppFont> = profileManager.activeProfileId.flatMapLatest { pid ->
        factory.get(pid, FEATURE).data.map { prefs ->
            val fontName = prefs[fontKey] ?: AppFont.INTER.name
            try {
                AppFont.valueOf(fontName)
            } catch (e: IllegalArgumentException) {
                AppFont.INTER
            }
        }
    }

    val amoledMode: Flow<Boolean> = profileManager.activeProfileId.flatMapLatest { pid ->
        factory.get(pid, FEATURE).data.map { prefs ->
            prefs[amoledModeKey] ?: false
        }
    }

    val amoledSurfacesMode: Flow<Boolean> = profileManager.activeProfileId.flatMapLatest { pid ->
        factory.get(pid, FEATURE).data.map { prefs ->
            prefs[amoledSurfacesModeKey] ?: false
        }
    }

    val settingsUiStyle: Flow<SettingsUiStyle> = profileManager.activeProfileId.flatMapLatest { pid ->
        factory.get(pid, FEATURE).data.map { prefs ->
            val styleName = prefs[settingsUiStyleKey] ?: SettingsUiStyle.CLASSIC.name
            try {
                SettingsUiStyle.valueOf(styleName)
            } catch (e: IllegalArgumentException) {
                SettingsUiStyle.CLASSIC
            }
        }
    }

    /** The themes this profile added. */
    val myThemes: Flow<List<MyTheme>> = profileManager.activeProfileId.flatMapLatest { pid ->
        factory.get(pid, FEATURE).data.map { it[myThemesKey] }.distinctUntilChanged().map(MyThemes::decode)
    }

    /** The themes (Classic, Glass, an added one) of the launcher and of Settings. */
    val skins: Flow<Pair<ThemeChoice, ThemeChoice>> = profileManager.activeProfileId.flatMapLatest { pid ->
        factory.get(pid, FEATURE).data.map { prefs ->
            Triple(prefs[launcherSkinKey], prefs[settingsSkinKey], prefs[myThemesKey])
        }.distinctUntilChanged().map { (launcher, settings, saved) ->
            // Most profiles use a built-in theme: the added ones are read only for one of them.
            val mine = if (listOf(launcher, settings).any { it?.startsWith(MyTheme.PREFIX) == true }) MyThemes.decode(saved) else emptyList()
            MyThemes.choice(launcher, mine) to MyThemes.choice(settings, mine)
        }
    }

    suspend fun setLauncherSkin(skin: ThemeChoice) {
        store().edit { prefs -> prefs[launcherSkinKey] = skin.key }
    }

    suspend fun setSettingsSkin(skin: ThemeChoice) {
        store().edit { prefs -> prefs[settingsSkinKey] = skin.key }
    }

    /** Adds [theme], or updates the one of its name and maker. Null: there is no room. */
    suspend fun addTheme(theme: UserTheme): MyTheme? {
        var added: MyTheme? = null
        store().edit { prefs ->
            val (all, entry) = MyThemes.add(MyThemes.decode(prefs[myThemesKey]), theme, UUID.randomUUID().toString().take(8)) ?: return@edit
            prefs[myThemesKey] = MyThemes.encode(all, MyThemes.removed(prefs[myThemesKey]))
            added = entry
        }
        return added
    }

    /** What used it goes back to Classic. */
    suspend fun removeTheme(theme: MyTheme) {
        store().edit { prefs ->
            val saved = prefs[myThemesKey]
            prefs[myThemesKey] = MyThemes.encode(MyThemes.decode(saved).filterNot { it.id == theme.id }, MyThemes.removed(saved) + theme.id)
            for (key in listOf(launcherSkinKey, settingsSkinKey)) if (prefs[key] == theme.key) prefs.remove(key)
        }
    }

    suspend fun setTheme(theme: AppTheme) {
        store().edit { prefs ->
            prefs[themeKey] = theme.name
        }
    }

    suspend fun setCustomTheme(colors: CustomThemeColors) {
        store().edit { prefs ->
            prefs[customThemeColorsKey] = colors.encode()
            prefs[themeKey] = AppTheme.CUSTOM.name
        }
    }

    suspend fun setFont(font: AppFont) {
        store().edit { prefs ->
            prefs[fontKey] = font.name
        }
    }

    suspend fun setAmoledMode(enabled: Boolean) {
        store().edit { prefs ->
            prefs[amoledModeKey] = enabled
            if (!enabled) {
                prefs[amoledSurfacesModeKey] = false
            }
        }
    }

    suspend fun setAmoledSurfacesMode(enabled: Boolean) {
        store().edit { prefs ->
            prefs[amoledSurfacesModeKey] = enabled
        }
    }

    suspend fun setSettingsUiStyle(style: SettingsUiStyle) {
        store().edit { prefs ->
            prefs[settingsUiStyleKey] = style.name
        }
    }

    suspend fun getThemeForProfile(profileId: Int): AppTheme? {
        val prefs = factory.get(profileId, FEATURE).data.first()
        return prefs[themeKey]?.let { name -> AppTheme.entries.firstOrNull { it.name == name } }
    }

    fun observeThemeForProfile(profileId: Int): Flow<AppTheme?> =
        factory.get(profileId, FEATURE).data.map { prefs ->
            prefs[themeKey]?.let { name -> AppTheme.entries.firstOrNull { it.name == name } }
        }
}
