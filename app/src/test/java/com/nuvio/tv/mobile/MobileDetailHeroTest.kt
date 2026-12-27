package com.nuvio.tv.mobile

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.request.ImageRequest
import coil3.request.allowHardware
import com.nuvio.tv.core.tracking.TrackingProviderId
import com.nuvio.tv.core.tracking.TrackingRatingState
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.DiscoverProfile
import com.nuvio.tv.domain.model.MDBListRatings
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.NextToWatch
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.ui.components.MetaDetailsSkeleton
import com.nuvio.tv.ui.discover.DiscoverRatingViewModel
import com.nuvio.tv.ui.screens.detail.BackdropLayer
import com.nuvio.tv.ui.screens.detail.HeroContentSection
import com.nuvio.tv.ui.testing.TabletPill
import com.nuvio.tv.ui.theme.NuvioTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The top of a title's page on an upright phone: its picture, and the name, buttons and facts under it. */
@OptIn(DelicateCoilApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h924dp-port-xhdpi", application = android.app.Application::class)
class MobileDetailHeroTest {
    @get:Rule(order = 1) val compose = createComposeRule()
    @get:Rule(order = 0) val touch = TabletPill(byFinger = true)

    @Before fun touchscreen() = touch.touch()

    private val art = File.createTempFile("art", ".png").let { file ->
        Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF35607A.toInt()) }.let { bmp -> file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) } }
        "file://${file.path}"
    }

    private fun title(series: Boolean) = Meta(
        id = "tt1", type = if (series) ContentType.SERIES else ContentType.MOVIE, name = if (series) "Legacies" else "The Shop Around the Corner", poster = null, posterShape = PosterShape.POSTER,
        background = art, logo = null, description = "In a place where young witches, vampires, and werewolves are nurtured to be their best selves in spite of their worst impulses, Klaus Mikaelson's daughter comes into her own. ".repeat(3),
        releaseInfo = if (series) "2018-2022" else "1940", status = if (series) "Returning Series" else "Released", imdbRating = 7.4f, genres = listOf("Adventure", "Fantasy", "Drama", "Horror"), runtime = "1h 39m",
        director = listOf("Julie Plec", "Brett Matthews"), cast = emptyList(), videos = emptyList(), ageRating = "TV-14", country = "United States of America", awards = null, language = "en", links = emptyList()
    )

    private val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }.also { owner ->
        val rate = mockk<DiscoverRatingViewModel>(relaxed = true).also { every { it.profile } returns MutableStateFlow(DiscoverProfile()) }
        ViewModelProvider(owner, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T = rate as T
        })[DiscoverRatingViewModel::class.java]
    }

    private fun settle(times: Int = 14) = repeat(times) { compose.mainClock.advanceTimeBy(100); Thread.sleep(25); compose.waitForIdle() }

    private fun open(series: Boolean, loading: Boolean = false) {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).allowHardware(false).coroutineContext(Dispatchers.Main.immediate).build())
        val picture = ImageRequest.Builder(context).data(art).build()
        val shade = Bitmap.createBitmap(8, 2, Bitmap.Config.ARGB_8888).asImageBitmap()
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NuvioTheme { CompositionLocalProvider(LocalViewModelStoreOwner provides owner) { Box(Modifier.fillMaxSize().background(NuvioTheme.colors.Background)) {
                if (loading) {
                    MobileDetailPicture(picture)
                    MobileDetailShade()
                    MetaDetailsSkeleton(backdropAware = true)
                    return@Box
                }
                val list = rememberLazyListState()
                BackdropLayer(
                    backdropRequest = picture, trailerUrl = null, trailerAudioUrl = null, isTrailerPlaying = false, isBackgroundTrailerPlaying = false, pauseBackgroundTrailerOnScroll = false,
                    showTrailerControls = false, trailerSeekToken = 0, trailerSeekDeltaMs = 0, onTrailerControlKey = { _, _, _ -> false }, onTrailerProgressChanged = { _, _ -> }, onTrailerEnded = {},
                    isScrolledPastHero = false, pageScroll = { if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset else 9999 }, leftGradient = shade, bottomGradient = shade
                )
                LazyColumn(Modifier.fillMaxSize(), list) {
                    item {
                        HeroContentSection(
                            meta = title(series), nextEpisode = null, nextToWatch = NextToWatch(null, true, null, 1, 3, if (series) "Resume S1E3" else "Resume"), onPlayClick = {}, onDownloadMovie = {}, isInLibrary = false, onToggleLibrary = {}, onLibraryLongPress = {},
                            isMovieWatched = false, isMovieWatchedPending = false, onToggleMovieWatched = {}, ratingState = TrackingRatingState(TrackingProviderId.TRAKT, 8.5), trailerAvailable = true,
                            showRandomEpisodeButton = series, tmdbRating = 7.9f,
                            mdbListRatings = MDBListRatings(trakt = 78.0, imdb = 7.4, tmdb = 7.9, letterboxd = 3.9, tomatoes = 91.0, audience = 88.0, metacritic = 74.0, mal = 8.0)
                        )
                    }
                    item { Box(Modifier.height(900.dp)) }
                }
                if (list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset <= 200) MobileBackArrow({}, Modifier.align(Alignment.TopStart))
            } } }
        }
        settle()
    }

    private fun at(text: String): DpRect = compose.onNodeWithText(text, substring = true).getUnclippedBoundsInRoot()

    private fun check(name: String, wide: Float) {
        open(series = false)
        touch.picture(compose, "$name-movie")
        // The name is long enough to wrap; the lines under it stay in order, in the middle, and on the page.
        val play = at("Resume")
        val lines = listOf(at("The Shop Around"), at("1940"), play, at("Library"), at("In a place where"))
        lines.zipWithNext { above, below -> assertTrue("$above is over $below", below.top >= above.bottom - 1.dp) }
        lines.forEach { assertTrue("$it", it.left >= 0.dp && it.right <= wide.dp) }
        listOf(lines[0], lines[1], play).forEach { assertEquals(wide / 2, (it.left + it.right).value / 2, 2f) }
        val before = lines[0].top
        compose.onRoot().performTouchInput { down(Offset(wide, 1000f)); repeat(8) { moveBy(Offset(0f, -30f), 100) }; up() }
        settle()
        assertTrue(at("The Shop Around").top < before)
        touch.picture(compose, "$name-scrolled")
    }

    @Test fun `the name stands at the foot of the picture with everything under it`() = check("phone", 411f)

    @Test
    @Config(qualifiers = "w360dp-h640dp-port-xhdpi")
    fun `on a small phone`() = check("small", 360f)

    @Test
    @Config(qualifiers = "sw800dp-w800dp-h1280dp-port-xhdpi")
    fun `on a tablet held upright`() = check("tablet", 800f)

    @Test
    fun `four buttons under Play, and the rest behind More`() {
        open(series = true)
        touch.picture(compose, "phone-series")
        assertTrue(at("More").right <= 411.dp)
        compose.onNodeWithText("Shuffle").assertDoesNotExist()
        compose.onNodeWithText("More").performClick()
        settle(20)
        touch.picture(compose, "phone-more")
        compose.onNodeWithText("Shuffle").assertExists()
        compose.onNodeWithText("Trailer", substring = true, ignoreCase = true).assertExists()
    }

    @Test
    fun `while it loads the bars stand where the page will be`() {
        open(series = true, loading = true)
        touch.picture(compose, "phone-loading")
    }
}
