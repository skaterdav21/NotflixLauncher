package com.nuvio.tv.ui.screens.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.request.allowHardware
import com.nuvio.tv.LocalContentFocusRequester
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.livetv.home.SavedCard
import com.nuvio.tv.livetv.home.SavedHomeIds
import com.nuvio.tv.music.MusicBackdrop
import com.nuvio.tv.ui.testing.asTelevision
import com.nuvio.tv.ui.testing.assertNothingCutOff
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.StableList
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

/** Home's Music rows with an artist's picture behind them: every tile is in full view when highlighted. */
@OptIn(DelicateCoilApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeMusicTilesLayoutTest {
    @get:Rule val compose = createComposeRule()

    private val remote = object : InputModeManager {
        override val inputMode = InputMode.Keyboard
        override fun requestInputMode(inputMode: InputMode) = true
    }

    private fun file(name: String, bitmap: Bitmap): String {
        val file = File.createTempFile(name, ".png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
        // Robolectric's graphics look up Java's classes at the first file read. On a picture loader's thread that can fail,
        // which ends the whole test process, so the first read is done here.
        file.inputStream().use { BitmapFactory.decodeFileDescriptor(it.fd) }
        return "file://${file.path}"
    }

    private fun picture(width: Int, height: Int, color: Int) = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { Canvas(this).drawColor(color) }

    private fun row(index: Int, title: String): HeroCarouselRow {
        val cover = file("cover", picture(544, 544, Color.rgb(200, 90, 60)))
        val artist = file("artist", MusicBackdrop.draw(picture(1280, 720, Color.rgb(60, 140, 200))))
        val cards = (1..9).map {
            SavedCard(
                id = SavedHomeIds.musicQueue("$index/$it"), name = if (it == 1) "The Longest Song Title Anyone Has Ever Recorded, Live At The Royal Albert Hall" else "Song $it",
                series = false, poster = cover, background = artist, description = "An Orchestra With A Very Long Name", shape = PosterShape.SQUARE
            ).toMeta(false)
        }
        val catalog = CatalogRow(SavedHomeIds.MUSIC_ADDON, "Music", "", "music$index", title, ContentType.MOVIE, items = cards, hasMore = false)
        return HeroCarouselRow("music$index", title, index, StableList(cards.map { buildCatalogItem(it, catalog, useLandscapePosters = false, occurrence = 0) }))
    }

    private fun settle() {
        compose.mainClock.autoAdvance = false
        repeat(10) { Thread.sleep(20); compose.mainClock.advanceTimeBy(150); ShadowLooper.idleMainLooper() }
    }

    @Test
    fun `music rows on Home`() {
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(ApplicationProvider.getApplicationContext<Context>()).allowHardware(false).build())
        val rows = StableList(listOf(row(0, "Your Music"), row(1, "Liked Songs")))
        asTelevision()
        compose.setContent {
            NuvioTheme {
                CompositionLocalProvider(LocalInputModeManager provides remote, LocalContentFocusRequester provides remember { FocusRequester() }) {
                    ModernHomeContent(
                        uiState = HomeUiState(isLoading = false),
                        modernPresentation = ModernHomePresentationState(rows, buildCarouselRowLookups(rows.list)),
                        focusState = HomeScreenFocusState(),
                        enrichingItemId = mutableStateOf(null),
                        enrichedPreviews = mutableStateOf(emptyMap()),
                        failedEnrichmentIds = mutableStateOf(emptySet()),
                        onNavigateToDetail = { _, _, _ -> },
                        onContinueWatchingClick = {},
                        onRequestTrailerPreview = { _, _, _, _ -> },
                        onLoadMoreCatalog = { _, _, _ -> },
                        onRemoveContinueWatching = { _, _, _, _ -> },
                        onSaveFocusState = { _, _, _, _, _, _, _, _ -> }
                    )
                }
            }
        }
        settle()
        compose.assertNothingCutOff { settle() }
    }
}
