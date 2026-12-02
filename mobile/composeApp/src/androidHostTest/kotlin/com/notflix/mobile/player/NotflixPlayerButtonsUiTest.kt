package com.notflix.mobile.player

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.notflix.mobile.appearance.LocalNotflixAppearance
import com.notflix.mobile.streams.NotflixProfileStorage
import com.nuvio.app.features.player.PlayerControlActions
import com.nuvio.app.features.player.PlayerLayoutMetrics
import com.nuvio.app.features.player.PlayerPlaybackSnapshot
import com.nuvio.app.features.player.PlayerResizeMode
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertTrue

/** The player's action row with the Notflix look: the chosen buttons, in the chosen order, with their text. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotflixPlayerButtonsUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun clearStorage() {
        compose.activity.getSharedPreferences("notflix_profile_1", 0).edit().clear().commit()
        NotflixProfileStorage.initialize(compose.activity)
    }

    private fun show(notflix: Boolean) {
        compose.setContent {
            CompositionLocalProvider(LocalNotflixAppearance provides notflix) {
                PlayerControlActions(
                    playbackSnapshot = PlayerPlaybackSnapshot(isLoading = false, durationMs = 60_000),
                    displayedPositionMs = 0,
                    showRemainingTime = false,
                    onRuntimeClick = {},
                    metrics = PlayerLayoutMetrics.fromWidth(400.dp),
                    resizeMode = PlayerResizeMode.Fit,
                    onSubtitleClick = {},
                    onAudioClick = {},
                    onSourcesClick = {},
                    onEpisodesClick = {},
                    onChaptersClick = null,
                    onNextEpisodeClick = {},
                    onSpeedClick = {},
                    onResizeModeClick = {},
                    onVideoSettingsClick = null,
                    onOpenInExternalPlayer = null,
                    onStreamInfoClick = {},
                    onSubmitIntroClick = null,
                    onInteraction = {},
                )
            }
        }
    }

    private fun left(text: String) = compose.onNodeWithText(text).getBoundsInRoot().left

    @Test
    fun the_chosen_buttons_appear_in_the_chosen_order_with_their_text_and_the_rest_wait_behind_more() {
        // Includes "sharpen", a TV-only button: it stays in the saved list and is simply not drawn.
        NotflixPlayerButtonsRepository.save(listOf("speed", "sources", "sharpen", "audio_subtitles"), profileId = 1)
        show(notflix = true)
        compose.onNodeWithText("Playback speed 1x").assertIsDisplayed()
        compose.onNodeWithText("Sources").assertIsDisplayed()
        compose.onNodeWithText("Subtitles").assertIsDisplayed()
        compose.onNodeWithText("Audio").assertIsDisplayed()
        assertTrue(left("Playback speed 1x") < left("Sources"))
        assertTrue(left("Sources") < left("Subtitles"))
        assertTrue(left("Subtitles") < left("Audio"))
        // Not chosen: hidden until More is pressed.
        compose.onNodeWithText("Episodes").assertDoesNotExist()
        compose.onNodeWithText("More controls").performScrollTo().performClick()
        compose.onNodeWithText("Episodes").assertExists()
    }

    @Test
    fun with_the_nuvio_appearance_the_row_is_the_original_icon_row() {
        NotflixPlayerButtonsRepository.save(listOf("speed"), profileId = 1)
        show(notflix = false)
        // No text under the icons; the descriptions are only accessibility labels.
        compose.onNodeWithText("Playback speed 1x").assertDoesNotExist()
    }
}
