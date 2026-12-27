package com.nuvio.tv.ui.screens.detail

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.ContinueWatchingCardStyle
import com.nuvio.tv.domain.model.EpisodeShuffleSettings
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.ui.components.ContinueWatchingCard
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem
import com.nuvio.tv.ui.screens.home.NextUpInfo
import com.nuvio.tv.ui.theme.NuvioTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EpisodeShuffleTvTest {
    @get:Rule val compose = createComposeRule()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val videos = (1..4).map { Video("fixture:1:$it", "Episode $it", "2020-01-01", null,
        season = 1, episode = it, overview = "An episode used to check shuffle playback on a TV remote.") }
    private val meta = Meta(
        id = "fixture", type = ContentType.SERIES, name = "Shuffle test series", poster = null,
        posterShape = PosterShape.POSTER, background = null, logo = null, description = "TV playback controls",
        releaseInfo = "2020", imdbRating = null, genres = emptyList(), runtime = null,
        director = emptyList(), cast = emptyList(), videos = videos, country = null,
        awards = null, language = null, links = emptyList()
    )

    @Test
    fun theSameButtonStopsShuffleAndThenOffersShuffleAgain() {
        var settings by mutableStateOf(EpisodeShuffleSettings(true, false))
        var stops = 0
        var opens = 0
        setContent {
            HeroContentSection(meta, null, null, nextToWatch = null, onPlayClick = {}, isInLibrary = false,
                onToggleLibrary = {}, onLibraryLongPress = {}, isMovieWatched = false,
                isMovieWatchedPending = false, onToggleMovieWatched = {}, showRandomEpisodeButton = true,
                episodeShuffle = settings, onRandomEpisodeClick = {
                    if (settings.enabled) { settings = settings.copy(enabled = false); stops++ } else opens++
                })
        }
        compose.onNodeWithText("Stop shuffle").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        capture("shuffle-detail-controls")
        val down = SystemClock.uptimeMillis()
        instrumentation.sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0))
        instrumentation.sendKeySync(KeyEvent(down, SystemClock.uptimeMillis(), KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 1))
        instrumentation.sendKeySync(KeyEvent(down, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0))
        compose.onNodeWithText("Shuffle").assertIsFocused().assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, stops); assertEquals(0, opens) }
        capture("shuffle-controls-off")
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_MENU)
        compose.runOnIdle { assertEquals(1, stops); assertEquals(0, opens) }
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.runOnIdle { assertEquals(1, opens) }
    }

    @Test
    fun shuffleBadgeAppearsInEveryCardStyleAndClickKeepsTheEpisode() {
        var played: String? = null
        val item = ContinueWatchingItem.NextUp(NextUpInfo(
            "fixture", "series", "Shuffle test series", null, null, null, "fixture:1:3", 1, 3,
            "Episode 3", thumbnail = null, lastWatched = 100, sortTimestamp = 100
        ), shufflePlayback = true)
        setContent {
            Row(Modifier.padding(24.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                for (style in ContinueWatchingCardStyle.entries) {
                    ContinueWatchingCard(item, { played = item.info.videoId }, {},
                        modifier = Modifier.testTag(style.name), cardWidth = 240.dp,
                        imageHeight = 135.dp, cardStyle = style)
                }
            }
        }
        compose.onAllNodesWithContentDescription("Episode shuffle enabled", useUnmergedTree = true)
            .assertCountEquals(ContinueWatchingCardStyle.entries.size)
        compose.onNodeWithTag(ContinueWatchingCardStyle.WIDE.name)
            .performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.runOnIdle { assertEquals(item.info.videoId, played) }
        capture("shuffle-home-cards")
    }

    @Test
    fun notflixDownloadIsReachableFromPlayWithTheRemote() {
        var downloads = 0
        val play = androidx.compose.ui.focus.FocusRequester()
        setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                com.nuvio.tv.ui.appearance.LocalNotflixPresentation provides
                    com.nuvio.tv.ui.appearance.NotflixPresentation(active = true)
            ) {
                HeroContentSection(meta, null, null, onPlayClick = {}, onDownload = { downloads++ },
                    isInLibrary = false, onToggleLibrary = {}, onLibraryLongPress = {},
                    isMovieWatched = false, isMovieWatchedPending = false, onToggleMovieWatched = {},
                    playButtonFocusRequester = play)
            }
        }
        compose.onNodeWithText("Download").assertIsDisplayed()
        compose.runOnIdle { play.requestFocus() }
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithText("Download").assertIsFocused()
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.runOnIdle { assertEquals(1, downloads) }
    }

    private fun setContent(content: @Composable () -> Unit) {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxSize().background(NuvioTheme.colors.Background)) { content() }
            }
        }
    }

    private fun previewEpisode(): Video = videos.single {
        compose.onAllNodesWithText(it.title).fetchSemanticsNodes().isNotEmpty()
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        val directory = instrumentation.targetContext.getExternalFilesDir(null)!!
        File(directory, "$name.png").outputStream().use {
            instrumentation.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
