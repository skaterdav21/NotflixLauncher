package com.nuvio.tv.ui.screens.settings

import android.app.Application
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.mediaextras.LocalMediaAccess
import com.nuvio.tv.mediaextras.MediaAccess
import com.nuvio.tv.mediaextras.MusicSession
import com.nuvio.tv.ui.components.NuvioScrollDefaults
import com.nuvio.tv.core.torrent.TorrentCacheState
import com.nuvio.tv.core.torrent.TorrentSettingsData
import com.nuvio.tv.core.torrent.TorrentState
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.domain.model.AppSkin
import com.nuvio.tv.domain.model.AppTheme
import com.nuvio.tv.domain.model.ExperienceMode
import com.nuvio.tv.domain.model.SettingsUiStyle
import com.nuvio.tv.launcher.AppIconSettingsState
import com.nuvio.tv.livetv.ondemand.VodDownloadFolder
import com.nuvio.tv.livetv.ondemand.VodDownloads
import com.nuvio.tv.livetv.ondemand.VodDownloadsEntryPoint
import com.nuvio.tv.livetv.startup.LiveTvStartupEntryPoint
import com.nuvio.tv.ui.screens.party.PartyViewModel
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.internal.GeneratedComponent
import dagger.hilt.internal.GeneratedComponentManager
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf

/** Stands in for the app where a settings row reaches past its view model for the profile and its downloads. */
class SettingsTestApp : Application(), GeneratedComponentManager<Any> {
    private val profiles = mockk<ProfileManager>(relaxed = true) {
        every { activeProfileId } returns MutableStateFlow(1)
        every { activeProfileReady } returns MutableStateFlow(true)
    }
    private val downloads = mockk<VodDownloads>(relaxed = true) {
        every { folder(any()) } returns MutableStateFlow(VodDownloadFolder("usb", "USB Drive/Nuvio Downloads"))
        every { videoFolder(any()) } returns MutableStateFlow(null)
        every { songFolder(any()) } returns MutableStateFlow(null)
    }
    private val component = mockk<GeneratedComponent>(
        moreInterfaces = arrayOf(LiveTvStartupEntryPoint::class, VodDownloadsEntryPoint::class)
    ) {
        every { (this@mockk as LiveTvStartupEntryPoint).profileManager() } returns profiles
        every { (this@mockk as VodDownloadsEntryPoint).vodDownloads() } returns downloads
    }

    override fun generatedComponent(): Any = component
}

/** The whole Settings screen, with its rail and pages, on made-up view models. */
internal class SettingsScreenHarness(
    private val style: SettingsUiStyle = SettingsUiStyle.ZEN,
    private val skin: AppSkin = AppSkin.CLASSIC,
    mode: ExperienceMode = ExperienceMode.ADVANCED,
) {
    private val store = ViewModelStore()
    private val owner = object : ViewModelStoreOwner {
        override val viewModelStore = store
    }

    private inline fun <reified T : ViewModel> put(model: T) =
        store.put("androidx.lifecycle.ViewModelProvider.DefaultKey:" + T::class.java.canonicalName, model)

    init {
        put(mockk<ProfileSettingsViewModel>(relaxed = true) {
            every { isPrimaryProfileActive } returns MutableStateFlow(true)
            every { isAddonManagementReadOnly } returns MutableStateFlow(false)
        })
        put(mockk<ExperienceModeSettingsViewModel>(relaxed = true) { every { this@mockk.mode } returns flowOf(mode) })
        put(mockk<PartyViewModel>(relaxed = true) { every { party.available } returns MutableStateFlow(false) })
        put(mockk<ThemeSettingsViewModel>(relaxed = true) {
            every { uiState } returns MutableStateFlow(
                ThemeSettingsUiState(themesLoaded = true, selectedTheme = AppTheme.OCEAN, settingsUiStyle = style, settingsSkin = skin, launcherSkin = skin)
            )
            every { appIconState } returns MutableStateFlow(AppIconSettingsState())
            every { consumeStyleFocusRestore() } returns false
        })
        put(mockk<AmbientModeSettingsViewModel>(relaxed = true) { every { uiState } returns MutableStateFlow(AmbientModeSettingsUiState()) })
        put(mockk<PlaybackSettingsViewModel>(relaxed = true) {
            every { playerSettings } returns flowOf(PlayerSettings())
            every { transparentLetterbox } returns flowOf(false)
            every { zeroDoviLevel5 } returns flowOf(false)
            every { releaseDecoderOnBackground } returns flowOf(false)
            every { torrentSettingsFlow } returns flowOf(TorrentSettingsData())
            every { torrentCacheState } returns MutableStateFlow(TorrentCacheState())
            every { torrentState } returns MutableStateFlow(TorrentState.Idle)
            every { installedAddonNames } returns flowOf(emptyList())
            every { enabledPluginNames } returns flowOf(emptyList())
        })
        put(mockk<TraktViewModel>(relaxed = true) { every { uiState } returns MutableStateFlow(TraktUiState()) })
        put(mockk<SimklSettingsViewModel>(relaxed = true) { every { uiState } returns MutableStateFlow(SimklSettingsUiState()) })
        put(mockk<MdbListTrackerViewModel>(relaxed = true) {
            every { uiState } returns MutableStateFlow(MdbListTrackerUiState())
            every { libraryLists } returns MutableStateFlow(MdbListLibraryListsUiState())
        })
        put(mockk<TrackingSettingsViewModel>(relaxed = true) {
            every { uiState } returns MutableStateFlow(TrackingSettingsUiState())
            every { rewatchUpgradeRequested } returns MutableStateFlow(false)
        })
    }

    @OptIn(ExperimentalFoundationApi::class) // LocalBringIntoViewSpec
    @Composable
    fun Content() {
        val context = LocalContext.current
        val access = remember { MediaAccess(1, MusicSession(context, 1), openVideos = {}) }
        NuvioTheme(appTheme = AppTheme.OCEAN, settingsUiStyle = style, launcherSkin = skin) {
            CompositionLocalProvider(
                LocalViewModelStoreOwner provides owner,
                LocalBringIntoViewSpec provides NuvioScrollDefaults.smoothScrollSpec, // As MainActivity does
                LocalMediaAccess provides access,
            ) { SettingsScreen(showBuiltInHeader = true) }
        }
    }
}
