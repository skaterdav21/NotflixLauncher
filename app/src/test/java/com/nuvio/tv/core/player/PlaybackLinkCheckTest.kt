package com.nuvio.tv.core.player

import android.app.Application
import com.nuvio.tv.data.local.BadStreamLinks
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A placeholder length reports true, so the player can show the dead-link card. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, manifest = Config.NONE, sdk = [34])
class PlaybackLinkCheckTest {

    @Before
    fun setUp() {
        BadStreamLinks.init(RuntimeEnvironment.getApplication())
    }

    @Test
    fun `a two minute length on a 97 minute title is a placeholder`() {
        PlaybackLinkCheck.armKeys(listOf("placeholder-key"), runtimeMinutes = 97)

        assertTrue(PlaybackLinkCheck.onDuration(120_000L))
    }

    @Test
    fun `a full length is not a placeholder`() {
        PlaybackLinkCheck.armKeys(listOf("full-key"), runtimeMinutes = 97)

        assertFalse(PlaybackLinkCheck.onDuration(97L * 60_000L))
    }

    @Test
    fun `only the first length counts`() {
        PlaybackLinkCheck.armKeys(listOf("once-key"), runtimeMinutes = 97)
        PlaybackLinkCheck.onDuration(120_000L)

        assertFalse(PlaybackLinkCheck.onDuration(120_000L))
    }
}
