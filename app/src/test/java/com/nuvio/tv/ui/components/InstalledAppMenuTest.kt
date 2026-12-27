package com.nuvio.tv.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.nuvio.tv.core.apps.InstalledApp
import com.nuvio.tv.core.apps.InstalledAppsViewModel
import com.nuvio.tv.livetv.home.LiveTvHomeActions
import com.nuvio.tv.livetv.home.LocalLiveTvHomeActions
import com.nuvio.tv.ui.screens.apps.AppsScreen
import com.nuvio.tv.ui.screens.home.HomeSettingsDrawer
import com.nuvio.tv.ui.screens.home.LayoutTestApp
import com.nuvio.tv.ui.testing.asTelevision
import com.nuvio.tv.ui.testing.assertNothingCutOff
import com.nuvio.tv.ui.theme.NuvioTheme
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

/** Holding an app: the menu has only what does something where the app was held. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = LayoutTestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InstalledAppMenuTest {
    @get:Rule val compose = createComposeRule()

    private val names = listOf("Adobe Acrobat", "Airbnb", "Authenticator", "Calculator", "AR Zone", "Samsung Internet Browser", "Kommunikationsprogramme", "計算機と時計とカレンダー")
    private var hiddenElsewhere = false
    private val model by lazy {
        val apps = MutableStateFlow(names.mapIndexed { i, name -> InstalledApp("app$i", name, false, hidden = hiddenElsewhere, hiddenOnPage = hiddenElsewhere) })
        val icon = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        mockk<InstalledAppsViewModel>(relaxed = true) {
            every { this@mockk.apps } returns apps
            every { pageApps } returns apps
            every { homeApps } returns apps
            coEvery { image(any(), any()) } returns icon
        }
    }

    private fun settle() = repeat(12) { compose.mainClock.advanceTimeBy(100); ShadowLooper.idleMainLooper() }

    private fun show(content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent { NuvioTheme { content() } }
        settle()
    }

    private val top get() = compose.onAllNodes(isRoot()).fetchSemanticsNodes().last().root as RootForTest

    private fun picture(name: String) {
        val folder = System.getenv("TABLET_SHOTS") ?: return
        val view = (top as ViewRootForTest).view
        compose.runOnUiThread {
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
        }
    }

    /** Holds [app] and returns the menu's rows, from the top. */
    private fun held(shot: String, app: String = "Adobe Acrobat", fits: Boolean = true): List<String> {
        val holdable = SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick)
        val tile = compose.onAllNodes(holdable and (hasText(app) or hasAnyDescendant(hasText(app) or androidx.compose.ui.test.hasContentDescription(app))) , useUnmergedTree = true)
        tile[0].performSemanticsAction(SemanticsActions.OnLongClick)
        settle()
        picture(shot)
        compose.assertNothingCutOff { settle() }
        val menu = top
        val scroll = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).fetchSemanticsNodes().last { it.root === menu }
        if (fits) assertEquals("the menu fits without scrolling", 0f, scroll.config[SemanticsProperties.VerticalScrollAxisRange].maxValue(), 0f)
        return compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes()
            .filter { it.root === menu }.sortedBy { it.positionInRoot.y }.map { it.config[SemanticsProperties.Text].joinToString("") }.drop(1)
    }

    private fun gear() = show { HomeSettingsDrawer({}, {}, startInApps = true, appsViewModel = model, partyViewModel = mockk(relaxed = true) { every { party.available } returns MutableStateFlow(false) }) }

    private fun home() = show {
        CompositionLocalProvider(LocalLiveTvHomeActions provides LiveTvHomeActions(onHome = true)) {
            Column(Modifier.fillMaxSize().padding(top = 40.dp)) { InstalledAppsHomeRow(48.dp, viewModel = model) }
        }
    }

    private val home = listOf("Move", "Hide from Home", "Pin to Sidebar", "Rename", "Change Icon", "Change Background", "App Details (Uninstall)")
    private val page = listOf("Move", "Hide from Apps Page", "Pin to Sidebar", "Rename", "Change Icon", "App Details (Uninstall)")
    private val gear = listOf("Move", "Hide from Quick Settings", "Pin to Sidebar", "Pin to Quick Settings", "Rename", "Change Icon", "App Details (Uninstall)")

    @Test fun `on Home`() { asTelevision(); home(); assertEquals(home, held("menu-home")) }

    @Test fun `on the Apps page`() { asTelevision(); show { AppsScreen(model) }; assertEquals(page, held("menu-page")) }

    @Test fun `in Quick Settings`() { asTelevision(); gear(); assertEquals(gear, held("menu-gear")) }

    @Test
    fun `an app hidden elsewhere can be brought back from Quick Settings`() {
        hiddenElsewhere = true
        asTelevision()
        gear()
        assertEquals(gear.take(1) + "Show on Home" + "Show on Apps Page" + gear.drop(1), held("menu-gear-hidden", fits = false))
    }

    @Test @Config(qualifiers = "w1280dp-h800dp-land-mdpi") fun `on a tablet in Quick Settings`() { gear(); assertEquals(gear, held("menu-gear-tablet")) }

    @Test @Config(qualifiers = "w1280dp-h800dp-land-mdpi") fun `on a tablet on Home`() { home(); assertEquals(home, held("menu-home-tablet")) }

    @Test
    fun `no name in Quick Settings breaks inside a word`() {
        asTelevision()
        gear()
        picture("gear-apps")
        listOf("Authenticator", "Calculator", "Kommunikationsprogramme", "Samsung Internet Browser").forEach { name ->
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onAllNodes(hasText(name), useUnmergedTree = true).fetchSemanticsNodes().first { it.config.getOrNull(SemanticsActions.GetTextLayoutResult) != null }
                .config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
            val text = layouts.first()
            val lines = (0 until text.lineCount).map { name.substring(text.getLineStart(it), text.getLineEnd(it)).trim() }
            assertTrue("$lines", lines.size == 1 || lines.all { line -> line.split(" ").all { it in name.split(" ") } })
        }
    }
}
