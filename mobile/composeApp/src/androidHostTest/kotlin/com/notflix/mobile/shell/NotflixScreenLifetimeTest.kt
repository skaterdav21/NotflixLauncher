package com.notflix.mobile.shell

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithContentDescription
import com.notflix.mobile.ReviewProfileFixture
import com.notflix.mobile.streams.NotflixStreamPriorityRepository
import com.notflix.mobile.streams.StreamAutoPlayPriorityConfig
import kotlin.test.assertEquals
import com.notflix.mobile.appearance.LocalNotflixAppearance
import com.notflix.mobile.settings.NotflixPriorityDialog
import com.notflix.mobile.streams.NotflixProfileStorage
import com.nuvio.app.features.profiles.ProfileRepository
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotflixScreenLifetimeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Before fun setUp() {
        compose.activity.getSharedPreferences("notflix_profile_${ProfileRepository.activeProfileId}", 0).edit().clear().commit()
        NotflixProfileStorage.initialize(compose.activity)
        NotflixNavigationActions.openPreview = null
    }

    @After fun tearDown() {
        NotflixOpenScreens.closeAll()
        NotflixFullScreens.open.clear()
        NotflixNavigationActions.openPreview = null
    }

    @Test fun leaving_the_navigation_host_releases_its_callbacks() {
        var mounted by mutableStateOf(true)
        compose.setContent { if (mounted) NotflixOpenPreviewHook { } }
        compose.runOnIdle { mounted = false }
        compose.runOnIdle { assertNull(NotflixNavigationActions.openPreview) }
    }

    @Test fun unfinished_priority_edits_survive_rebuilding_the_settings_pane() {
        var layout by mutableIntStateOf(0)
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalNotflixAppearance provides true) {
                    if (layout == 0) Box { NotflixPriorityDialog(listOf("Review add-on")) {} }
                    else Column { NotflixPriorityDialog(listOf("Review add-on")) {} }
                    NotflixFullScreenHost()
                }
            }
        }
        compose.onNodeWithText("Review add-on").performClick()
        compose.onNodeWithText("1. Review add-on").assertExists()
        compose.runOnIdle { layout = 1 }
        compose.onNodeWithText("1. Review add-on").assertExists()
    }

    @Test fun changing_profiles_discards_the_old_draft_and_back_saves_only_the_new_profiles_edits() {
        val profiles = ReviewProfileFixture().also { it.select(1) }
        try {
            NotflixStreamPriorityRepository.save(StreamAutoPlayPriorityConfig(addons = listOf("Profile two")), profileId = 2)
            var open by mutableStateOf(true)
            compose.setContent {
                MaterialTheme {
                    if (open) NotflixPriorityDialog(listOf("Review add-on")) { open = false }
                    NotflixFullScreenHost()
                }
            }
            compose.onNodeWithText("Review add-on").performClick()
            compose.runOnIdle { profiles.select(2) }
            compose.onNodeWithText("1. Profile two").assertExists()
            compose.onNodeWithText("1. Review add-on").assertDoesNotExist()
            compose.onNodeWithContentDescription("Back").performClick()
            compose.runOnIdle {
                assertEquals(emptyList(), NotflixStreamPriorityRepository.config(profileId = 1).addons)
                assertEquals(listOf("Profile two"), NotflixStreamPriorityRepository.config(profileId = 2).addons)
            }
        } finally {
            profiles.close()
        }
    }
}
