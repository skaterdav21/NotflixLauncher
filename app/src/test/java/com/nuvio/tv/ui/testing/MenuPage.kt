package com.nuvio.tv.ui.testing

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasRequestFocusAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import com.nuvio.tv.ui.components.picture
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertTrue
import org.robolectric.shadows.ShadowLooper

/** A page with a menu that drops down from one of its buttons, looked at with every row of the menu highlighted in turn. */
class MenuPage(private val compose: ComposeContentTestRule) {
    private val remote = object : InputModeManager {
        override val inputMode = InputMode.Keyboard
        override fun requestInputMode(inputMode: InputMode) = true
    }

    fun settle() {
        compose.mainClock.autoAdvance = false
        Snapshot.sendApplyNotifications()
        repeat(8) { compose.mainClock.advanceTimeBy(100); ShadowLooper.idleMainLooper() }
    }

    fun show(content: @Composable () -> Unit) {
        asTelevision()
        compose.setContent { NuvioTheme { CompositionLocalProvider(LocalInputModeManager provides remote) {
            Box(Modifier.fillMaxSize().background(NuvioTheme.colors.Background)) { content() }
        } } }
        repeat(3) { settle() }
    }

    /** Highlights and presses [button], then checks its menu; [name] is the pictures' name (MENU_SHOTS, `picture`). */
    fun check(button: String, name: String) {
        val opener = compose.onAllNodes((hasText(button, substring = true) or hasContentDescription(button, substring = true)) and hasRequestFocusAction()).onFirst()
        opener.performSemanticsAction(SemanticsActions.RequestFocus)
        settle()
        compose.picture("$name page")
        val before = compose.onAllNodes(isRoot()).fetchSemanticsNodes().size
        opener.performSemanticsAction(SemanticsActions.OnClick)
        repeat(2) { settle() }
        compose.picture("$name open")
        // The menu's own window: the last one. The button is drawn in it too, but isn't one of its rows.
        val windows = compose.onAllNodes(isRoot()).fetchSemanticsNodes()
        assertTrue("the menu of $button opened", windows.size > before)
        val menu = windows.last().root
        fun rows() = nodes().filter { it.root === menu && button !in it.words() && it.words().isNotEmpty() || it.root === menu && it.lit() }
            .sortedBy { it.positionInRoot.y }
        assertTrue("a row has the highlight", rows().any { it.lit() })
        val ends = listOf<Pair<String, () -> SemanticsNode>>("first" to { rows().first() }, "last" to { rows().last() })
        for ((which, end) in ends) {
            // A long menu only has the rows in sight: on to the next ones until there are no more.
            var at: SemanticsNode
            var tries = 0
            do {
                at = end()
                compose.runOnUiThread { at.config[SemanticsActions.RequestFocus].action!!() }
                repeat(2) { settle() }
            } while (end().id != at.id && ++tries < 50)
            compose.picture("$name $which")
            assertTrue("the $which row, ${at.words()}, has the highlight", end().lit())
        }
        val names = rows().map { it.words() }
        compose.assertNothingCutOff(skip = { text -> names.none { row -> text in row || row in text } }) { settle() }
    }

    private fun nodes() = compose.onAllNodes(hasRequestFocusAction()).fetchSemanticsNodes()
    private fun SemanticsNode.words() = config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()
    private fun SemanticsNode.lit() = config.getOrNull(SemanticsProperties.Focused) == true
}
