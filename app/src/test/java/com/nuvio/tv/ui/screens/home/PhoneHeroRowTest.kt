package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.ui.util.StableList
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhoneHeroRowTest {
    private fun row(key: String, payload: ModernPayload, title: String): HeroCarouselRow {
        val item = mockk<ModernCarouselItem>()
        every { item.payload } returns payload
        every { item.title } returns title
        return HeroCarouselRow(key = key, title = key, globalRowIndex = 0, items = StableList(listOf(item)))
    }

    private val watching = row("cw", mockk<ModernPayload.ContinueWatching>(), "Film")
    private val loading = row("loading", mockk<ModernPayload.Catalog>(), "")
    private val loaded = row("loaded", mockk<ModernPayload.Catalog>(), "Film")

    @Test
    fun theFirstCatalogIsTheHero() {
        assertEquals("loaded", pickPhoneHeroRow(listOf(watching, loaded), late = true)?.key)
        assertEquals("loading", pickPhoneHeroRow(listOf(watching, loading, loaded), late = false)?.key)
    }

    @Test
    fun catalogsThatNeverLoadGiveWay() {
        assertEquals("loaded", pickPhoneHeroRow(listOf(watching, loading, loaded), late = true)?.key)
        assertEquals("cw", pickPhoneHeroRow(listOf(watching, loading), late = true)?.key)
        assertEquals("loading", pickPhoneHeroRow(listOf(loading), late = true)?.key)
        assertNull(pickPhoneHeroRow(emptyList(), late = true))
    }
}
