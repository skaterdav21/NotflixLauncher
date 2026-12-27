package com.nuvio.tv.youtube

import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.youtubeapi.app.visitor.ClientVisitorService.ownerOf
import com.liskovsoft.youtubeapi.common.helpers.AppClient
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** YouTube refuses an app client's links after a few seconds when they were asked for with that app's own visitor id. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class VisitorOwnerTest {
    /** The engine's client list needs a context, as the app gives it when nuTube starts. */
    @Before
    fun startEngine() {
        GlobalPreferences.instance(RuntimeEnvironment.getApplication())
    }

    @Test
    fun appClientsSendTheWebsVisitorId() {
        listOf(AppClient.VISIONOS, AppClient.IOS, AppClient.ANDROID, AppClient.ANDROID_VR)
            .forEach { assertEquals(it.name, AppClient.WEB_DUMMY, ownerOf(it)) }
    }

    @Test
    fun tvAndWebClientsKeepTheirOwn() {
        listOf(AppClient.TV, AppClient.TV_SAMSUNG, AppClient.TV_DOWNGRADED, AppClient.WEB, AppClient.MWEB, AppClient.GEO)
            .forEach { assertEquals(it.name, it, ownerOf(it)) }
    }
}
