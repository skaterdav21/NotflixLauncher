package com.nuvio.tv.ui.screens.home

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.nuvio.tv.MainActivity
import com.nuvio.tv.core.launcher.GearPanelTarget
import com.nuvio.tv.core.launcher.LauncherHomeRequest
import com.nuvio.tv.core.launcher.setLauncherContent
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.data.local.AmbientModeDataStore
import com.nuvio.tv.data.local.ThemeDataStore
import com.nuvio.tv.data.repository.MemberAccessRepository
import com.nuvio.tv.domain.model.AppFont
import com.nuvio.tv.domain.model.AppTheme
import com.nuvio.tv.domain.model.CustomThemeColors
import com.nuvio.tv.domain.model.resolveAppTheme
import com.nuvio.tv.domain.model.resolveCustomThemeColors
import com.nuvio.tv.launcher.LauncherMenuActions
import com.nuvio.tv.ui.screens.ambient.AmbientIdleController
import com.nuvio.tv.ui.screens.ambient.LocalAmbientIdleController
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * The gear panel over another app: a see-through screen of its own, in its own task, so the app stays visible behind
 * it and is back in front once the panel closes. Tiles that belong to Nuvio bring Nuvio to the front.
 */
@AndroidEntryPoint
class GearPanelActivity : ComponentActivity() {
    @Inject lateinit var themeDataStore: ThemeDataStore
    @Inject lateinit var memberAccessRepository: MemberAccessRepository
    @Inject lateinit var ambientModeDataStore: AmbientModeDataStore

    private var showing by mutableStateOf(true)
    private var openedPage = false
    private var closing: Job? = null

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(newBase.withAppLocale())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Nuvio's own screen, which does this too, may not have been opened yet since the TV started.
        LauncherMenuActions.attach(this)
        val themeFlow = combine(
            themeDataStore.themeSelection,
            memberAccessRepository.access,
            themeDataStore.selectedFont,
            themeDataStore.amoledMode,
            themeDataStore.amoledSurfacesMode
        ) { selection, access, font, amoled, amoledSurfaces ->
            PanelTheme(
                resolveAppTheme(selection.theme, access.entitlements),
                resolveCustomThemeColors(selection.customColors, access.tier),
                font, amoled, amoledSurfaces
            )
        }
        setLauncherContent(this) {
            val theme = remember { themeFlow }.collectAsState(initial = null).value ?: return@setLauncherContent
            // The Screensaver tile: Nuvio's screensaver shows inside Nuvio.
            val ambient = remember { AmbientIdleController() }
            val screensaver by remember { ambientModeDataStore.settings }.collectAsState(initial = null)
            ambient.enabled = screensaver?.enabled == true
            val screensaverAsked by ambient.isShowing.collectAsState()
            LaunchedEffect(screensaverAsked) { if (screensaverAsked) openNuvio(GearPanelTarget.SCREENSAVER) }
            NuvioTheme(
                appTheme = theme.theme,
                customThemeColors = theme.customColors,
                appFont = theme.font,
                amoledMode = theme.amoled,
                amoledSurfacesMode = theme.amoledSurfaces
            ) {
                CompositionLocalProvider(LocalAmbientIdleController provides ambient) {
                    if (showing) HomeSettingsDrawer(
                        onDismiss = ::close,
                        onOpenNuvioSettings = { openNuvio(GearPanelTarget.SETTINGS) },
                        onOpenLibrary = { openNuvio(GearPanelTarget.LIBRARY) },
                        onOpenWatchParty = { openNuvio(GearPanelTarget.WATCH_PARTY) }
                    )
                }
            }
        }
    }

    /** Asked for again while still up (or while [close] waits): show it. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        closing?.cancel()
        openedPage = false
        showing = true
    }

    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        super.startActivityForResult(intent, requestCode, options)
        openedPage = true
    }

    /**
     * Back to the app underneath. A tile that opened one of the TV's settings pages first watches from here whether
     * the page stays open (see startFirstThatStays), so then the empty screen lingers behind that page for a moment.
     */
    private fun close() {
        showing = false
        if (!openedPage) return finish()
        closing?.cancel()
        closing = lifecycleScope.launch {
            delay(PAGE_CHECK_MS)
            finish()
        }
    }

    /** Something else came to the front (Home, another app): the panel doesn't come back with the app under it. */
    override fun onStop() {
        super.onStop()
        if (!openedPage && !isChangingConfigurations) finish()
    }

    private fun openNuvio(target: GearPanelTarget) {
        applicationContext.startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(LauncherHomeRequest.EXTRA_GEAR_PANEL_TARGET, target.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        finish()
    }

    private class PanelTheme(
        val theme: AppTheme,
        val customColors: CustomThemeColors,
        val font: AppFont,
        val amoled: Boolean,
        val amoledSurfaces: Boolean
    )

    companion object {
        /** Longer than startFirstThatStays needs to see a page open (1 s) and stay (1 s). */
        private const val PAGE_CHECK_MS = 2_500L

        /** Opens the panel over whatever app is in front. True when Android took the request. */
        fun open(context: Context): Boolean = runCatching {
            context.startActivity(
                Intent(context, GearPanelActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            )
        }.onFailure { Log.e("GearPanelActivity", "Failed to open the gear panel", it) }.isSuccess
    }
}
