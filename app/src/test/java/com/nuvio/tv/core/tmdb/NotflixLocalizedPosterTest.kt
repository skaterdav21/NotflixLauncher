package com.nuvio.tv.core.tmdb

import com.nuvio.tv.data.remote.api.TmdbImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotflixLocalizedPosterTest {
    @Test
    fun `poster in the app language wins over original language and textless artwork`() {
        val images = listOf(TmdbImage("/en.jpg", "en"), TmdbImage("/neutral.jpg"), TmdbImage("/es.jpg", "es"))
        assertEquals(searchImageUrl("/es.jpg"), selectNotflixPoster(images, "es-ES"))
        assertEquals(searchImageUrl("/es.jpg"), selectNotflixPoster(images, "es-MX"))
    }

    @Test
    fun `without a localized poster the English one is used and textless artwork never is`() {
        // 1.0.5: a textless poster hides the title, so the titled English one wins.
        assertEquals(searchImageUrl("/en.jpg"),
            selectNotflixPoster(listOf(TmdbImage("/en.jpg", "en"), TmdbImage("/neutral.jpg")), "es"))
        assertNull(selectNotflixPoster(listOf(TmdbImage("/neutral.jpg")), "es"))
    }
}
