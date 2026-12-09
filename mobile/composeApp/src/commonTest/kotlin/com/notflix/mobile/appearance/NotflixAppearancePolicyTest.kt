package com.notflix.mobile.appearance

import com.notflix.mobile.shell.NotflixDestination
import com.notflix.mobile.shell.NotflixNavigation
import com.nuvio.app.AppScreenTab
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotflixAppearancePolicyTest {

    @Test
    fun notflix_is_the_default() {
        assertEquals(AppAppearance.NOTFLIX, NotflixAppearancePolicy.DEFAULT)
        assertEquals(AppAppearance.NOTFLIX, NotflixAppearancePolicy.fromStored(null))
    }

    @Test
    fun a_saved_choice_is_read_back() {
        for (appearance in AppAppearance.entries) {
            assertEquals(appearance, NotflixAppearancePolicy.fromStored(NotflixAppearancePolicy.toStored(appearance)))
        }
    }

    @Test
    fun the_stored_form_is_stable() {
        assertEquals("notflix", NotflixAppearancePolicy.toStored(AppAppearance.NOTFLIX))
        assertEquals("nuvio", NotflixAppearancePolicy.toStored(AppAppearance.NUVIO))
    }

    @Test
    fun stored_values_tolerate_case_and_spaces() {
        assertEquals(AppAppearance.NUVIO, NotflixAppearancePolicy.fromStored("  NUVIO "))
        assertEquals(AppAppearance.NOTFLIX, NotflixAppearancePolicy.fromStored("Notflix"))
    }

    @Test
    fun unreadable_values_fall_back_to_the_default() {
        for (bad in listOf("", "   ", "netflix", "0", "true", "nuvio2")) {
            assertEquals(AppAppearance.NOTFLIX, NotflixAppearancePolicy.fromStored(bad), "value '$bad'")
        }
    }

    @Test
    fun only_notflix_turns_the_notflix_layer_on() {
        assertTrue(NotflixAppearancePolicy.isNotflix(AppAppearance.NOTFLIX))
        assertFalse(NotflixAppearancePolicy.isNotflix(AppAppearance.NUVIO))
    }

    @Test
    fun the_repository_switches_and_keeps_the_choice() {
        NotflixAppearanceRepository.select(AppAppearance.NUVIO)
        assertEquals(AppAppearance.NUVIO, NotflixAppearanceRepository.appearance.value)
        // A later load must not undo an explicit choice.
        NotflixAppearanceRepository.ensureLoaded()
        assertEquals(AppAppearance.NUVIO, NotflixAppearanceRepository.appearance.value)
        NotflixAppearanceRepository.select(AppAppearance.NOTFLIX)
        assertEquals(AppAppearance.NOTFLIX, NotflixAppearanceRepository.appearance.value)
    }

    @Test
    fun the_bar_has_four_destinations_over_nuvios_four_tabs() {
        assertEquals(4, NotflixDestination.entries.size)
        assertEquals(NotflixDestination.HOME, NotflixNavigation.destinationOf(AppScreenTab.Home))
        assertEquals(NotflixDestination.SEARCH, NotflixNavigation.destinationOf(AppScreenTab.Search))
        assertEquals(NotflixDestination.MY_NOTFLIX, NotflixNavigation.destinationOf(AppScreenTab.Library))
        assertEquals(NotflixDestination.MY_NOTFLIX, NotflixNavigation.destinationOf(AppScreenTab.Settings))
    }

    @Test
    fun every_destination_opens_a_tab_that_maps_back_to_it() {
        // The trailer feed is drawn by the shell itself, over the tabs: no Nuvio tab maps back to it.
        for (destination in NotflixDestination.entries - NotflixDestination.TRAILERS) {
            assertEquals(destination, NotflixNavigation.destinationOf(NotflixNavigation.tabFor(destination)))
        }
        assertEquals(AppScreenTab.Library, NotflixNavigation.tabFor(NotflixDestination.MY_NOTFLIX))
    }

    @Test
    fun a_phone_on_its_side_gets_the_rail_and_a_portrait_phone_the_bottom_bar() {
        assertFalse(NotflixNavigation.useRail(widthDp = 411f, heightDp = 891f))
        assertTrue(NotflixNavigation.useRail(widthDp = 891f, heightDp = 411f))
        // A wide tablet keeps the bottom bar until its layout is designed.
        assertFalse(NotflixNavigation.useRail(widthDp = 1280f, heightDp = 800f))
    }
}
