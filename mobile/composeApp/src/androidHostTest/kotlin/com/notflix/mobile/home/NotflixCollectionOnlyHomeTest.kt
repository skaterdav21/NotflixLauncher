package com.notflix.mobile.home

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.notflix.mobile.appearance.LocalNotflixAppearance
import com.notflix.mobile.streams.NotflixProfileStorage
import com.nuvio.app.features.collection.Collection
import com.nuvio.app.features.collection.CollectionFolder
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotflixCollectionOnlyHomeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @Before fun setUp() { NotflixProfileStorage.initialize(compose.activity) }

    @Test fun a_home_with_collections_and_no_catalog_rows_is_not_empty() {
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalNotflixAppearance provides true) {
                    NotflixHomeContent(
                        heroItems = emptyList(), sections = emptyList(), continueWatching = emptyList(),
                        isLoading = false, maxWidth = 400.dp, maxHeight = 800.dp,
                        onPosterClick = null, onPosterLongClick = null, onCatalogClick = null,
                        onContinueWatchingClick = null, onContinueWatchingLongPress = null,
                        collections = listOf(0 to Collection("review-only", "Review collection", folders = listOf(CollectionFolder("folder", "Review folder")))),
                    )
                }
            }
        }
        compose.onNodeWithTag("notflix-collection-review-only").assertExists()
    }
}
