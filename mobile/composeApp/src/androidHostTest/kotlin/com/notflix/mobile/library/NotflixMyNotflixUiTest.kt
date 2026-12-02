package com.notflix.mobile.library

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.notflix.mobile.shell.LocalNotflixOpenSettings
import com.nuvio.app.features.library.LibraryItem
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** Mi Notflix: Downloads and Settings answer, «Mi lista» shows the saved titles or the empty message. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotflixMyNotflixUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun the_list_shows_the_saved_titles_and_every_entry_answers() {
        val log = mutableListOf<String>()
        val items = listOf(LibraryItem(id = "tt1", type = "movie", name = "First", savedAtEpochMs = 0), LibraryItem(id = "tt2", type = "series", name = "Second", savedAtEpochMs = 0))
        compose.setContent {
            CompositionLocalProvider(LocalNotflixOpenSettings provides { log += "settings" }) {
                NotflixMyNotflixContent(items = items, onItemClick = { log += "open:${it.id}" }, onDownloadsClick = { log += "downloads" })
            }
        }
        compose.onNodeWithText("Downloads").performClick()
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithContentDescription("Second").assertIsDisplayed().performClick()
        compose.onNodeWithText("Your list is empty").assertDoesNotExist()
        assertEquals(listOf("downloads", "settings", "open:tt2"), log)
    }

    @Test
    fun an_empty_list_says_how_to_add_titles() {
        compose.setContent { NotflixMyNotflixContent(items = emptyList(), onItemClick = null, onDownloadsClick = null) }
        compose.onNodeWithText("Your list is empty").assertIsDisplayed()
        compose.onNodeWithText("Downloads").assertDoesNotExist()
    }
}
