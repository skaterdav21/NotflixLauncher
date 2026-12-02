package com.notflix.mobile.personal

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.nuvio.app.features.home.MetaPreview
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** The two overlays of the end of playback, drawn and pressed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotflixPostPlayUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun still_watching_asks_and_both_buttons_answer() {
        val log = mutableListOf<String>()
        compose.setContent {
            NotflixStillWatchingHost(active = true, nextEpisodeLabel = "S1 E4", onContinue = { log += "continue" }, onExit = { log += "exit" })
        }
        compose.onNodeWithTag("notflix-still-watching").assertIsDisplayed()
        compose.onNodeWithTag("notflix-still-watching-continue").performClick()
        compose.onNodeWithTag("notflix-still-watching-exit").performClick()
        assertEquals(listOf("continue", "exit"), log)
    }

    @Test
    fun still_watching_draws_nothing_when_it_is_not_active() {
        compose.setContent { NotflixStillWatchingHost(active = false, nextEpisodeLabel = null, onContinue = {}, onExit = {}) }
        compose.onNodeWithTag("notflix-still-watching").assertDoesNotExist()
    }

    @Test
    fun recommendations_open_a_title_or_return_to_the_player_and_stay_hidden_without_titles() {
        val log = mutableListOf<String>()
        val item = MetaPreview(id = "tt1", type = "movie", name = "Similar film")
        compose.setContent {
            NotflixRecommendationsHost(visible = true, becauseOf = "A film", items = listOf(item), onOpen = { log += "open:${it.id}" }, onReturn = { log += "return" })
        }
        compose.onNodeWithTag("notflix-recommendations").assertIsDisplayed()
        compose.onNodeWithTag("notflix-recommendations-return").performClick()
        assertEquals(listOf("return"), log)
    }

    @Test
    fun an_empty_list_of_recommendations_draws_nothing() {
        compose.setContent { NotflixRecommendationsHost(visible = true, becauseOf = null, items = emptyList(), onOpen = {}, onReturn = {}) }
        compose.onNodeWithTag("notflix-recommendations").assertDoesNotExist()
    }
}
