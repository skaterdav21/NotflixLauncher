package com.nuvio.tv.ui.screens.ambient

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AmbientPhotosTest {
    private fun wide(id: String) = AmbientPhoto(id, upright = false)
    private fun tall(id: String) = AmbientPhoto(id, upright = true)

    @Test
    fun `upright photos share a slide two at a time and wide ones get their own`() {
        val slides = ambientPhotoSlides(listOf(tall("a"), wide("b"), tall("c"), tall("d")))
        assertEquals(listOf("b" to null, "a" to "c", "d" to null), slides.map { it.backdropUrl to it.secondPhotoUrl })
        assertTrue(slides.all { it.isPhoto && it.title.isEmpty() })
    }

    @Test
    fun `no photos give no slides`() {
        assertTrue(ambientPhotoSlides(emptyList()).isEmpty())
        assertNull(ambientPhotoSlides(listOf(wide("a"))).single().secondPhotoUrl)
    }

    @Test
    fun `a phone picture stored on its side counts as upright`() {
        assertTrue(isUpright(4000, 3000, 90))
        assertTrue(isUpright(3000, 4000, 0))
        assertFalse(isUpright(4000, 3000, 180))
        assertFalse(isUpright(3000, 4000, 270))
    }
}
