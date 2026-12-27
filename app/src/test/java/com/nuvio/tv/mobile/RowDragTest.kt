package com.nuvio.tv.mobile

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.livetv.home.HomeRowsSetupViewModel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.ui.screens.addon.CatalogOrderItem
import com.nuvio.tv.ui.screens.addon.CatalogOrderScreen
import com.nuvio.tv.ui.screens.addon.CatalogOrderUiState
import com.nuvio.tv.ui.screens.addon.CatalogOrderViewModel
import com.nuvio.tv.ui.screens.home.LayoutTestApp
import com.nuvio.tv.ui.screens.settings.BackupOrderDialog
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.livetv.model.BackupOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

/** Reordering rows on a tablet by the lines at their end. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-mdpi", application = LayoutTestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RowDragTest {
    @get:Rule(order = 0)
    val touchMode = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
                MobileMode.touchscreen = true
                try { base.evaluate() } finally { MobileMode.touchscreen = null; MobileMode.phoneDevice = false }
            }
        }
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val state = MutableStateFlow(CatalogOrderUiState(isLoading = false, items = (0..13).map {
        CatalogOrderItem(
            key = "$it", disableKey = "$it", catalogName = "Row $it", addonName = "Add-on", typeLabel = "Movie",
            isDisabled = false, canMoveUp = it > 0, canMoveDown = it < 13, canMove = true
        )
    }))
    private var drops = 0
    private val order = mockk<CatalogOrderViewModel>(relaxed = true) {
        every { uiState } returns state
        every { enterMoveMode(any()) } answers { state.update { it.copy(movingKey = firstArg()) } }
        every { moveDuringDrag(any(), any()) } answers {
            val items = state.value.items.toMutableList()
            val from = items.indexOfFirst { it.key == firstArg<String>() }
            val to = from + secondArg<Int>()
            if (to !in items.indices) null else {
                items.add(to, items.removeAt(from))
                state.update { it.copy(items = items) }
                to
            }
        }
        every { confirmMove() } answers { drops++; state.update { it.copy(movingKey = null) } }
    }
    private val keys get() = state.value.items.map { it.key.toInt() }

    private fun settle(times: Int = 10) {
        compose.mainClock.autoAdvance = false
        repeat(times) { compose.mainClock.advanceTimeBy(50); ShadowLooper.idleMainLooper() }
    }

    private fun show(content: @Composable () -> Unit) {
        compose.setContent { NuvioTheme { Box(Modifier.fillMaxSize()) { content() } } }
        settle(20)
    }

    private fun page() {
        val rows = mockk<HomeRowsSetupViewModel>(relaxed = true) {
            every { this@mockk.rows } returns MutableStateFlow(emptyList())
            every { emptyRowIds } returns MutableStateFlow(emptySet())
            every { liveRowShown } returns MutableStateFlow(true)
            every { liveSettings } returns MutableStateFlow(LiveTvSettings())
        }
        val store = ViewModelStore().apply { put("androidx.lifecycle.ViewModelProvider.DefaultKey:" + HomeRowsSetupViewModel::class.java.canonicalName, rows) }
        val owner = object : ViewModelStoreOwner { override val viewModelStore = store }
        show { CompositionLocalProvider(LocalViewModelStoreOwner provides owner) { CatalogOrderScreen(order, onBackPress = {}, onNavigateToCollections = {}) } }
        // Past the header, so the rows fill the page.
        finger { down(Offset(300f, 700f)); repeat(10) { moveBy(Offset(0f, -50f)) }; repeat(3) { advanceEventTime(100); move() }; up() }
        settle()
    }

    private fun finger(block: androidx.compose.ui.test.TouchInjectionScope.() -> Unit) { compose.onAllNodes(isRoot()).onLast().performTouchInput(block); settle(2) }

    private fun rowTop(row: Int) = compose.onAllNodes(hasText("Row $row", substring = true), useUnmergedTree = true).fetchSemanticsNodes()
        .first { node -> node.config.getOrNull(SemanticsProperties.Text)!!.any { it.text.substringBefore(" -") == "Row $row" } }.boundsInRoot.top

    /** The handle on [row]'s line. */
    private fun handle(row: Int): Offset = compose.onAllNodes(hasContentDescription("Reorder"), useUnmergedTree = true).fetchSemanticsNodes()
        .map { it.boundsInRoot.center }.minBy { kotlin.math.abs(it.y - rowTop(row) - 20f) }

    private fun shownRow() = (0..13).first { row -> runCatching { rowTop(row) in 120f..400f }.getOrDefault(false) }

    private fun picture(name: String) {
        val folder = System.getenv("TABLET_SHOTS") ?: return
        val view = (compose.onAllNodes(isRoot()).fetchSemanticsNodes().last().root as ViewRootForTest).view
        compose.runOnUiThread {
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
        }
    }

    @Test
    fun `a row follows the finger from its handle and stays where it is dropped`() {
        page()
        val row = shownRow()
        val stride = rowTop(row + 1) - rowTop(row)
        val before = rowTop(row)
        finger { down(handle(row)) }
        repeat(20) { finger { moveBy(Offset(0f, stride * 2 / 20)) } }
        settle(8)
        assertEquals("under the finger", before + stride * 2, rowTop(row), 3f)
        assertEquals("the next two made way", (0..13).toMutableList().apply { add(row + 2, removeAt(row)) }, keys)
        repeat(3) { finger { moveBy(Offset(0f, 8f)) } } // Between two places
        picture("drag-carried")
        // A still finger doesn't make it jump to and fro.
        val now = keys
        repeat(6) { i -> finger { moveBy(Offset(0f, if (i % 2 == 0) 3f else -3f)) } }
        assertEquals(now, keys)
        repeat(20) { finger { moveBy(Offset(0f, -stride / 20)) } }
        finger { up() }
        settle()
        picture("drag-dropped")
        assertEquals((0..13).toMutableList().apply { add(row + 1, removeAt(row)) }, keys)
        assertEquals("dropped once, and not picked up again", 1 to null, drops to state.value.movingKey)
        assertEquals("in its place", before + stride, rowTop(row), 3f)
    }

    @Test
    fun `held at the bottom edge it carries on down the list, and the first row stops at the top`() {
        page()
        val row = shownRow()
        val from = handle(row)
        finger { down(from) }
        repeat(20) { finger { moveBy(Offset(0f, (795f - from.y) / 20)) } }
        settle(80)
        assertEquals("the end of the list", row, keys.last())
        picture("drag-edge")
        repeat(20) { finger { moveBy(Offset(0f, -39f)) } }
        settle(120)
        assertEquals("the top of the list", row, keys.first())
        finger { up() }
        settle()
        assertEquals(1, drops)
    }

    @Test
    fun `anywhere but on the handle a finger scrolls the list`() {
        page()
        val row = shownRow()
        val top = rowTop(row)
        finger { down(Offset(300f, 600f)); repeat(10) { moveBy(Offset(0f, -12f)) }; repeat(3) { advanceEventTime(100); move() }; up() }
        settle()
        assertTrue("scrolled", rowTop(row) < top - 60f)
        assertEquals((0..13).toList(), keys)
        assertEquals(null, state.value.movingKey)
    }

    @Test
    fun `Channel Order drags by its handle too`() {
        var settings by mutableStateOf(LiveTvSettings())
        show { BackupOrderDialog(settings, emptyList(), { emptyList() }, { emptyList() }, { settings = it(settings) }, {}) }
        val first = BackupOrder.qualities(settings)
        picture("drag-channel-order")
        // The handles carry no name: each is at the end of its row, before the arrows.
        val rowNode = compose.onAllNodes(hasText("4K · UHD"), useUnmergedTree = true).fetchSemanticsNodes().first()
        val arrows = compose.onAllNodes(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.OnClick)).fetchSemanticsNodes()
            .map { it.boundsInRoot }.filter { rowNode.boundsInRoot.center.y in it.top..it.bottom }.sortedBy { it.left }
        val line = arrows.first()
        finger { down(Offset(line.right - 24f, line.center.y)) }
        repeat(12) { finger { moveBy(Offset(0f, line.height / 10)) } }
        finger { up() }
        settle()
        assertNotEquals(first, BackupOrder.qualities(settings))
    }
}
