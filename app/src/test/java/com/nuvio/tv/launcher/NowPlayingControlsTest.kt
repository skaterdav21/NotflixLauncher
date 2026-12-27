package com.nuvio.tv.launcher

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nuvio.tv.launcher.NowPlayingControl.FAVORITE
import com.nuvio.tv.launcher.NowPlayingControl.NEXT
import com.nuvio.tv.launcher.NowPlayingControl.PLAY
import com.nuvio.tv.launcher.NowPlayingControl.PREVIOUS
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Now Playing card's buttons: what they start as, and that a choice is kept. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NowPlayingControlsTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val shown get() = NowPlayingControls.shown(context).value

    @Before fun reset() {
        context.getSharedPreferences("launcher_now_playing", Context.MODE_PRIVATE).edit().clear().commit()
        NowPlayingControls.reload(context)
    }

    @Test fun `previous is off until it is turned on`() {
        assertEquals(setOf(PLAY, NEXT, FAVORITE), shown)
        NowPlayingControls.setShown(context, PREVIOUS, true)
        NowPlayingControls.reload(context)
        assertEquals(setOf(PREVIOUS, PLAY, NEXT, FAVORITE), shown)
    }

    @Test fun `every button can be off, and stays off`() {
        NowPlayingControl.entries.forEach { NowPlayingControls.setShown(context, it, false) }
        NowPlayingControls.reload(context)
        assertEquals(emptySet<NowPlayingControl>(), shown)
    }
}
