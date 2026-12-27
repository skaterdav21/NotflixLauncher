package com.nuvio.tv.livetv.ondemand

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.livetv.mui.MuiTheme
import com.nuvio.tv.ui.components.LocalPageCards
import com.nuvio.tv.ui.components.PageCardStyle
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MuiTidyCardsTest {
    @get:Rule val compose = createComposeRule()

    private fun card(name: String) = MetaPreview(name, ContentType.MOVIE, name = name, poster = null, posterShape = PosterShape.POSTER, background = null, logo = null, description = null, releaseInfo = null, imdbRating = null, genres = emptyList())

    @Composable
    private fun Page(style: PageCardStyle?) = NuvioTheme { MuiTheme { CompositionLocalProvider(LocalPageCards provides style) {
        MuiTidyBody(
            rows = listOf(CatalogRow("a", "a", "a", "c", "Trending", ContentType.MOVIE, items = listOf(card("One"), card("Two")), hasMore = false)),
            collections = emptyList(), showLabels = false, isWatched = { it.name == "Two" }, folderCount = { null }, contentFocus = FocusRequester(),
            onOpen = {}, onLong = {}, onCardFocus = {}, onSeeAll = {}, onLoadMore = {}, onFolder = { _, _ -> }, onFolderLong = null,
        )
    } } }

    private fun step(): Float {
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
        fun left(name: String) = compose.onNodeWithText(name, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.x
        return left("Two") - left("One")
    }

    @Test
    fun `the page's own card size makes the posters bigger, and Home's leaves them`() {
        var style by mutableStateOf<PageCardStyle?>(null)
        compose.setContent { Page(style) }
        val usual = step()
        style = PageCardStyle(200, 12, ownWidth = false)
        assertEquals(usual, step(), 0.5f)
        style = PageCardStyle(189, 12, ownWidth = true) // Half as wide again as the usual 126
        assertEquals(132f * 0.5f * 2f, step() - usual, 2f)
    }
}
