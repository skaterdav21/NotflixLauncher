package com.nuvio.tv.ui.screens.home

import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.nuvio.tv.ui.components.AppMoveState
import com.nuvio.tv.ui.theme.NuvioTheme
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The gear panel's tiles: carried with the D-pad and hidden, as the apps are. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeQuickTilesTest {
    @get:Rule val compose = createComposeRule()

    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val stock = HomeQuickTile.entries.toList()
    private val order get() = HomeQuickTiles.get(context).order
    private val move = AppMoveState()
    private val first = FocusRequester()

    @Before @After fun reset() {
        context.getSharedPreferences("launcher_clock", Context.MODE_PRIVATE).edit().clear().commit()
        HomeQuickTiles.reload(context)
        LauncherClockVisibility.reload(context)
    }

    private fun tile(name: String) = compose.onNode(hasText(name) and hasClickAction())

    private fun show() {
        compose.setContent {
            NuvioTheme { Box(Modifier.width(392.dp)) { HomeQuickSettingsPanel(first, {}, {}, {}, {}, {}, {}, move = move) } }
        }
        compose.runOnIdle { first.requestFocus() }
        tile("Apps").assertIsFocused()
    }

    @Test fun `a move steps over hidden tiles, and is read back`() {
        HomeQuickTiles.setHidden(context, stock[1], true)
        HomeQuickTiles.move(context, stock[0], 1, stock - stock[1])
        HomeQuickTiles.reload(context)
        assertEquals(listOf(stock[1], stock[2], stock[0]), order.take(3))
        assertEquals(setOf(stock[1]), HomeQuickTiles.get(context).hidden)
    }

    @Test fun `a carried tile keeps the highlight across rows, and OK drops it`() {
        show()
        compose.runOnIdle { move.pickUp(HomeQuickTile.APPS.name) }
        tile("Apps").performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        assertEquals(2, order.indexOf(HomeQuickTile.APPS))
        tile("Apps").assertIsFocused()
        tile("Apps").performKeyInput { pressKey(Key.DirectionRight); pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
        assertEquals(3, order.indexOf(HomeQuickTile.APPS))
        tile("Apps").assertIsFocused()
        assertNull(move.carrying)
    }

    @Test fun `hold OK, Hide takes the tile away and the highlight stays in the panel`() {
        show()
        tile("Apps").performSemanticsAction(SemanticsActions.OnLongClick)
        compose.waitForIdle()
        tile("Hide from Quick Settings").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        tile("Apps").assertDoesNotExist()
        assertEquals(setOf(HomeQuickTile.APPS), HomeQuickTiles.get(context).hidden)
        tile("Launcher Settings").assertIsFocused()
    }

    @Test fun `the TV inputs have a tile while their button in the top bar is hidden`() {
        val input = mockk<TvInputInfo>(relaxed = true) { every { isPassthroughInput } returns true }
        val manager = mockk<TvInputManager> { every { tvInputList } returns listOf(input) }
        val tv = object : ContextWrapper(context) {
            override fun getSystemService(name: String): Any? = if (name == TV_INPUT_SERVICE) manager else super.getSystemService(name)
        }
        compose.setContent {
            CompositionLocalProvider(LocalContext provides tv) {
                NuvioTheme { Box(Modifier.width(392.dp)) { HomeQuickSettingsPanel(first, {}, {}, {}, {}, {}, {}, move = move) } }
            }
        }
        tile("TV Inputs").assertExists()
        compose.runOnIdle { LauncherClockVisibility.setShown(context, LauncherClockVisibility.Spot.HOME_TV_INPUTS, true) }
        compose.waitForIdle()
        tile("TV Inputs").assertDoesNotExist()
    }

    @Test fun `hold OK, Move picks the tile up`() {
        show()
        tile("Library").performSemanticsAction(SemanticsActions.OnLongClick)
        compose.waitForIdle()
        tile("Move").performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle { assertEquals(HomeQuickTile.LIBRARY.name, move.carrying) }
        assertFalse(HomeQuickTile.LIBRARY in HomeQuickTiles.get(context).hidden)
    }

    @Test
    fun audioOutputFindsTheTvsPickerWhateverItsClassIsCalled() {
        assertNull(audioOutputPickerIntent(context))
        // Android 14's name, then Android 16's.
        listOf("com.android.systemui.media.dialog.tv", "com.android.systemui.tv.media").forEach { pkg ->
            val picker = ComponentName("com.android.systemui", "$pkg.TvMediaOutputDialogActivity")
            val packages = shadowOf(context.packageManager)
            packages.addActivityIfNotPresent(picker)
            packages.addIntentFilterForActivity(picker, IntentFilter("com.android.systemui.TV_MEDIA_OUTPUT_DIALOG").apply {
                addCategory(Intent.CATEGORY_DEFAULT)
            })
            assertEquals(picker, audioOutputPickerIntent(context)?.resolveActivity(context.packageManager))
            packages.removeActivity(picker)
        }
    }
}
