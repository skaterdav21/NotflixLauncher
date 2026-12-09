package com.notflix.mobile.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.notflix.mobile.appearance.NotflixColors
import com.notflix.mobile.shell.NotflixFullScreen
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.components.formatOneDecimal
import com.nuvio.app.features.details.formatRuntimeForDisplay
import com.nuvio.app.features.home.HomeHeroMeta
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.home.withHeroMeta
import com.nuvio.app.features.watched.WatchedRepository
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.extras_quick_pick_animation
import nuvio.composeapp.generated.resources.extras_quick_pick_another
import nuvio.composeapp.generated.resources.extras_quick_pick_bedtime
import nuvio.composeapp.generated.resources.extras_quick_pick_details
import nuvio.composeapp.generated.resources.extras_quick_pick_empty
import nuvio.composeapp.generated.resources.extras_quick_pick_kids_title
import nuvio.composeapp.generated.resources.extras_quick_pick_my_list
import nuvio.composeapp.generated.resources.extras_quick_pick_play
import nuvio.composeapp.generated.resources.extras_quick_pick_short
import nuvio.composeapp.generated.resources.extras_quick_pick_surprise
import nuvio.composeapp.generated.resources.extras_quick_pick_title
import nuvio.composeapp.generated.resources.extras_quick_pick_top_rated
import org.jetbrains.compose.resources.stringResource

internal enum class MobileQuickPickFilter {
    SURPRISE,
    SHORT_MOVIE,
    TOP_RATED,
    MY_LIST_UNWATCHED,
    ANIMATION,
}

private val MOBILE_RUNTIME_REGEX = Regex("(\\d+)")
private const val QUICK_PICK_SAMPLE = 20
private const val QUICK_PICK_MY_LIST_LIMIT = 15
private const val QUICK_PICK_FAST_BATCH = 10
private const val QUICK_PICK_FETCH_CONCURRENCY = 6
private const val QUICK_PICK_ITEM_TIMEOUT_MS = 2_500L

internal fun filterMobileQuickPick(
    pool: List<MetaPreview>,
    myList: List<MetaPreview>,
    filter: MobileQuickPickFilter,
    isKids: Boolean,
): List<MetaPreview> {
    val base = (if (filter == MobileQuickPickFilter.MY_LIST_UNWATCHED) myList else pool)
        .asSequence()
        .distinctBy(MetaPreview::stableKey)
        .filterNot { item ->
            if (item.type.equals("movie", ignoreCase = true)) WatchedRepository.isWatched(item.id, item.type)
            else WatchedRepository.isFullyWatchedSeries(item.id, item.type)
        }
    return when (filter) {
        MobileQuickPickFilter.SURPRISE -> base.toList()
        MobileQuickPickFilter.SHORT_MOVIE -> {
            val maxMin = if (isKids) 90 else 100
            val matched = base.filter { item ->
                val mins = item.runtime?.let { MOBILE_RUNTIME_REGEX.find(it)?.groupValues?.getOrNull(1)?.toIntOrNull() }
                mins != null && mins in 30..maxMin
            }.toList()
            if (matched.isNotEmpty()) matched else base.filter { it.type.equals("movie", true) }.toList()
        }
        MobileQuickPickFilter.TOP_RATED -> {
            val rated = base.filter { (it.imdbRating?.toDoubleOrNull() ?: 0.0) >= 7.5 }
                .sortedByDescending { it.imdbRating?.toDoubleOrNull() ?: 0.0 }
                .toList()
            if (rated.isNotEmpty()) rated else base.sortedByDescending { it.imdbRating?.toDoubleOrNull() ?: 0.0 }.toList()
        }
        MobileQuickPickFilter.MY_LIST_UNWATCHED -> base.toList()
        MobileQuickPickFilter.ANIMATION -> {
            val anim = base.filter { item ->
                item.genres.any { g -> g.contains("anim", ignoreCase = true) || g.contains("famil", ignoreCase = true) }
            }.toList()
            if (anim.isNotEmpty()) anim else base.toList()
        }
    }
}

/** Zero-network instant Quick Pick ("¿Qué ver hoy?") full-screen modal for Mobile (Standard & Kids). */
@Composable
internal fun NotflixQuickPickScreen(
    pool: List<MetaPreview>,
    myList: List<MetaPreview>,
    isKids: Boolean,
    onPlay: (MetaPreview) -> Unit,
    onOpenDetails: (MetaPreview) -> Unit,
    onBack: () -> Unit,
) {
    val filters = remember(isKids) {
        if (isKids) {
            listOf(
                MobileQuickPickFilter.SURPRISE,
                MobileQuickPickFilter.SHORT_MOVIE,
                MobileQuickPickFilter.ANIMATION,
                MobileQuickPickFilter.MY_LIST_UNWATCHED,
            )
        } else {
            listOf(
                MobileQuickPickFilter.SURPRISE,
                MobileQuickPickFilter.SHORT_MOVIE,
                MobileQuickPickFilter.TOP_RATED,
                MobileQuickPickFilter.MY_LIST_UNWATCHED,
            )
        }
    }
    var selectedFilter by remember { mutableStateOf(MobileQuickPickFilter.SURPRISE) }
    var seed by remember { mutableIntStateOf(0) }
    val localeTag = Locale.current.toLanguageTag()
    val enriched = remember { mutableStateMapOf<String, MetaPreview>() }
    var batchEnriched by remember(pool, myList) { mutableStateOf(false) }
    var enriching by remember { mutableStateOf(false) }
    val needsDetails = selectedFilter != MobileQuickPickFilter.SURPRISE &&
        selectedFilter != MobileQuickPickFilter.MY_LIST_UNWATCHED
    // Only run bulk metadata enrichment when the user selects a filter that needs runtime/rating/genres,
    // keeping "¡Sorpréndeme!" and "Sin ver de Mi lista" instant and zero-bulk-traffic on mobile data.
    // Phase 1 enriches a fast 10-item batch (with 2.5s per-item timeout) to dismiss the spinner in ~1-1.5s,
    // then Phase 2 fills the remaining sample silently in the background.
    LaunchedEffect(pool, myList, needsDetails) {
        if (!needsDetails || batchEnriched) return@LaunchedEffect
        enriching = true
        val targets = (myList.take(QUICK_PICK_MY_LIST_LIMIT) + pool.shuffled().take(QUICK_PICK_SAMPLE))
            .distinctBy(MetaPreview::stableKey)
            .filter { item ->
                item.stableKey() !in enriched &&
                    (item.runtime.isNullOrBlank() || item.imdbRating.isNullOrBlank() || item.genres.isEmpty())
            }
        val permits = Semaphore(QUICK_PICK_FETCH_CONCURRENCY)
        suspend fun fetchChunk(chunk: List<MetaPreview>): Map<String, MetaPreview> {
            val out = mutableMapOf<String, MetaPreview>()
            coroutineScope {
                chunk.forEach { item ->
                    launch {
                        val details = try {
                            permits.withPermit {
                                kotlinx.coroutines.withTimeoutOrNull(QUICK_PICK_ITEM_TIMEOUT_MS) {
                                    MetaDetailsRepository.fetch(item.type, item.id, cacheResult = false)
                                }
                            }
                        } catch (error: Throwable) {
                            if (error is CancellationException) throw error
                            null
                        }
                        if (details != null) {
                            val merged = item.withHeroMeta(HomeHeroMeta(details = details))
                            // Preserve already-localized title/description from My List if available
                            out[item.stableKey()] = merged.copy(
                                name = item.name.takeIf { it.isNotBlank() } ?: merged.name,
                                description = merged.description ?: item.description,
                            )
                        }
                    }
                }
            }
            return out
        }
        val fastTargets = targets.take(QUICK_PICK_FAST_BATCH)
        val restTargets = targets.drop(QUICK_PICK_FAST_BATCH)
        val fastBatch = fetchChunk(fastTargets)
        if (fastBatch.isNotEmpty()) enriched.putAll(fastBatch)
        enriching = false
        if (restTargets.isNotEmpty()) {
            val restBatch = fetchChunk(restTargets)
            if (restBatch.isNotEmpty()) enriched.putAll(restBatch)
        }
        batchEnriched = true
    }
    // A new random order each time a filter is chosen, so "¡Sorpréndeme!" really surprises.
    val shuffleSeed = remember(selectedFilter) { Random.nextInt() }
    val enrichedSnapshot = enriched.toMap()
    val candidates = remember(pool, myList, selectedFilter, isKids, enrichedSnapshot, shuffleSeed) {
        val withDetails = { list: List<MetaPreview> -> list.map { enrichedSnapshot[it.stableKey()] ?: it } }
        filterMobileQuickPick(withDetails(pool), withDetails(myList), selectedFilter, isKids)
            .shuffled(Random(shuffleSeed))
    }
    val picked = remember(candidates, seed) {
        if (candidates.isEmpty()) null else candidates[seed.mod(candidates.size)]
    }
    // Always enrich + localize the single displayed card into the active app language
    // (guarantees My List Trakt items show Spanish/Italian/French title & synopsis, not English).
    val localizedCardKeys = remember(localeTag) { mutableSetOf<String>() }
    LaunchedEffect(picked?.stableKey(), localeTag) {
        val item = picked ?: return@LaunchedEffect
        val key = item.stableKey()
        if (key in localizedCardKeys) return@LaunchedEffect
        var current = enriched[key] ?: item
        if (key !in enriched) {
            val details = try {
                kotlinx.coroutines.withTimeoutOrNull(QUICK_PICK_ITEM_TIMEOUT_MS) {
                    MetaDetailsRepository.fetch(item.type, item.id, cacheResult = false)
                }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                null
            }
            if (details != null) {
                current = item.withHeroMeta(HomeHeroMeta(details = details))
            }
        }
        val localized = runCatching {
            com.nuvio.app.features.tmdb.TmdbMetadataService
                .localizeMyListPreviews(listOf(current), localeTag, maxItems = 1)
                .firstOrNull()
        }.getOrNull() ?: current
        localizedCardKeys += key
        enriched[key] = localized
    }

    NotflixFullScreen(
        title = stringResource(if (isKids) Res.string.extras_quick_pick_kids_title else Res.string.extras_quick_pick_title),
        onBack = onBack,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                filters.forEach { f ->
                    val active = selectedFilter == f
                    val label = when (f) {
                        MobileQuickPickFilter.SURPRISE -> stringResource(Res.string.extras_quick_pick_surprise)
                        MobileQuickPickFilter.SHORT_MOVIE -> stringResource(
                            if (isKids) Res.string.extras_quick_pick_bedtime else Res.string.extras_quick_pick_short,
                        )
                        MobileQuickPickFilter.TOP_RATED -> stringResource(Res.string.extras_quick_pick_top_rated)
                        MobileQuickPickFilter.MY_LIST_UNWATCHED -> stringResource(Res.string.extras_quick_pick_my_list)
                        MobileQuickPickFilter.ANIMATION -> stringResource(Res.string.extras_quick_pick_animation)
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (active) NotflixColors.Accent else NotflixColors.Card)
                            .border(
                                1.dp,
                                if (active) NotflixColors.Accent else Color.White.copy(alpha = 0.2f),
                                RoundedCornerShape(18.dp),
                            )
                            .clickable(role = Role.Button) {
                                selectedFilter = f
                                seed = 0
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(label, color = NotflixColors.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (enriching && needsDetails) {
                Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = NotflixColors.Accent)
                }
            } else if (picked == null) {
                Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(Res.string.extras_quick_pick_empty),
                        color = NotflixColors.Secondary,
                        fontSize = 15.sp,
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(NotflixColors.Card),
                ) {
                    val qpContext = coil3.compose.LocalPlatformContext.current
                    val qpUrl = picked.banner ?: picked.poster
                    val qpRequest = remember(qpUrl, qpContext) {
                        qpUrl?.takeIf { it.isNotBlank() }?.let { url ->
                            coil3.request.ImageRequest.Builder(qpContext)
                                .data(url)
                                .size(720, 405)
                                .precision(coil3.size.Precision.INEXACT)
                                .build()
                        }
                    }
                    AsyncImage(
                        model = qpRequest,
                        contentDescription = picked.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Text(
                    text = picked.name,
                    color = NotflixColors.Text,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val language = Locale.current.language
                val metaLine = listOfNotNull(
                    picked.releaseInfo?.take(4),
                    picked.imdbRating?.trim()?.toDoubleOrNull()?.takeIf { it > 0.0 }?.let { "★ ${formatOneDecimal(it)}" },
                    formatRuntimeForDisplay(picked.runtime)?.takeIf { it.isNotBlank() },
                    picked.genres.map { notflixGenreLabel(it, language) }.distinct().take(3)
                        .joinToString(" · ").takeIf { it.isNotBlank() },
                ).joinToString("  •  ")
                if (metaLine.isNotBlank()) {
                    Text(metaLine, color = NotflixColors.Secondary, fontSize = 13.sp)
                }
                picked.description?.takeIf { it.isNotBlank() }?.let { desc ->
                    Text(
                        text = desc,
                        color = NotflixColors.Text.copy(alpha = 0.85f),
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    NotflixButton(
                        label = stringResource(Res.string.extras_quick_pick_play),
                        icon = Icons.Filled.PlayArrow,
                        primary = true,
                        onClick = { onPlay(picked) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NotflixButton(
                            label = stringResource(Res.string.extras_quick_pick_details),
                            icon = Icons.Filled.Info,
                            primary = false,
                            onClick = { onOpenDetails(picked) },
                            modifier = Modifier.weight(1f),
                        )
                        NotflixButton(
                            label = stringResource(Res.string.extras_quick_pick_another),
                            icon = Icons.Filled.Refresh,
                            primary = false,
                            onClick = { seed++ },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
