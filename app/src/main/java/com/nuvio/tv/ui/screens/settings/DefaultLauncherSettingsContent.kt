package com.nuvio.tv.ui.screens.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Accessibility
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoSizeSelectLarge
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.SportsScore
import androidx.compose.material.icons.filled.SwitchAccount
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import com.nuvio.tv.ui.screens.setup.LauncherSetupWizardPrefs
import com.nuvio.tv.R
import com.nuvio.tv.core.apps.AppNameMode
import com.nuvio.tv.core.apps.AppNameModeStore
import com.nuvio.tv.core.apps.AppTileShape
import com.nuvio.tv.core.apps.AppTileShapeStore
import com.nuvio.tv.core.apps.AppsRowVisibility
import com.nuvio.tv.core.apps.AppsBackdropMode
import com.nuvio.tv.core.apps.AppsRowBackdropStore
import com.nuvio.tv.core.apps.AppsRowSize
import com.nuvio.tv.core.apps.rememberAppsRowSize
import com.nuvio.tv.core.apps.rememberAppNameMode
import com.nuvio.tv.core.apps.rememberAppTileShape
import com.nuvio.tv.core.launcher.AccessibilityWatchdog
import com.nuvio.tv.core.launcher.LocalAdbSetupFactory
import com.nuvio.tv.launcher.LauncherNowPlayingSettings
import com.nuvio.tv.ui.components.rememberLauncherSetupState
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.launch

/**
 * Settings → Launcher. Everything the launcher adds, in one place and in Nuvio's own settings look, each row with a
 * line saying what it does: whether the Home button opens Nuvio (selecting it runs the phone setup that makes it),
 * the app tiles' look, Now Playing, and, folded away,
 * the Home-button troubleshooting tools (with the launcher tools from the phone page, LauncherDeviceTools). Settings → Appearance and Menu & Features no longer carry launcher cards.
 */
@Composable
internal fun DefaultLauncherSettingsContent(initialFocusRequester: FocusRequester? = null) {
    val setup = rememberLauncherSetupState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Null on flavors without the on-device setup.
    val selfSetup = remember { LocalAdbSetupFactory.create(context) }
    val secureGranted = remember { AccessibilityWatchdog.canWriteSecureSettings(context) }
    var keepOverride by remember { mutableStateOf(AccessibilityWatchdog.isOptedIn(context)) }
    var smoothVolume by remember { mutableStateOf(com.nuvio.tv.core.launcher.LauncherVolumeKeys.isEnabled(context)) }
    var troubleshooting by remember { mutableStateOf(false) }

    var appsRowShown by remember { mutableStateOf(AppsRowVisibility.shown(context)) }
    val tileShape = rememberAppTileShape()
    val menuShape = rememberAppTileShape(menu = true)
    val nameMode = rememberAppNameMode()
    val rowSize = rememberAppsRowSize()
    remember(context) { com.nuvio.tv.core.apps.AppsRowOrientation.ensureLoaded(context) }
    val rowOrientation by com.nuvio.tv.core.apps.AppsRowOrientation.value.collectAsState()
    // Which tile style is being picked: false the Home row, true the Apps page and panel; null none.
    var pickingStyleFor by remember { mutableStateOf<Boolean?>(null) }
    AppsRowBackdropStore.ensureLoaded(context)
    val background by AppsRowBackdropStore.mode.collectAsState()
    val wallpaper by AppsRowBackdropStore.wallpaper.collectAsState()
    var showWallpaperPicker by remember { mutableStateOf(false) }

    val iconPacks: IconPackSettingsViewModel = hiltViewModel()
    val iconPackState by iconPacks.uiState.collectAsStateWithLifecycle()
    var showIconPackDialog by remember { mutableStateOf(false) }
    val packName = iconPackState.selectedIconPackPackage?.let { selected ->
        iconPackState.installedIconPacks.firstOrNull { it.packageName == selected }?.name ?: selected
    }

    val navigationSounds by remember { com.nuvio.tv.core.launcher.NavigationSounds.enabled(context) }.collectAsState()
    val nowPlayingCard by remember { LauncherNowPlayingSettings.cardOnHome(context) }.collectAsState()
    val sportsScores by remember { com.nuvio.tv.ui.screens.home.HomeSportsScores.enabled(context) }.collectAsState()
    val playingDots by remember { LauncherNowPlayingSettings.playingDots(context) }.collectAsState()
    val playingInMenu by remember { LauncherNowPlayingSettings.playingAppInMenu(context) }.collectAsState()

    val homeWorks = com.nuvio.tv.core.launcher.LauncherSetup.isDefaultHome(context) || setup.isAccessibilityActive
    // Shield and Google TV ignore the Home role: asking for it only bounces the user out to the TV's own launcher.
    val roleIgnored = remember { com.nuvio.tv.core.launcher.DebuggingStatus.homeRoleIgnored(context) }

    // The same frame as Nuvio's other settings pages: header, then one card holding the sections.
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SettingsDetailHeader(
            title = stringResource(R.string.settings_default_launcher),
            subtitle = stringResource(R.string.launcher_settings_subtitle)
        )
        SettingsGroupCard(modifier = Modifier.fillMaxWidth().weight(1f)) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)
        ) {

        SettingsSectionLabel(stringResource(R.string.launcher_settings_section_home))
        // One row: what Home does now, and selecting it (re)runs the setup that makes Home open Nuvio.
        PageRow(
            label = stringResource(R.string.launcher_settings_home_button),
            icon = Icons.Default.Home,
            value = stringResource(if (homeWorks) R.string.launcher_settings_home_works else R.string.launcher_settings_home_not_set),
            description = stringResource(
                when {
                    homeWorks -> R.string.launcher_settings_home_desc_works
                    else -> R.string.launcher_settings_home_desc_setup
                }
            ),
            chevron = true,
            // The whole first-run setup again, from its first screen.
            onClick = { LauncherSetupWizardPrefs.openFromStart(context) },
            modifier = if (initialFocusRequester != null) Modifier.focusRequester(initialFocusRequester) else Modifier
        )
        ProfileIdleSettingsRow(icon = Icons.Default.SwitchAccount)
        PageToggle(
            label = stringResource(R.string.launcher_settings_navigation_sounds),
            icon = Icons.Default.VolumeUp,
            description = stringResource(R.string.launcher_settings_navigation_sounds_desc),
            checked = navigationSounds,
            onToggle = { com.nuvio.tv.core.launcher.NavigationSounds.setEnabled(context, !navigationSounds) }
        )

        SettingsSectionLabel(stringResource(R.string.launcher_settings_section_apps))
        // Per profile, unlike hiding the row in Content & Discovery (shared by profiles that use the main add-ons).
        PageToggle(
            label = stringResource(R.string.launcher_settings_apps_row_shown),
            icon = Icons.Default.Apps,
            description = stringResource(R.string.launcher_settings_apps_row_shown_desc),
            checked = appsRowShown,
            onToggle = {
                appsRowShown = !appsRowShown
                AppsRowVisibility.set(context, appsRowShown)
            }
        )
        PageRow(
            label = stringResource(R.string.launcher_settings_tile_style),
            icon = Icons.Default.ViewModule,
            description = stringResource(R.string.launcher_settings_tile_style_desc),
            value = tileShape.label(),
            chevron = true,
            onClick = { pickingStyleFor = false }
        )
        PageRow(
            label = stringResource(R.string.launcher_settings_menu_tile_style),
            icon = Icons.Default.Apps,
            description = stringResource(R.string.launcher_settings_menu_tile_style_desc),
            value = menuShape.label(),
            chevron = true,
            onClick = { pickingStyleFor = true }
        )
        if (tileShape.usesIcon && tileShape != AppTileShape.PILL) {
            PageChoice(
                label = stringResource(R.string.launcher_settings_app_names),
                icon = Icons.Default.Title,
                description = stringResource(R.string.launcher_settings_app_names_desc),
                options = AppNameMode.values().toList(),
                selected = nameMode,
                optionLabel = { it.label() },
                onSelect = { AppNameModeStore.set(context, it) }
            )
        }
        PageChoice(
            label = stringResource(R.string.launcher_settings_row_size),
            icon = Icons.Default.PhotoSizeSelectLarge,
            description = stringResource(R.string.launcher_settings_row_size_desc),
            options = AppsRowSize.values().toList(),
            selected = rowSize,
            optionLabel = { it.label() },
            onSelect = { AppsRowSize.set(context, it) }
        )
        // Landscape or portrait tiles, apart from the posters' landscape mode.
        PageChoice(
            label = stringResource(R.string.launcher_settings_row_orientation),
            icon = Icons.Default.ViewModule,
            description = stringResource(R.string.launcher_settings_row_orientation_desc),
            options = com.nuvio.tv.core.apps.AppsRowOrientation.values().toList(),
            selected = rowOrientation,
            optionLabel = {
                stringResource(
                    if (it.landscape) R.string.launcher_settings_row_orientation_landscape else R.string.launcher_settings_row_orientation_portrait
                )
            },
            onSelect = { com.nuvio.tv.core.apps.AppsRowOrientation.set(context, it) }
        )
        PageChoice(
            label = stringResource(R.string.launcher_settings_app_background),
            icon = Icons.Default.Wallpaper,
            description = stringResource(
                when (background) {
                    AppsBackdropMode.GLOW -> R.string.launcher_settings_background_glow_desc
                    AppsBackdropMode.ARTWORK -> R.string.launcher_settings_background_artwork_desc
                    AppsBackdropMode.CUSTOM -> R.string.launcher_settings_background_custom_desc
                }
            ),
            options = AppsBackdropMode.values().toList(),
            selected = background,
            optionLabel = { it.label() },
            // Only the choice changes here; the picture is picked from its own row below, when asked.
            onSelect = { AppsRowBackdropStore.setMode(context, it) }
        )
        if (background == AppsBackdropMode.CUSTOM) {
            PageRow(
                label = stringResource(R.string.launcher_settings_wallpaper),
                icon = Icons.Default.Image,
                description = stringResource(R.string.launcher_settings_wallpaper_desc),
                value = stringResource(if (wallpaper != null) R.string.launcher_settings_change else R.string.launcher_settings_choose),
                chevron = true,
                onClick = { showWallpaperPicker = true }
            )
        }
        PageRow(
            label = stringResource(R.string.appearance_icon_pack_row_title),
            icon = Icons.Default.Palette,
            description = stringResource(R.string.launcher_settings_icon_pack_desc),
            value = packName ?: stringResource(R.string.launcher_settings_none),
            chevron = true,
            onClick = {
                iconPacks.refresh()
                showIconPackDialog = true
            }
        )

        LauncherClockWeatherSettings()

        SettingsSectionLabel(stringResource(R.string.launcher_settings_section_now_playing))
        PageToggle(
            label = stringResource(R.string.launcher_settings_now_playing_card),
            icon = Icons.Default.MusicNote,
            description = stringResource(R.string.launcher_settings_now_playing_card_desc),
            checked = nowPlayingCard,
            onToggle = { LauncherNowPlayingSettings.setCardOnHome(context, !nowPlayingCard) }
        )
        PageToggle(
            label = stringResource(R.string.launcher_settings_sports_scores),
            icon = Icons.Default.SportsScore,
            description = stringResource(R.string.launcher_settings_sports_scores_desc),
            checked = sportsScores,
            onToggle = { com.nuvio.tv.ui.screens.home.HomeSportsScores.setEnabled(context, !sportsScores) }
        )
        PageToggle(
            label = stringResource(R.string.launcher_settings_playing_dots),
            icon = Icons.Default.FiberManualRecord,
            description = stringResource(R.string.launcher_settings_playing_dots_desc),
            checked = playingDots,
            onToggle = { LauncherNowPlayingSettings.setPlayingDots(context, !playingDots) }
        )
        PageToggle(
            label = stringResource(R.string.launcher_settings_playing_in_menu),
            icon = Icons.Default.Menu,
            description = stringResource(R.string.launcher_settings_playing_in_menu_desc),
            checked = playingInMenu,
            onToggle = { LauncherNowPlayingSettings.setPlayingAppInMenu(context, !playingInMenu) }
        )

        SettingsSectionLabel(stringResource(R.string.launcher_settings_section_troubleshooting))
        PageRow(
            label = stringResource(R.string.launcher_settings_troubleshooting),
            icon = Icons.Default.Build,
            description = stringResource(R.string.launcher_settings_troubleshooting_desc),
            value = stringResource(if (troubleshooting) R.string.launcher_settings_hide else R.string.launcher_settings_show),
            onClick = { troubleshooting = !troubleshooting }
        )
        if (troubleshooting) {
            if (!roleIgnored) PageRow(
                label = stringResource(R.string.launcher_settings_home_choice),
                icon = Icons.Default.Home,
                description = stringResource(R.string.launcher_settings_home_choice_desc),
                value = stringResource(if (setup.isDefaultHome) R.string.launcher_settings_nuvio else R.string.launcher_settings_other),
                chevron = true,
                onClick = setup.requestDefaultHome
            )
            PageRow(
                label = stringResource(R.string.settings_open_home_settings),
                icon = Icons.Default.Settings,
                description = stringResource(R.string.launcher_settings_open_home_settings_desc),
                chevron = true,
                enabled = !setup.settingsUnavailable,
                onClick = setup.openHomeSettings
            )
            PageRow(
                label = stringResource(R.string.launcher_settings_override),
                icon = Icons.Default.Accessibility,
                description = stringResource(R.string.launcher_settings_override_desc),
                value = stringResource(
                    when {
                        setup.isAccessibilityActive -> R.string.launcher_settings_on
                        setup.isAccessibilityEnabled -> R.string.launcher_settings_starting
                        else -> R.string.launcher_settings_off
                    }
                ),
                chevron = true,
                onClick = setup.openAccessibilitySettings
            )
            if (setup.isAccessibilityEnabled) {
                PageToggle(
                    label = stringResource(R.string.launcher_settings_smooth_volume),
                    icon = Icons.Default.VolumeUp,
                    description = stringResource(R.string.launcher_settings_smooth_volume_desc),
                    checked = smoothVolume,
                    onToggle = {
                        smoothVolume = !smoothVolume
                        com.nuvio.tv.core.launcher.LauncherVolumeKeys.setEnabled(context, smoothVolume)
                    }
                )
            }
            if (secureGranted) {
                PageToggle(
                    label = stringResource(R.string.launcher_settings_keep_override),
                    icon = Icons.Default.Lock,
                    description = stringResource(R.string.launcher_settings_keep_override_desc),
                    checked = keepOverride,
                    onToggle = {
                        keepOverride = !keepOverride
                        AccessibilityWatchdog.setOptIn(context, keepOverride)
                    }
                )
            }
            // The launcher tools that were on the phone page's More options.
            if (selfSetup != null) LauncherDeviceTools(selfSetup)
            if (selfSetup == null) {
                Text(
                    stringResource(R.string.self_setup_unavailable_build),
                    color = androidx.compose.ui.graphics.Color(0xFFF0B35A),
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }
        }
        }
    }

    if (showWallpaperPicker) {
        PictureBrowserDialog(
            title = stringResource(R.string.apps_row_wallpaper_title),
            onDismiss = { showWallpaperPicker = false },
            onPicked = { uri ->
                showWallpaperPicker = false
                scope.launch {
                    if (!AppsRowBackdropStore.setWallpaper(context, uri)) {
                        Toast.makeText(context, R.string.apps_row_wallpaper_failed, Toast.LENGTH_LONG).show()
                    }
                }
            }
        )
    }
    pickingStyleFor?.let { menu ->
        AppTileStyleDialog(
            title = stringResource(if (menu) R.string.launcher_settings_menu_tile_style else R.string.launcher_settings_tile_style),
            options = TILE_STYLES,
            selected = if (menu) menuShape else tileShape,
            label = { it.label() },
            onSelect = { AppTileShapeStore.set(context, it, menu); pickingStyleFor = null },
            onDismiss = { pickingStyleFor = null }
        )
    }
    if (showIconPackDialog) {
        IconPackPickerDialog(
            installedPacks = iconPackState.installedIconPacks,
            selectedPackage = iconPackState.selectedIconPackPackage,
            isLoading = iconPackState.isLoadingIconPacks,
            onSelect = { pkg ->
                iconPacks.select(pkg)
                showIconPackDialog = false
            },
            onDismiss = { showIconPackDialog = false }
        )
    }
}

/** The order the Tile style row steps through. */
private val TILE_STYLES = listOf(
    AppTileShape.BANNER,
    AppTileShape.PILL,
    AppTileShape.CIRCLE,
    AppTileShape.ROUNDED_SQUARE,
    AppTileShape.SQUARE
)

@Composable
private fun AppTileShape.label(): String = stringResource(
    when (this) {
        AppTileShape.BANNER -> R.string.appearance_app_tile_shape_banner
        AppTileShape.PILL -> R.string.launcher_settings_tile_pill
        AppTileShape.CIRCLE -> R.string.appearance_app_tile_shape_circle
        AppTileShape.ROUNDED_SQUARE -> R.string.appearance_app_tile_shape_rounded_square
        AppTileShape.SQUARE -> R.string.appearance_app_tile_shape_square
    }
)

@Composable
private fun AppNameMode.label(): String = stringResource(
    when (this) {
        AppNameMode.FOCUSED -> R.string.launcher_settings_names_focused
        AppNameMode.ALWAYS -> R.string.launcher_settings_names_always
        AppNameMode.OFF -> R.string.launcher_settings_off
    }
)

@Composable
private fun AppsBackdropMode.label(): String = stringResource(
    when (this) {
        AppsBackdropMode.GLOW -> R.string.launcher_settings_background_glow
        AppsBackdropMode.ARTWORK -> R.string.launcher_settings_background_artwork
        AppsBackdropMode.CUSTOM -> R.string.launcher_settings_background_custom
    }
)

@Composable
private fun AppsRowSize.label(): String = stringResource(
    when (this) {
        AppsRowSize.COMPACT -> R.string.layout_preset_compact
        AppsRowSize.DENSE -> R.string.layout_preset_dense
        AppsRowSize.STANDARD -> R.string.layout_preset_standard
        AppsRowSize.BALANCED -> R.string.layout_preset_balanced
        AppsRowSize.COMFORT -> R.string.layout_preset_comfort
        AppsRowSize.LARGE -> R.string.layout_preset_large
    }
)

// Rows in Nuvio's own settings style, keeping this page's simple call sites.

@Composable
internal fun PageRow(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    value: String? = null,
    description: String? = null,
    @Suppress("UNUSED_PARAMETER") chevron: Boolean = true,
    enabled: Boolean = true
) = SettingsActionRow(
    title = label,
    subtitle = description,
    value = value,
    onClick = onClick,
    modifier = modifier,
    enabled = enabled,
    leadingIcon = icon
)

@Composable
private fun PageToggle(
    label: String,
    checked: Boolean,
    onToggle: () -> Unit,
    @Suppress("UNUSED_PARAMETER") icon: ImageVector? = null,
    description: String? = null
) = SettingsToggleRow(title = label, subtitle = description, checked = checked, onToggle = onToggle)

/** A setting with a few choices: OK or Right steps forward, Left steps back. */
@Composable
internal fun <T> PageChoice(
    label: String,
    options: List<T>,
    selected: T,
    optionLabel: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    icon: ImageVector? = null,
    description: String? = null
) {
    val index = options.indexOf(selected).coerceAtLeast(0)
    fun step(by: Int) {
        if (options.isNotEmpty()) onSelect(options[(index + by + options.size) % options.size])
    }
    SettingsActionRow(
        title = label,
        subtitle = description,
        value = "‹  ${optionLabel(selected)}  ›",
        onClick = { step(1) },
        leadingIcon = icon,
        // The ‹ › around the value are the arrows; the row's own › would be a third.
        trailingIcon = NoArrow,
        modifier = Modifier.onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (event.key) {
                Key.DirectionLeft -> { step(-1); true }
                Key.DirectionRight -> { step(1); true }
                else -> false
            }
        }
    )
}

/** Draws nothing: takes the place of the settings row's trailing arrow. */
private val NoArrow = ImageVector.Builder("NoArrow", 1.dp, 1.dp, 1f, 1f).build()
