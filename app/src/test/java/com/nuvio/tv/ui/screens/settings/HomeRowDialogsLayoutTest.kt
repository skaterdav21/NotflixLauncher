package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.nuvio.tv.domain.model.HomeLayout
import com.nuvio.tv.livetv.home.AddHomeRowDialog
import com.nuvio.tv.livetv.home.HomeLiveRow
import com.nuvio.tv.livetv.home.HomeRowOptionsDialog
import com.nuvio.tv.livetv.home.HomeRowsSetupViewModel
import com.nuvio.tv.livetv.home.MusicHomeFeed
import com.nuvio.tv.livetv.home.MusicRowChoice
import com.nuvio.tv.livetv.home.MusicRowChoices
import com.nuvio.tv.livetv.home.MusicRowSection
import com.nuvio.tv.livetv.home.musicRowChoices
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.addon.CatalogOrderItem
import com.nuvio.tv.ui.screens.addon.CatalogOrderScreen
import com.nuvio.tv.ui.screens.addon.CatalogOrderUiState
import com.nuvio.tv.ui.screens.addon.CatalogOrderViewModel
import com.nuvio.tv.ui.testing.asTelevision
import com.nuvio.tv.ui.testing.assertNothingCutOff
import com.nuvio.tv.ui.theme.NuvioTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** Reorder Home Catalogs and the pop-ups it opens: every row is in full view when highlighted. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeRowDialogsLayoutTest {
    @get:Rule val compose = createComposeRule()

    private val remote = object : InputModeManager {
        override val inputMode = InputMode.Keyboard
        override fun requestInputMode(inputMode: InputMode) = true
    }
    private val music = HomeLiveRow.music(MusicHomeFeed.LIKED)
    private val rows = mockk<HomeRowsSetupViewModel>(relaxed = true) {
        every { playlistNames } returns MutableStateFlow(true)
        every { liveSettings } returns MutableStateFlow(LiveTvSettings(homeRowTitle = "A Live TV Row With A Rather Long Name"))
        every { liveRowShown } returns MutableStateFlow(true)
        every { customGroups } returns MutableStateFlow(emptyList())
        every { this@mockk.rows } returns MutableStateFlow(listOf(music))
        every { names } returns MutableStateFlow(mapOf(music.id to "Every Song I Have Ever Liked On This Television"))
        every { emptyRowIds } returns MutableStateFlow(setOf(music.id))
        every { groups } returns MutableStateFlow(emptyList())
        every { favoritesCount } returns MutableStateFlow(1234)
        every { sportsChoices } returns MutableStateFlow(emptyList())
        every { vodGroups } returns MutableStateFlow(emptyList())
    }

    private fun check(content: @Composable () -> Unit) {
        asTelevision()
        compose.setContent { NuvioTheme { CompositionLocalProvider(LocalInputModeManager provides remote, content = content) } }
        settle()
        compose.assertNothingCutOff { settle() }
    }

    private fun settle() {
        compose.mainClock.autoAdvance = false
        repeat(8) { compose.mainClock.advanceTimeBy(100); ShadowLooper.idleMainLooper() }
    }

    @Test
    fun `what the row names say`() {
        val layout = mockk<LayoutSettingsViewModel>(relaxed = true) {
            every { uiState } returns MutableStateFlow(LayoutSettingsUiState(selectedLayout = HomeLayout.CLASSIC))
        }
        check { RowNamesDialog(rows, {}, layout) }
    }

    @Test fun `the Live TV row`() = check { LiveTvHomeRowDialog(rows) {} }

    @Test fun `adding a row`() = check { AddHomeRowDialog(rows) {} }

    @Test fun `a music row's options`() = check { HomeRowOptionsDialog(music, rows) {} }

    @Test
    fun `picking a playlist or a radio collection`() = check {
        NuvioDialog(onDismiss = {}, title = "Playlists", width = 680.dp) {
            LazyColumn(Modifier.height(430.dp)) {
                musicRowChoices(
                    MusicRowChoices(MusicRowSection.entries.flatMap { section -> (1..4).map { MusicRowChoice("$section$it", "A Playlist With A Name That Goes On And On $it", 1200, section) } }),
                    FocusRequester(), { _, _ -> }, {}
                )
            }
        }
    }

    @Test
    fun `the page itself`() {
        val order = mockk<CatalogOrderViewModel>(relaxed = true) {
            every { uiState } returns MutableStateFlow(CatalogOrderUiState(isLoading = false, items = (0..5).map {
                CatalogOrderItem(
                    key = "$it", disableKey = "$it", catalogName = "A Catalog With Quite A Long Name $it", addonName = "Some Add-on", typeLabel = "Movie",
                    isDisabled = it == 2, canMoveUp = it > 0, canMoveDown = it < 5, canMove = true, liveRow = music.takeIf { _ -> it == 0 }
                )
            }))
        }
        val store = ViewModelStore().apply { put("androidx.lifecycle.ViewModelProvider.DefaultKey:" + HomeRowsSetupViewModel::class.java.canonicalName, rows) }
        val owner = object : ViewModelStoreOwner { override val viewModelStore = store }
        check { CompositionLocalProvider(LocalViewModelStoreOwner provides owner) { CatalogOrderScreen(order, onBackPress = {}, onNavigateToCollections = {}) } }
    }
}
