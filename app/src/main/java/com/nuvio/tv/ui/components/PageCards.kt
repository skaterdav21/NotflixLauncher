package com.nuvio.tv.ui.components

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.livetv.ui.HomeCardSizeEntryPoint
import com.nuvio.tv.ui.navigation.Screen
import dagger.hilt.android.EntryPointAccessors
import org.json.JSONObject

/**
 * The pages that can have their own card size and corners (Settings › Layout › Poster Card). [sized] is false for
 * a page of rows, where only the corners show, and for nuTube, whose Card Size is in its own settings.
 */
internal enum class CardPage(val route: String, val sized: Boolean = true) {
    DISCOVER(Screen.Discover.route),
    SEARCH(Screen.Search.route),
    LIBRARY(Screen.Library.route),
    LIVE_TV(Screen.LiveTv.route, sized = false),
    SPORTS(Screen.Sports.route),
    CALENDAR(Screen.Calendar.route),
    ON_DEMAND(Screen.OnDemand.route),
    RECORDINGS(Screen.Recordings.route, sized = false),
    DOWNLOADS(Screen.DownloadsPage.route, sized = false),
    NUTUBE(Screen.YouTube.route, sized = false),
    MUSIC(Screen.Music.route),
}

/** A page's own poster width and corner radius in dp; null follows Home. */
@Immutable
internal data class OwnCards(val width: Int? = null, val radius: Int? = null)

/** Every page's own choices, kept as one setting. */
internal object PageCardChoices {
    fun decode(text: String?): Map<CardPage, OwnCards> = runCatching {
        val all = JSONObject(text ?: return emptyMap())
        CardPage.entries.mapNotNull { page ->
            val own = all.optJSONObject(page.name) ?: return@mapNotNull null
            page to OwnCards(own.optInt("width", 0).takeIf { it in 60..300 }, own.optInt("radius", -1).takeIf { it in 0..40 })
        }.toMap()
    }.getOrDefault(emptyMap())

    /** [text] with [page]'s choice replaced. Pages this version doesn't know stay as they are. */
    fun with(text: String?, page: CardPage, own: OwnCards): String {
        val all = runCatching { JSONObject(text ?: "{}") }.getOrDefault(JSONObject())
        all.remove(page.name)
        if (own != OwnCards()) all.put(page.name, JSONObject().apply {
            own.width?.let { put("width", it) }
            own.radius?.let { put("radius", it) }
        })
        return all.toString()
    }
}

/** What the page on screen draws its cards with: Home's choices with the page's own on top. */
@Immutable
internal data class PageCardStyle(val width: Int, val radius: Int, val ownWidth: Boolean)

/** Null outside the pages above (Home itself, Settings, a player). */
internal val LocalPageCards = compositionLocalOf<PageCardStyle?> { null }

/** Draws [content] with the card choices of the page at [route]; any other route is left as it is. */
@Composable
internal fun WithPageCards(route: String, content: @Composable () -> Unit) {
    val page = remember(route) { CardPage.entries.firstOrNull { it.route == route } }
    if (page == null) { content(); return }
    val context = LocalContext.current
    val layout = remember(context) {
        EntryPointAccessors.fromApplication(context.applicationContext, HomeCardSizeEntryPoint::class.java).layoutPreferences()
    }
    val width by layout.posterCardWidthDp.collectAsStateWithLifecycle(initialValue = HOME_POSTER_WIDTH)
    val radius by layout.posterCardCornerRadiusDp.collectAsStateWithLifecycle(initialValue = HOME_POSTER_RADIUS)
    val saved by layout.pageCards.collectAsStateWithLifecycle(initialValue = null)
    val style = remember(page, width, radius, saved) {
        val own = PageCardChoices.decode(saved)[page] ?: OwnCards()
        PageCardStyle(own.width ?: width, own.radius ?: radius, ownWidth = own.width != null)
    }
    CompositionLocalProvider(LocalPageCards provides style, content = content)
}

/** The poster width for the page on screen: its own, or [home]. */
@Composable
internal fun pageCardWidth(home: Int): Int = LocalPageCards.current?.width ?: home

/** The card corners for the page on screen: its own, or Home's; [elsewhere] outside those pages. */
@Composable
internal fun pageCorner(elsewhere: Dp): Dp = LocalPageCards.current?.radius?.dp ?: elsewhere

@Composable
internal fun pageCardShape(elsewhere: Dp): RoundedCornerShape = RoundedCornerShape(pageCorner(elsewhere))

/** How much bigger or smaller than usual a page's own size makes cards that are fitted to the screen; 1 without one. */
@Composable
internal fun pageCardScale(): Float = LocalPageCards.current?.takeIf { it.ownWidth }?.let { it.width / HOME_POSTER_WIDTH.toFloat() } ?: 1f

private const val HOME_POSTER_WIDTH = 126
private const val HOME_POSTER_RADIUS = 12
