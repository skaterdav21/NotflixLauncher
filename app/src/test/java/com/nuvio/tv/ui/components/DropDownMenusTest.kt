package com.nuvio.tv.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import com.nuvio.tv.livetv.mui.MuiItem
import com.nuvio.tv.livetv.mui.MuiMenu
import com.nuvio.tv.livetv.mui.MuiScale
import com.nuvio.tv.livetv.mui.MuiSubTab
import com.nuvio.tv.livetv.mui.MuiTheme
import com.nuvio.tv.livetv.mui.MuiTopRound
import com.nuvio.tv.livetv.ondemand.MuiPlaylistButton
import com.nuvio.tv.mobile.MobileMode
import com.nuvio.tv.ui.screens.home.LayoutTestApp
import com.nuvio.tv.ui.screens.library.FilterOption
import com.nuvio.tv.ui.screens.library.LibrarySelectorsRow
import com.nuvio.tv.ui.screens.library.LibrarySortOption
import com.nuvio.tv.ui.screens.library.LibraryTypeTab
import com.nuvio.tv.ui.screens.library.LibraryWatchedFilter
import com.nuvio.tv.ui.testing.asTelevision
import com.nuvio.tv.ui.testing.assertNothingCutOff
import com.nuvio.tv.ui.testing.assertTapsFit
import com.nuvio.tv.ui.theme.NuvioTheme
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** Menus that drop down from the button that opened them: they stay on the screen, round the button, with every row in view. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = LayoutTestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DropDownMenusTest {
    @get:Rule val compose = createComposeRule()

    private val remote = object : InputModeManager {
        override val inputMode = InputMode.Keyboard
        override fun requestInputMode(inputMode: InputMode) = true
    }
    private val long = "A Rather Long Name for One of the Choices in a Menu, Longer Than Any of the Others Here"

    @After fun after() {
        MobileMode.touchscreen = null
        MobileMode.phoneDevice = false
    }

    private fun settle() {
        compose.mainClock.autoAdvance = false
        Snapshot.sendApplyNotifications() // A change made by the test itself, seen at once
        repeat(8) { compose.mainClock.advanceTimeBy(100); ShadowLooper.idleMainLooper() }
    }

    private fun show(content: @Composable () -> Unit) {
        asTelevision()
        compose.setContent { NuvioTheme { CompositionLocalProvider(LocalInputModeManager provides remote) {
            Box(Modifier.fillMaxSize().background(NuvioTheme.colors.Background)) { content() }
        } } }
        settle()
    }

    private fun press(text: String) {
        compose.onAllNodesWithText(text).onLast().performSemanticsAction(SemanticsActions.OnClick)
        settle()
    }

    @Composable
    private fun Sort(count: Int, named: Boolean = false) {
        var open by remember { mutableStateOf(false) }
        var picked by remember { mutableStateOf(1) }
        MenuButton({ open = true }) { place, press ->
            if (named) NuvioRoundButton(Icons.Default.SwapVert, "Open", press, place, named = true)
            else NuvioActionButton("Open", press, place, icon = Icons.Default.SwapVert)
        }
        if (open) NuvioChoiceMenu(
            "Sort", List(count) { NuvioChoice(it, if (it == 2) long else "Choice $it", if (it == 0) "A short line under it" else null) },
            picked, onPick = { picked = it; open = false }, onDismiss = { open = false },
        )
    }

    private fun check(at: Alignment, count: Int, name: String) {
        show { Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = at) { Sort(count) } }
        press("Open")
        compose.onNodeWithText("Choice 1").assertIsFocused()
        compose.picture(name)
        compose.assertNothingCutOff { settle() }
    }

    @Test fun `from the top left`() = check(Alignment.TopStart, 4, "top left")
    @Test fun `from the top right`() = check(Alignment.TopEnd, 4, "top right")
    @Test fun `from the middle`() = check(Alignment.Center, 4, "middle")
    @Test fun `from the bottom left`() = check(Alignment.BottomStart, 4, "bottom left")
    @Test fun `from the bottom right`() = check(Alignment.BottomEnd, 12, "bottom right")
    @Test fun `a long list from the top right`() = check(Alignment.TopEnd, 60, "long list")

    @Test
    @Config(qualifiers = "w360dp-h740dp-port-xhdpi")
    fun `by touch on a phone, and a tap on the button or beside the menu closes it`() {
        MobileMode.touchscreen = true
        MobileMode.phoneDevice = true
        show { Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.TopEnd) { Sort(4) } }
        listOf<(Size) -> Offset>({ Offset(it.width - 80f, 70f) }, { Offset(60f, it.height - 60f) }).forEach { spot ->
            press("Open")
            compose.picture("phone")
            compose.assertTapsFit()
            compose.onAllNodes(isRoot()).onLast().performTouchInput { click(spot(Size(width.toFloat(), height.toFloat()))) }
            settle()
            assertEquals("closed", 0, compose.onAllNodesWithText("Choice 1").fetchSemanticsNodes().size)
        }
    }

    @Test fun `it goes where there is room and never off the screen`() {
        val size = 20
        for (x in 0..1880 step 94) for (y in 0..1040 step 52) for (wide in listOf(40, 200, 620)) {
            val button = Rect(x.toFloat(), y.toFloat(), (x + wide).coerceAtMost(1920).toFloat(), y + 40f)
            val place = DropDownPlace(button, 1920, 1080, size)
            val width = maxOf(560, wide + size * 2)
            for (tall in listOf(120, place.tallest)) {
                val left = place.left(width)
                val top = place.top(tall)
                assertTrue("$button", left >= 0 && left + width <= 1920 && top >= 0 && top + tall <= 1080)
                assertTrue("$button round it", left <= button.left && left + width >= button.right && top <= button.top && top + tall >= button.bottom)
            }
            assertTrue("$button has room", place.tallest >= 400)
        }
    }

    /** The redesigned pages draw at their own scale; their menus open from tabs, pills, round and playlist buttons. */
    private fun redesigned(at: Alignment, name: String, button: @Composable (Modifier, FocusRequester, () -> Unit) -> Unit) {
        val focus = FocusRequester()
        show { MuiTheme { MuiScale { Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = at) {
            var open by remember { mutableStateOf(false) }
            MenuButton({ open = true }) { place, press -> button(place, focus, press) }
            if (open) MuiMenu(title = "Menu", items = listOf(MuiItem("First") {}, MuiItem(long, selected = true) {}, MuiItem("Third") {}), focusIndex = 1, onClose = { open = false })
        } } } }
        compose.runOnUiThread { focus.requestFocus() }
        settle()
        compose.onNode(isFocused()).performSemanticsAction(SemanticsActions.OnClick)
        settle()
        compose.picture(name)
        compose.onNode(isFocused() and hasText(long)).assertIsDisplayed()
        compose.assertNothingCutOff { settle() }
    }

    @Test fun `from a redesigned page's tab`() = redesigned(Alignment.TopStart, "mui tab") { place, focus, press -> MuiSubTab("All Sports ▾", false, place, focus, onClick = press) }
    @Test fun `from a redesigned page's round button`() = redesigned(Alignment.TopEnd, "mui round") { place, focus, press ->
        MuiTopRound(Icons.Default.SwapVert, "Guide Tools", modifier = place, requester = focus, onClick = press)
    }
    @Test fun `from a redesigned page's playlist button`() = redesigned(Alignment.TopCenter, "mui playlist") { place, focus, press ->
        MuiPlaylistButton("All Playlists", place.focusRequester(focus), press)
    }

    @Test fun `Library's boxes`() {
        show {
            var open by remember { mutableStateOf<String?>(null) }
            Box(Modifier.padding(horizontal = 48.dp, vertical = 90.dp)) {
                LibrarySelectorsRow(
                    listTabs = emptyList(), typeTabs = listOf(LibraryTypeTab.All), sortOptions = LibrarySortOption.entries,
                    genres = List(24) { FilterOption("Genre $it", "Genre $it", it) }, years = List(50) { FilterOption("y$it", "${2026 - it}", it) },
                    selectedListKey = null, selectedTypeTab = LibraryTypeTab.All, selectedSortOption = LibrarySortOption.ADDED_DESC,
                    selectedGenre = "Genre 12", selectedYear = null, selectedWatchedFilter = LibraryWatchedFilter.entries.first(),
                    primaryFocusRequester = remember { FocusRequester() }, upFocusRequester = remember { FocusRequester() },
                    expandedPicker = open, onExpandedChange = { key, on -> open = key.takeIf { on } },
                    onSelectList = {}, onSelectType = {}, onSelectSort = {}, onSelectGenre = {}, onSelectYear = {}, onSelectWatchedFilter = {},
                )
            }
        }
        press("Genre 12")
        compose.onNodeWithText("Genre 12 (12)").assertIsFocused()
        compose.onNodeWithText("Genre 12 (12)").assertIsDisplayed()
        compose.picture("library genre")
        compose.assertNothingCutOff { settle() }
    }
}

/** Every window on the screen in one picture, saved in the folder MENU_SHOTS names, to look at. */
internal fun ComposeTestRule.picture(name: String) {
    val folder = System.getenv("MENU_SHOTS") ?: return
    val views = onAllNodes(isRoot()).fetchSemanticsNodes().map { (it.root as ViewRootForTest).view }
    runOnUiThread {
        val bitmap = Bitmap.createBitmap(views.first().width, views.first().height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        views.forEachIndexed { i, view ->
            if (i > 0) canvas.drawColor(0x99000000.toInt()) // The dim Android puts behind a dialog
            view.draw(canvas)
        }
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }
}
