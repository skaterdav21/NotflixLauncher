package com.nuvio.tv.mobile

import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Which screens get touch, and which of them the phone's smaller sizes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class TabletSizesTest {
    @get:Rule val compose = createComposeRule()

    @Before fun touchscreen() { MobileMode.touchscreen = true }
    @After fun forget() { MobileMode.touchscreen = null }

    private fun check(touch: Boolean, compact: Boolean) {
        var got: Pair<Boolean, Boolean>? = null
        var multiview = false
        compose.setContent { got = rememberIsPhoneDevice() to rememberIsCompact(); multiview = rememberMultiviewOffered() }
        compose.waitForIdle()
        assertEquals(touch to compact, got)
        assertEquals("multiview needs a big screen", !compact, multiview)
    }

    @Test @Config(qualifiers = "w1280dp-h800dp-land") fun `a tablet held sideways has touch and a TV's sizes`() = check(touch = true, compact = false)
    @Test @Config(qualifiers = "w800dp-h1280dp-port") fun `a tablet held upright has the phone's sizes`() = check(touch = true, compact = true)
    @Test @Config(qualifiers = "w891dp-h411dp-land") fun `a phone held sideways has the phone's sizes`() = check(touch = true, compact = true)
    @Test @Config(qualifiers = "w960dp-h540dp-land-television") fun `a TV has neither`() = check(touch = false, compact = false)
}
