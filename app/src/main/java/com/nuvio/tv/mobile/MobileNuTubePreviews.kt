package com.nuvio.tv.mobile

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.core.performance.PerformanceMode
import com.nuvio.tv.ui.screens.settings.MemoryBudget
import com.nuvio.tv.ui.screens.settings.PanelSwitch
import com.nuvio.tv.ui.screens.settings.SettingsToggleRow
import com.nuvio.tv.youtube.NuTubeBackground
import com.nuvio.tv.youtube.PhoneEntry
import com.nuvio.tv.youtube.YouTubeViewModel
import com.nuvio.tv.youtube.YtKind

/**
 * Preview While Scrolling: in nuTube on an upright phone the video in view plays without sound, as in the YouTube app.
 * Never on mobile data. On unless switched off, except on a device with little memory.
 */
internal object NuTubePhonePreviews {
    private var changes by mutableIntStateOf(0)
    private fun store(context: Context) = context.getSharedPreferences("nutube_phone_previews", Context.MODE_PRIVATE)

    fun on(context: Context): Boolean {
        changes // read, so a page showing the setting follows it
        return store(context).getBoolean("on", !(PerformanceMode.smallBox || MemoryBudget.isLowRamTier))
    }

    fun set(context: Context, on: Boolean) { store(context).edit().putBoolean("on", on).apply(); changes++ }
}

/** The setting's row on Settings › nuTube. */
@Composable
internal fun NuTubePhonePreviewsRow() {
    val context = LocalContext.current
    val on = NuTubePhonePreviews.on(context)
    SettingsToggleRow(stringResource(R.string.nutube_phone_previews), stringResource(R.string.nutube_phone_previews_sub), checked = on, onToggle = { NuTubePhonePreviews.set(context, !on) })
}

/** The same in nuTube's own quick settings. */
@Composable
internal fun NuTubePhonePreviewsSwitch() {
    val context = LocalContext.current
    val on = NuTubePhonePreviews.on(context)
    PanelSwitch(stringResource(R.string.nutube_phone_previews), on) { NuTubePhonePreviews.set(context, !on) }
}

/** A video's picture on the page, from [top] to [bottom] in pixels. */
internal class PreviewSpot(val key: Any, val top: Int, val bottom: Int)

/**
 * Which video previews in a view [height] pixels high: the one that does already while enough of it is in view, else,
 * once the page stands still, the first whose whole picture shows.
 */
internal fun previewPick(spots: List<PreviewSpot>, height: Int, now: Any?, moving: Boolean): Any? {
    spots.firstOrNull { it.key == now }?.let { spot ->
        val shown = minOf(spot.bottom, height) - maxOf(spot.top, 0)
        if (shown >= (spot.bottom - spot.top) * (if (moving) 0.5f else 0.99f)) return now
    }
    return if (moving) null else spots.firstOrNull { it.top >= 0 && it.bottom <= height }?.key
}

/** The key of the entry that previews now; null for none. */
@Composable
internal fun rememberPreviewKey(grid: LazyGridState, entries: List<PhoneEntry>, viewModel: YouTubeViewModel): State<Any?> {
    val context = LocalContext.current
    val key = remember { mutableStateOf<Any?>(null) }
    // Not beside a video in the small window, nor under a Short or the comments.
    val small by NuTubeBackground.videoId.collectAsState()
    val short by viewModel.short.collectAsState()
    val comments by viewModel.commentsOf.collectAsState()
    val may = NuTubePhonePreviews.on(context) && small == null && short == null && comments == null
    val videos by rememberUpdatedState(remember(entries) {
        entries.filter { it is PhoneEntry.Video && !it.small && it.item.kind == YtKind.VIDEO }.mapTo(HashSet<Any>()) { it.key }
    })
    LaunchedEffect(grid, may) {
        if (!may) { key.value = null; return@LaunchedEffect }
        snapshotFlow {
            val page = grid.layoutInfo
            val spots = page.visibleItemsInfo.filter { it.key in videos }.map { PreviewSpot(it.key, it.offset.y, it.offset.y + it.size.width * 9 / 16) }
            previewPick(spots, page.viewportEndOffset - page.afterContentPadding, key.value, grid.isScrollInProgress)
        }.collect { picked ->
            if (picked != key.value) key.value = picked?.takeIf { !onMobileData(context) }
        }
    }
    return key
}

private fun onMobileData(context: Context): Boolean =
    context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered != false
