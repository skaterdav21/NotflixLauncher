package com.nuvio.tv.livetv.ondemand

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavController
import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Continue Watching and your provider's copies. The player says what each title is played from
 * ([played]), and with "Play Straight from My Provider" on, a title last played from On Demand
 * resumes that copy straight away. The saved progress itself is unchanged (it syncs to your account).
 */
object OnDemandResume {
    private const val TAG = "OnDemand"
    /** A provider that hasn't answered by then: the usual source list opens instead. */
    private const val WAIT_MS = 8_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var lastNoted: String? = null

    private fun entry(context: Context) =
        EntryPointAccessors.fromApplication(context.applicationContext, OnDemandEntryPoint::class.java)

    /** Called as the player saves its place: [url] is what plays for [contentId]. */
    fun played(context: Context, contentId: String, type: String, url: String, addonName: String?) {
        // A provider title's own id already names its copy.
        if (VodHomeIds.uidOf(contentId) != null) return
        val uid = OnDemandStreams.copyUid(url)
        // An On Demand link not known here (the app was restarted), or a saved file: says nothing new.
        if (uid == null && (addonName == OnDemandStreams.GROUP_NAME || !url.startsWith("http", ignoreCase = true))) return
        val note = "$contentId|$uid"
        if (note == lastNoted) return
        lastNoted = note
        scope.launch {
            runCatching { entry(context).let { it.onDemandRepository().notePlayed(it.tmdbService(), contentId, type, uid) } }
                .onFailure { Log.w(TAG, "What was played couldn't be remembered: ${it.javaClass.simpleName}") }
        }
    }

    /** The copy to resume, ready to play, or null to open the usual source list. */
    suspend fun resolve(context: Context, contentId: String, type: String, season: Int?, episode: Int?): OnDemandPlay.Resolved? {
        // A series without its episode can't be resumed: the list sorts it out.
        if (type.equals(VodKind.SERIES.key, ignoreCase = true) && (season == null || episode == null)) return null
        // In its own scope: a slow provider can't hold the screen past the wait.
        val work = scope.async {
            runCatching {
                val entry = entry(context)
                entry.onDemandRepository().resumeItem(entry.tmdbService(), contentId, type, season)?.let { item ->
                    OnDemandPlay.resolve(context, item.uid, season, episode, preferDownload = true)
                        .also { if (it == null) Log.w(TAG, "Continue Watching: the On Demand copy's link or episode list failed") }
                }
            }.onFailure { Log.w(TAG, "Continue Watching: the On Demand copy couldn't be resumed: ${it.javaClass.simpleName}") }.getOrNull()
        }
        return withTimeoutOrNull(WAIT_MS) { work.await() }
    }
}

/**
 * Home's OK on a Continue Watching card, in every layout: resumes the provider copy it was played
 * from, or runs otherwise (at once when "Play Straight from My Provider" is off).
 */
@Composable
internal fun rememberOnDemandResume(
    navController: NavController
): (item: ContinueWatchingItem, startFromBeginning: Boolean, otherwise: () -> Unit) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember(navController, context, scope) {
        var opening = false
        val resume: (ContinueWatchingItem, Boolean, () -> Unit) -> Unit = resume@{ item, startFromBeginning, otherwise ->
            if (opening) return@resume
            val at = ResumePoint.of(item)
            if (!OnDemandStreams.resumeDirect || at == null) {
                otherwise()
                return@resume
            }
            opening = true
            scope.launch {
                try {
                    val copy = OnDemandResume.resolve(context, at.contentId, at.type, at.season, at.episode)
                    // Something else was opened meanwhile.
                    if (navController.currentDestination?.route != Screen.Home.route) return@launch
                    if (copy == null) otherwise() else navController.navigate(at.playerRoute(copy, startFromBeginning))
                } finally {
                    opening = false
                }
            }
        }
        resume
    }
}

/** What a Continue Watching card plays. */
private class ResumePoint(
    val contentId: String, val type: String, val name: String, val poster: String?, val backdrop: String?, val logo: String?,
    val videoId: String, val season: Int?, val episode: Int?, val episodeTitle: String?, val language: String?
) {
    fun playerRoute(copy: OnDemandPlay.Resolved, startFromBeginning: Boolean): String = Screen.Player.createRoute(
        streamUrl = copy.url,
        title = copy.title,
        contentId = contentId,
        contentType = type,
        contentName = name,
        poster = poster ?: copy.poster,
        backdrop = backdrop,
        logo = logo,
        videoId = videoId.ifBlank { contentId },
        season = season,
        episode = episode,
        episodeTitle = episodeTitle,
        addonName = OnDemandStreams.GROUP_NAME,
        bingeGroup = OnDemandStreams.BINGE_GROUP,
        returnToDetailOnBack = type.equals("series", ignoreCase = true) && VodHomeIds.uidOf(contentId) == null,
        returnToHomeOnBack = true,
        startFromBeginning = startFromBeginning,
        contentLanguage = language
    )

    companion object {
        /** Null for an episode that hasn't aired. */
        fun of(item: ContinueWatchingItem): ResumePoint? = when (item) {
            is ContinueWatchingItem.InProgress -> item.progress.let { p ->
                ResumePoint(p.contentId, p.contentType, p.name, p.poster, p.backdrop, p.logo, p.videoId, p.season, p.episode, p.episodeTitle, item.contentLanguage)
            }
            is ContinueWatchingItem.NextUp -> item.info.takeIf { it.hasAired }?.let { n ->
                ResumePoint(n.contentId, n.contentType, n.name, n.poster, n.backdrop, n.logo, n.videoId, n.season, n.episode, n.episodeTitle, n.contentLanguage)
            }
        }
    }
}
