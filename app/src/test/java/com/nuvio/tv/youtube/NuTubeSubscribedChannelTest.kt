package com.nuvio.tv.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which channel's page a line of Subscriptions opens. */
class NuTubeSubscribedChannelTest {
    private val made = mapOf(
        "together" to ("TechLinked" to "UC-techlinked"),
        "own" to ("Linus Tech Tips" to "UC-linus"),
        "nameless" to (null to "UC-other"),
    )

    @Test fun `a video made with another channel does not open that channel`() {
        assertEquals("UC-linus", channelIdFromVideos("Linus Tech Tips", listOf("together", "nameless", "gone", "own")) { made[it] })
    }

    @Test fun `no video of its own gives no id rather than a wrong one`() {
        assertNull(channelIdFromVideos("Linus Tech Tips", listOf("together", "gone")) { made[it] })
    }

    @Test fun `the Subscriptions page's own id is not a channel's`() {
        assertNull(SubscriptionsPage.channelId("FEsubscriptions"))
        assertNull(SubscriptionsPage.channelId(null))
        assertEquals("UC-linus", SubscriptionsPage.channelId("UC-linus"))
    }

    @Test fun `it stops asking once it knows, and after a few videos`() {
        val asked = mutableListOf<String>()
        channelIdFromVideos("linus tech tips ", listOf("own", "together")) { asked += it; made[it] }
        assertEquals(listOf("own"), asked)
        asked.clear()
        channelIdFromVideos("Nobody", List(20) { "$it" }) { asked += it; null }
        assertEquals(5, asked.size)
    }
}
