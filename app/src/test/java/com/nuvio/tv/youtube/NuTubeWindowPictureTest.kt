package com.nuvio.tv.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The small window's picture waits a little ahead for the sound, instead of chasing it. */
class NuTubeWindowPictureTest {
    @Test fun `ahead it waits, beside it goes, behind it jumps`() {
        assertEquals(PictureStep.WAIT, pictureStep(sound = 10_000, picture = 11_000, soundPlays = true))
        assertEquals(PictureStep.GO, pictureStep(sound = 10_960, picture = 11_000, soundPlays = true))
        assertEquals(PictureStep.GO, pictureStep(sound = 11_300, picture = 11_000, soundPlays = true))
        assertEquals(PictureStep.JUMP, pictureStep(sound = 11_500, picture = 11_000, soundPlays = true))
    }

    @Test fun `sound sent back to an earlier place is followed there`() {
        assertEquals(PictureStep.JUMP, pictureStep(sound = 5_000, picture = 60_000, soundPlays = true))
    }

    @Test fun `with the sound paused the picture stands where it is`() {
        assertEquals(PictureStep.JUMP, pictureStep(sound = 10_000, picture = 11_000, soundPlays = false))
        assertEquals(PictureStep.GO, pictureStep(sound = 10_000, picture = 10_000, soundPlays = false))
    }

    /** A jump that takes [cost] ms to be ready: how long until the two run together. */
    private fun together(cost: Long): Long? {
        var now = 0L
        var picture = FIRST_LEAD_MS
        now += cost
        repeat(2_000) {
            when (pictureStep(now, picture, true)) {
                PictureStep.GO -> return now
                PictureStep.WAIT -> now += 50
                PictureStep.JUMP -> { picture = now + nextLead(cost); now += cost }
            }
        }
        return null
    }

    @Test fun `it comes together however slow a jump is`() {
        for (cost in listOf(100L, 600L, 1_500L, 3_500L)) assertTrue("jumps of $cost ms", together(cost).let { it != null && it <= 8_000L })
        assertTrue(together(600L)!! <= 1_100L)
    }
}
