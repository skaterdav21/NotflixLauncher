package com.nuvio.tv.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.nuvio.tv.domain.model.AppSkin
import com.nuvio.tv.ui.testing.asTelevision
import com.nuvio.tv.ui.testing.assertNothingCutOff
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** The buttons at the end of a row in the lists of add-ons and collections, in every theme. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-mdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NuvioRowPartsTest(private val skin: AppSkin) {
    @get:Rule val compose = createComposeRule()

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun skins() = AppSkin.entries.map { arrayOf<Any>(it) }
    }

    private val remote = object : InputModeManager {
        override val inputMode = InputMode.Keyboard
        override fun requestInputMode(inputMode: InputMode) = true
    }

    private fun settle() {
        compose.mainClock.autoAdvance = false
        repeat(6) { compose.mainClock.advanceTimeBy(100); ShadowLooper.idleMainLooper() }
    }

    @Test
    fun `each is in full view and does its own thing`() {
        asTelevision()
        val pressed = mutableListOf<String>()
        compose.setContent {
            NuvioTheme(launcherSkin = skin) {
                CompositionLocalProvider(LocalInputModeManager provides remote) {
                    Column(Modifier.padding(NuvioTheme.spacing.huge), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
                        NuvioRowCard(onClick = { pressed += "row" }, modifier = Modifier.fillMaxWidth(), lift = true) { Text("A catalog") }
                        Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
                            NuvioRowButton(onClick = {}, selected = true) { Text("Landscape with a long name") }
                            NuvioRowButton(onClick = {}, strong = true) { Text("The one that is being moved") }
                            NuvioRowButton(onClick = { pressed += "edit" }) { Icon(Icons.Default.Edit, "Edit") }
                            NuvioRowButton(onClick = { pressed += "delete" }) { Icon(Icons.Default.Delete, "Delete") }
                            NuvioSwitchButton(on = true, onToggle = { pressed += "switch" }, label = "Shown")
                        }
                    }
                }
            }
        }
        settle()
        compose.assertNothingCutOff { settle() }
        compose.onNodeWithContentDescription("Shown").assertIsOn()
        listOf("Edit", "Delete", "Shown").forEach { compose.onNodeWithContentDescription(it).performSemanticsAction(SemanticsActions.OnClick) }
        assertEquals(listOf("edit", "delete", "switch"), pressed)
    }
}
