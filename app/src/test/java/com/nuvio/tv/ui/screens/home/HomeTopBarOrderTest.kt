package com.nuvio.tv.ui.screens.home

import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.Icons
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.nuvio.tv.livetv.sports.SportsFollows
import com.nuvio.tv.livetv.sports.SportsRepository
import com.nuvio.tv.livetv.sports.SportsSettings
import com.nuvio.tv.ui.screens.home.HomeTopBarItem.CLOCK
import com.nuvio.tv.ui.screens.home.HomeTopBarItem.NOTIFICATIONS
import com.nuvio.tv.ui.screens.home.HomeTopBarItem.NOW_PLAYING
import com.nuvio.tv.ui.screens.home.HomeTopBarItem.SETTINGS
import com.nuvio.tv.ui.screens.home.HomeTopBarItem.WEATHER
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.internal.GeneratedComponent
import dagger.hilt.internal.GeneratedComponentManager
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Gives the sports card its repository without Hilt: no teams followed, so the card shows nothing. */
class HomeTopBarTestApp : android.app.Application(), GeneratedComponentManager<Any> {
    private val sports = mockk<SportsRepository> {
        every { events } returns MutableStateFlow(emptyList())
        every { follows } returns MutableStateFlow(SportsFollows())
        every { settings } returns MutableStateFlow(SportsSettings())
    }
    override fun generatedComponent(): Any = object : HomeSportsEntryPoint, GeneratedComponent { override fun sportsRepository() = sports }
}

/** Home's top bar follows Arrange Your Info Bar, and its settings button and the gear panel show the profile. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land", application = HomeTopBarTestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text sizes
class HomeTopBarOrderTest {
    @get:Rule val compose = createComposeRule()

    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private var switched = 0
    private val profile = HomeProfile("Christopher", "#1E88E5", null) { switched++ }
    private val stock = HomeTopBarItem.entries.toList()

    /** The bar fetches the real weather, which would take the place of a test's own reading: no way out while these run. */
    @Before fun offline() {
        System.setProperty("https.proxyHost", "127.0.0.1")
        System.setProperty("https.proxyPort", "1")
    }

    @After fun online() {
        System.clearProperty("https.proxyHost")
        System.clearProperty("https.proxyPort")
    }

    @Before @After fun reset() {
        context.getSharedPreferences("launcher_clock", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("info_bar_carry_over", Context.MODE_PRIVATE).edit().clear().commit()
        HomeTopBarOrder.reload(context)
        LauncherClockVisibility.reload(context)
    }

    @Test fun `nothing stored is the stock order`() {
        assertEquals(stock, parseStoredOrder(null, stock))
        assertEquals(stock, parseStoredOrder("", stock))
    }

    @Test fun `a stored order is kept, unknown names go and missing items come back beside their neighbour`() {
        val moved = listOf(WEATHER, SETTINGS, CLOCK) + (stock - setOf(WEATHER, SETTINGS, CLOCK))
        assertEquals(moved, parseStoredOrder(moved.joinToString(",") { it.name }, stock))
        val partial = parseStoredOrder("WEATHER,GONE,SETTINGS,SETTINGS", stock)
        assertEquals(stock.toSet(), partial.toSet())
        assertEquals(stock.size, partial.size)
        assertEquals(partial.indexOf(SETTINGS) + 1, partial.indexOf(CLOCK))
        assertTrue(partial.indexOf(WEATHER) < partial.indexOf(SETTINGS))
    }

    @Test fun `an order set in Settings is read back`() {
        val order = stock.reversed()
        HomeTopBarOrder.set(context, order)
        HomeTopBarOrder.reload(context)
        assertEquals(order, HomeTopBarOrder.get(context))
    }

    private fun stored() = context.getSharedPreferences("launcher_clock", Context.MODE_PRIVATE)
    private fun shown() = HomeTopBarOrder.get(context).filter { item -> item.hiddenBy?.let { LauncherClockVisibility.isShown(context, it) } ?: true }
    private fun readAgain() { HomeTopBarOrder.reload(context); LauncherClockVisibility.reload(context) }

    @Test fun `a new install gets the new look, with the bell and the inputs hidden`() {
        assertEquals(stock - setOf(HomeTopBarItem.TV_INPUTS, NOTIFICATIONS), shown())
        assertTrue(stored().all.isEmpty())
    }

    @Test fun `a bar arranged before 1_2_6 is kept as it was`() {
        stored().edit().putString("top_bar_order", "CLOCK,SETTINGS,NOTIFICATIONS").putBoolean("hide_home_weather", true)
            .putBoolean("separate_home_profile", true).commit()
        readAgain()
        assertEquals(listOf(CLOCK, SETTINGS, NOTIFICATIONS), HomeTopBarOrder.get(context).filter { it in setOf(CLOCK, SETTINGS, NOTIFICATIONS) })
        assertTrue(NOTIFICATIONS in shown() && HomeTopBarItem.TV_INPUTS in shown())
        assertTrue(WEATHER !in shown())
        assertTrue(!LauncherClockVisibility.isShown(context, LauncherClockVisibility.Spot.PROFILE_AS_SETTINGS))
    }

    @Test fun `an updated app whose bar was never arranged keeps the old stock bar, and later changes stay`() {
        context.getSharedPreferences("info_bar_carry_over", Context.MODE_PRIVATE).edit().putBoolean("had_old_bar", true).commit()
        readAgain()
        val old = listOf(NOW_PLAYING, HomeTopBarItem.VPN, HomeTopBarItem.TV_INPUTS, NOTIFICATIONS, HomeTopBarItem.PROFILE, SETTINGS, CLOCK, WEATHER)
        assertEquals(old, shown())
        LauncherClockVisibility.setShown(context, LauncherClockVisibility.Spot.NOTIFICATIONS_BUTTON, false)
        readAgain()
        assertEquals(old - NOTIFICATIONS, shown())
    }

    @Test fun `a bar already saved under the new names is left alone`() {
        stored().edit().putString("top_bar_order", "CLOCK").putBoolean("info_bar_hide_clock", true).commit()
        readAgain()
        assertEquals(stock, HomeTopBarOrder.get(context))
        assertTrue(CLOCK !in shown())
    }

    @Test fun `the time ends in line with the fourth Continue Watching card`() {
        showBar(profile)
        // 52 dp to the first card, then four stock cards (126 dp posters) with 12 dp between them.
        assertEquals(52f + 4 * 126f * 1.24f * 1.34f + 3 * 12f, bounds(clock).right.value, 1f)
    }

    private fun showBar(profile: HomeProfile?) {
        compose.setContent {
            NuvioTheme {
                CompositionLocalProvider(LocalHomeProfile provides profile) {
                    Box(Modifier.fillMaxSize()) { HomeTopBarHeader({}, {}, Modifier.align(Alignment.TopEnd)) }
                }
            }
        }
        compose.waitForIdle()
    }

    private val settings = hasContentDescription("Settings") and hasClickAction()
    private val clock = hasText(":", substring = true)
    private fun bounds(matcher: androidx.compose.ui.test.SemanticsMatcher) = compose.onNode(matcher).getUnclippedBoundsInRoot()

    @Test fun `the bar follows the order, with the clock closer than a button and no hole where nothing is playing`() {
        HomeTopBarOrder.set(context, listOf(CLOCK, NOW_PLAYING, SETTINGS, NOTIFICATIONS) + (stock - setOf(CLOCK, NOW_PLAYING, SETTINGS, NOTIFICATIONS)))
        LauncherClockVisibility.setShown(context, LauncherClockVisibility.Spot.NOTIFICATIONS_BUTTON, true)
        showBar(profile)
        val bell = bounds(hasContentDescription("Notifications") and hasClickAction())
        assertEquals(8f, (bounds(settings).left - bounds(clock).right).value, 1f)
        assertEquals(14f, (bell.left - bounds(settings).right).value, 1f)
        compose.runOnIdle { HomeTopBarOrder.set(context, stock) }
        compose.waitForIdle()
        assertTrue(bounds(settings).right < bounds(clock).left)
    }

    @Test fun `the weather sits as close to the settings button as the clock does`() {
        assertEquals(barGap(SETTINGS, CLOCK), barGap(WEATHER, SETTINGS))
        assertTrue(barGap(WEATHER, SETTINGS) < barGap(NOTIFICATIONS, SETTINGS))
    }

    @Test fun `with more than one profile the settings button is the profile's picture`() {
        showBar(profile)
        compose.onNode(settings and hasText("C")).assertExists()
    }

    @Test fun `kept apart, the bar has a gear and the profile's own button, which switches`() {
        LauncherClockVisibility.setShown(context, LauncherClockVisibility.Spot.PROFILE_AS_SETTINGS, false)
        showBar(profile)
        compose.onNode(settings and hasText("C")).assertDoesNotExist()
        val picture = hasContentDescription("Christopher") and hasClickAction()
        assertTrue(bounds(picture).right < bounds(settings).left)
        compose.onNode(picture).performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle { assertEquals(1, switched) }
    }

    @Test fun `with one profile it stays the gear`() {
        showBar(null)
        compose.onNode(settings).assertExists()
        compose.onNode(settings and hasText("C")).assertDoesNotExist()
    }

    @Test fun `the panel's profile sits left of All Settings, closes the panel and switches`() {
        var dismissed = 0
        compose.setContent {
            NuvioTheme {
                CompositionLocalProvider(LocalHomeProfile provides profile) {
                    // As wide as the panel is inside HomeSettingsDrawer.
                    Box(Modifier.width(392.dp)) { HomeQuickSettingsPanel(FocusRequester(), {}, {}, {}, {}, {}, { dismissed++ }) }
                }
            }
        }
        compose.waitForIdle()
        val button = hasText("Christopher") and hasClickAction()
        val gear = bounds(hasContentDescription("All Settings") and hasClickAction())
        assertTrue(bounds(button).right < gear.left)
        assertEquals(376f, gear.right.value, 1f)
        compose.onNode(button).performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle { assertEquals(1 to 1, dismissed to switched) }
    }

    @Test fun `the panel's date sits under the clock and weather, about as wide as they are`() {
        @Suppress("UNCHECKED_CAST")
        val reading = HomeWeather::class.java.getDeclaredField("_now").apply { isAccessible = true }.get(HomeWeather) as MutableStateFlow<HomeWeather.Now?>
        reading.value = HomeWeather.Now(4, Icons.Default.Cloud)
        try {
            compose.setContent {
                NuvioTheme {
                    CompositionLocalProvider(LocalHomeProfile provides profile) {
                        Box(Modifier.width(392.dp)) { HomeQuickSettingsPanel(FocusRequester(), {}, {}, {}, {}, {}, {}) }
                    }
                }
            }
            compose.waitForIdle()
            val date = bounds(hasText(java.text.SimpleDateFormat("EEEE, MMMM d", java.util.Locale.getDefault()).format(java.util.Date())))
            val time = bounds(clock)
            val weather = bounds(hasText("4°"))
            assertTrue(time.right < weather.left)
            assertTrue(date.top >= time.bottom)
            println("HEADER time $time weather $weather date $date")
            assertEquals(weather.right.value, date.right.value, 14f)
            //SHOT
        } finally { reading.value = null }
    }
}
