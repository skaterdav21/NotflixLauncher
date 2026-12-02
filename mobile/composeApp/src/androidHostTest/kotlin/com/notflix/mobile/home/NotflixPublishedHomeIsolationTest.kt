package com.notflix.mobile.home

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.notflix.mobile.ReviewProfileFixture
import com.notflix.mobile.appearance.LocalNotflixAppearance
import com.notflix.mobile.calendar.NotflixCalendarScreen
import com.notflix.mobile.library.NotflixMyNotflixContent
import com.notflix.mobile.shell.NotflixFullScreenHost
import com.notflix.mobile.streams.NotflixProfileStorage
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import java.time.LocalDate
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotflixPublishedHomeIsolationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var profiles: ReviewProfileFixture
    @Before fun setUp() {
        profiles = ReviewProfileFixture().also { it.select(1) }
        NotflixProfileStorage.initialize(compose.activity)
    }
    @After fun tearDown() {
        com.notflix.mobile.library.NotflixMyNotflixState.clear()
        com.notflix.mobile.calendar.NotflixCalendarState.clear()
        profiles.close()
    }

    private fun fromProfileOne(upcoming: Boolean = false) = ContinueWatchingItem(
        parentMetaId = "review", parentMetaType = "series", videoId = "review:1:1",
        title = "From profile one", subtitle = "", imageUrl = null,
        seasonNumber = 1, episodeNumber = 1, resumePositionMs = 1_000,
        durationMs = 100_000, progressFraction = 0.01f, isNextUp = upcoming,
        released = LocalDate.parse(CurrentDateProvider.todayIsoDate()).plusDays(1).toString(),
    )

    private fun showThenSwitch(calendar: Boolean) {
        var showHome by mutableStateOf(true)
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalNotflixAppearance provides true) {
                    if (showHome) NotflixHomeContent(
                        heroItems = emptyList(), sections = emptyList(),
                        continueWatching = listOf(fromProfileOne()), isLoading = false,
                        maxWidth = 400.dp, maxHeight = 800.dp, onPosterClick = null,
                        onPosterLongClick = null, onCatalogClick = null,
                        onContinueWatchingClick = null, onContinueWatchingLongPress = null,
                        upcoming = listOf(fromProfileOne(upcoming = true)),
                    ) else if (calendar) NotflixCalendarScreen(onOpen = null, onBack = {})
                    else NotflixMyNotflixContent(emptyList(), null, null)
                    NotflixFullScreenHost()
                }
            }
        }
        compose.runOnIdle { profiles.select(2); showHome = false }
        compose.onNodeWithText("From profile one").assertDoesNotExist()
    }

    @Test fun my_notflix_never_reuses_another_profiles_published_resume_row() = showThenSwitch(calendar = false)
    @Test fun the_calendar_never_reuses_another_profiles_published_upcoming_row() = showThenSwitch(calendar = true)
}
