package com.nuvio.tv.ui.appearance

import com.nuvio.tv.domain.model.NotflixCardOpening
import org.junit.Assert.assertEquals
import org.junit.Test

/** M56: the chosen opening drives both the Home delay and the earliest trailer start. */
class NotflixCardOpeningTest {
    @Test fun `the three approved choices keep their exact waits`() {
        assertEquals(150L, NotflixVisualSpec.cardOpenDelayMs(NotflixCardOpening.INSTANT))
        assertEquals(800L, NotflixVisualSpec.cardOpenDelayMs(NotflixCardOpening.NORMAL))
        assertEquals(2000L, NotflixVisualSpec.cardOpenDelayMs(NotflixCardOpening.SLOW))
    }

    @Test fun `the trailer never starts before the card opens plus its beat`() {
        // Normal remains exactly today's 2 s dwell; only a slower opening pushes the clip.
        assertEquals(2000L, NotflixVisualSpec.previewDwellMs(NotflixCardOpening.INSTANT))
        assertEquals(2000L, NotflixVisualSpec.previewDwellMs(NotflixCardOpening.NORMAL))
        assertEquals(2800L, NotflixVisualSpec.previewDwellMs(NotflixCardOpening.SLOW))
    }

    @Test fun `the settings row cycles instant normal slow and back`() {
        assertEquals(NotflixCardOpening.NORMAL, NotflixCardOpening.INSTANT.next)
        assertEquals(NotflixCardOpening.SLOW, NotflixCardOpening.NORMAL.next)
        assertEquals(NotflixCardOpening.SEC_3, NotflixCardOpening.SLOW.next)
        assertEquals(NotflixCardOpening.INSTANT, NotflixCardOpening.SEC_8.next)
    }

    @Test fun `unknown or corrupt stored values keep the seven second default`() {
        assertEquals(NotflixCardOpening.SEC_7, NotflixCardOpening.decode(null))
        assertEquals(NotflixCardOpening.SEC_7, NotflixCardOpening.decode(0))
        assertEquals(NotflixCardOpening.SEC_7, NotflixCardOpening.decode("2000"))
        assertEquals(NotflixCardOpening.SEC_7, NotflixCardOpening.decode(false))
        assertEquals(NotflixCardOpening.NORMAL, NotflixCardOpening.decode(800))
        assertEquals(NotflixCardOpening.SLOW, NotflixCardOpening.decode(2000))
        assertEquals(NotflixCardOpening.INSTANT, NotflixCardOpening.decode(150L))
        // 5 s was the default before 7 s.
        assertEquals(NotflixCardOpening.SEC_7, NotflixCardOpening.decode(5000))
    }
}
