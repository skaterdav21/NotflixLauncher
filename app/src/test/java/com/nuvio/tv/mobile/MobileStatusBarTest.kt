package com.nuvio.tv.mobile

import android.os.Looper
import android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.window.Dialog
import com.nuvio.tv.R
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** A menu or dialog leaves a phone's status bar as the page has it: taking it away moved the page under the menu. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [34])
class MobileStatusBarTest {
    @After fun reset() { MobileMode.phoneDevice = false }

    private fun fullScreen(barShown: Boolean): Boolean {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).also { it.get().setTheme(R.style.Theme_MyApplication) }.setup()
        activity.get().setContent { Dialog({}) { KeepStatusBar(barShown) } }
        repeat(5) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)) }
        return ShadowDialog.getLatestDialog().window!!.attributes.flags and FLAG_FULLSCREEN != 0
    }

    @Test fun `a dialog over a page with its status bar keeps the bar`() = assertEquals(false, fullScreen(barShown = true))

    @Test fun `a dialog over a player stays full screen`() = assertEquals(true, fullScreen(barShown = false))
}
