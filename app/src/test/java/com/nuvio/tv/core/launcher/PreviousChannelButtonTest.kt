package com.nuvio.tv.core.launcher

import android.app.Application
import com.nuvio.tv.livetv.model.LiveUserState
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PreviousChannelButtonTest {

    @Test
    fun `outside Live TV it opens the last channel watched`() {
        assertEquals(
            "nuvio://livetv/channel/list%7Ccnn%2Fhd",
            PreviousChannelButton.link(LiveUserState(lastChannelKey = "list|cnn/hd", previousChannelKey = "list|bbc")),
        )
    }

    @Test
    fun `with none watched yet, or one hidden since, it opens the guide`() {
        assertEquals("nuvio://livetv", PreviousChannelButton.link(LiveUserState()))
        assertEquals("nuvio://livetv", PreviousChannelButton.link(LiveUserState(lastChannelKey = "a", hiddenChannels = setOf("a"))))
    }
}
