package com.notflix.mobile.updater

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The TV's M54 update source and M58 «What's new» rules. */
class NotflixUpdaterTest {
    @Test
    fun a_notflix_repository_always_wins_and_without_it_notflix_checks_nothing() {
        assertEquals("https://github.com/Owner/Notflix", NotflixUpdateSource.resolve(true, "Owner", "Notflix")?.url)
        assertEquals("https://github.com/Owner/Notflix", NotflixUpdateSource.resolve(false, "Owner", "Notflix")?.url)
        assertNull(NotflixUpdateSource.resolve(true, "", ""))
        assertNull(NotflixUpdateSource.resolve(true, "Owner", " "))
        assertEquals("https://github.com/NuvioMedia/NuvioMobile", NotflixUpdateSource.resolve(false, "", "")?.url)
        assertEquals(
            "https://api.github.com/repos/Owner/Notflix/releases/latest",
            NotflixUpdateSource.resolve(true, "Owner", "Notflix")?.apiUrl("releases/latest"),
        )
    }

    private val items = listOf("One")

    @Test
    fun a_new_install_only_stores_its_version() {
        assertEquals(NotflixWhatsNewAction.MARK_SEEN, notflixWhatsNewAction(0, 10, items))
    }

    @Test
    fun an_update_shows_the_notes_once() {
        assertEquals(NotflixWhatsNewAction.SHOW, notflixWhatsNewAction(9, 10, items))
        assertEquals(NotflixWhatsNewAction.SHOW, notflixWhatsNewAction(0, 10, items, updatedInstall = true))
        assertEquals(NotflixWhatsNewAction.NOTHING, notflixWhatsNewAction(10, 10, items))
        assertEquals(NotflixWhatsNewAction.NOTHING, notflixWhatsNewAction(9, 10, items, handled = true))
        assertEquals(NotflixWhatsNewAction.NOTHING, notflixWhatsNewAction(9, 10, items, enabled = false))
        assertEquals(NotflixWhatsNewAction.NOTHING, notflixWhatsNewAction(9, 10, listOf(" ")))
    }
}
