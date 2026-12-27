package com.nuvio.tv.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34], application = android.app.Application::class)
class PageCardChoicesTest {
    @Test
    fun `a page keeps its own size and corners and leaves the others alone`() {
        val sports = PageCardChoices.with(null, CardPage.SPORTS, OwnCards(width = 104))
        val both = PageCardChoices.with(sports, CardPage.CALENDAR, OwnCards(width = 140, radius = 0))
        assertEquals(
            mapOf(CardPage.SPORTS to OwnCards(width = 104), CardPage.CALENDAR to OwnCards(width = 140, radius = 0)),
            PageCardChoices.decode(both)
        )
    }

    @Test
    fun `same as Home on both clears the page`() {
        val saved = PageCardChoices.with(null, CardPage.MUSIC, OwnCards(radius = 16))
        assertTrue(PageCardChoices.decode(PageCardChoices.with(saved, CardPage.MUSIC, OwnCards())).isEmpty())
    }

    @Test
    fun `damaged or unknown values fall back to Home`() {
        assertTrue(PageCardChoices.decode(null).isEmpty())
        assertTrue(PageCardChoices.decode("not json").isEmpty())
        assertEquals(mapOf(CardPage.SEARCH to OwnCards()), PageCardChoices.decode("""{"SEARCH":{"width":9999,"radius":-4},"LATER":{"width":120}}"""))
        assertTrue("LATER" in PageCardChoices.with("""{"LATER":{"width":120}}""", CardPage.SEARCH, OwnCards(width = 112)))
    }
}
