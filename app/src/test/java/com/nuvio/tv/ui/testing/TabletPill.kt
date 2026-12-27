package com.nuvio.tv.ui.testing

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.unit.dp
import com.nuvio.tv.livetv.mui.MuiChrome
import com.nuvio.tv.livetv.mui.NavChrome
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.mobile.MobileMode
import org.junit.Assert.assertEquals
import org.junit.rules.ExternalResource
import java.io.File

/** A tablet with its touchscreen ([byFinger]: used by touch, so nothing is highlighted; or, without [touch], a TV with Modern Sidebar on), and the menu's pill where the app draws it ([TabletPill.Page]). */
class TabletPill(private val byFinger: Boolean = false) : ExternalResource() {
    var pill = Rect.Zero
        private set

    /** Before the window opens: it asks once whether the device is being touched. */
    override fun before() { if (byFinger) InstrumentationRegistry.getInstrumentation().setInTouchMode(true) }

    override fun after() {
        MobileMode.touchscreen = null
        MobileMode.phoneDevice = false
        MuiChrome.reserveNavPill = false
        listOf(NavChrome.pillEndPx, NavChrome.pillBottomPx, NavChrome.pillCenterYPx).forEach { it.intValue = 0 }
    }

    fun touch() { MobileMode.touchscreen = true }

    /** [content] with the pill over it, at the size and place MainSidebarModern.kt gives it. */
    @Composable
    fun Page(content: @Composable () -> Unit) {
        MuiChrome.reserveNavPill = true
        content()
        Box(Modifier.offset(15.dp, 18.dp).size(44.dp).background(Color.Red.copy(alpha = .6f), CircleShape).onGloballyPositioned {
            pill = it.boundsInRoot()
            NavChrome.pillEndPx.intValue = pill.right.toInt()
            NavChrome.pillBottomPx.intValue = pill.bottom.toInt()
            NavChrome.pillCenterYPx.intValue = pill.center.y.toInt()
        })
    }

    /** No text and nothing to tap lies under the pill, and [top] is level with it when given. */
    fun assertClear(compose: ComposeTestRule, name: String, top: String? = null) {
        picture(compose, name)
        val shown = compose.onAllNodes(SemanticsMatcher("text or button") {
            it.config.contains(SemanticsProperties.Text) || it.config.contains(SemanticsActions.OnClick) || it.config.contains(SemanticsProperties.ContentDescription)
        }, useUnmergedTree = true).fetchSemanticsNodes()
        val page = compose.onAllNodes(isRoot()).fetchSemanticsNodes().first().size
        val under = shown.filter { it.boundsInRoot.overlaps(pill) && it.size != page }
        assertEquals("$name: under the menu's pill", emptyList<String>(), under.map { "${it.config} ${it.boundsInRoot}" })
        if (top != null) {
            val row = shown.first { node -> node.config.getOrElseNullable(SemanticsProperties.Text) { null }?.any { it.text == top } == true }
            assertEquals("$name: level with the pill", pill.center.y, row.boundsInRoot.center.y, 5f)
        }
    }

    /** Saved in the folder TABLET_SHOTS names, to look at. */
    fun picture(compose: ComposeTestRule, name: String) {
        val folder = System.getenv("TABLET_SHOTS") ?: return
        // A menu or dialog is a window of its own, drawn over the page.
        val views = compose.onAllNodes(isRoot()).fetchSemanticsNodes().map { (it.root as ViewRootForTest).view }
        compose.runOnUiThread {
            val bitmap = Bitmap.createBitmap(views.maxOf { it.width }, views.maxOf { it.height }, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            views.forEach { window ->
                val at = IntArray(2).also(window::getLocationOnScreen)
                canvas.save()
                canvas.translate(at[0].toFloat(), at[1].toFloat())
                window.draw(canvas)
                canvas.restore()
            }
            File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
        }
    }
}
