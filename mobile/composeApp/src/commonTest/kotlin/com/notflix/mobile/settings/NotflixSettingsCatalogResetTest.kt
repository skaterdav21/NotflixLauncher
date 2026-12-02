package com.notflix.mobile.settings

import com.nuvio.app.features.home.HomeCatalogPreference
import com.nuvio.app.features.home.resetCatalogPresentationPreferences
import kotlin.test.*

class NotflixSettingsCatalogResetTest {
    @Test fun resetting_catalog_presentation_preserves_hero_choices_and_unavailable_catalogs() {
        val a = HomeCatalogPreference("Custom A", false, false, 99)
        val b = HomeCatalogPreference("Custom B", false, true, 50)
        val unknown = HomeCatalogPreference("Unavailable", false, true, 12)
        val input = mapOf("a" to a, "b" to b, "unavailable" to unknown)
        val reset = resetCatalogPresentationPreferences(input, listOf("b", "a"))
        assertEquals(HomeCatalogPreference("", true, false, 1), reset["a"])
        assertEquals(HomeCatalogPreference("", true, true, 0), reset["b"])
        assertEquals(unknown, reset["unavailable"])
        assertEquals(a, input["a"])
        assertEquals(input, resetCatalogPresentationPreferences(input, emptyList()))
    }
}
