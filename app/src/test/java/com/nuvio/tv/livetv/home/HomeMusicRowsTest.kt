package com.nuvio.tv.livetv.home

import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Home's Music rows when Music can't open. Robolectric has no Android keystore, so Music's encrypted files always fail here. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class HomeMusicRowsTest {
    @get:Rule val compose = createComposeRule()

    private fun cardsOf(source: String): List<SavedCard>? {
        var cards: List<SavedCard>? = null
        compose.setContent { cards = musicRowCards(source) }
        repeat(20) {
            compose.waitForIdle()
            Thread.sleep(50)
        }
        return cards
    }

    @Test fun `a song row stays empty instead of closing the app`() {
        assertEquals(emptyList<SavedCard>(), cardsOf(MusicHomeFeed.RECENT))
    }

    @Test fun `the downloads row stays empty instead of closing the app`() {
        assertEquals(emptyList<SavedCard>(), cardsOf(MusicHomeFeed.DOWNLOADED))
    }
}
