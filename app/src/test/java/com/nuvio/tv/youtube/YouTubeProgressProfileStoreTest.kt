package com.nuvio.tv.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** Issue #100: OneTube's Continue Watching mixed every profile's videos, from one shared store. */
class YouTubeProgressProfileStoreTest {

    @Test
    fun `profile 1 keeps the store from before profiles were separated`() {
        assertEquals("youtube_progress", YouTubeProgress.storeName("youtube_progress", 1))
    }

    @Test
    fun `other profiles get a store of their own`() {
        assertEquals("youtube_progress_p2", YouTubeProgress.storeName("youtube_progress", 2))
        assertNotEquals(
            YouTubeProgress.storeName("youtube_progress", 2),
            YouTubeProgress.storeName("youtube_progress", 3),
        )
    }
}
