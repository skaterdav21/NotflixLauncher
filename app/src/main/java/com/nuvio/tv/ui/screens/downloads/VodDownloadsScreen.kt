package com.nuvio.tv.ui.screens.downloads

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nuvio.tv.R
import com.nuvio.tv.core.downloads.VodDownloads
import com.nuvio.tv.livetv.record.RecordingStorage
import com.nuvio.tv.ui.theme.NuvioTheme
import java.io.File
import java.util.Locale

/**
 * The download manager: what is saving now, what failed, and what has just finished.
 *
 * It is a queue, not the library. Clearing finished entries tidies this list only; every saved
 * download stays in the Library, which is where they are played and deleted.
 */
@Composable
fun VodDownloadsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val state by VodDownloads.state.collectAsStateWithLifecycle()
    val backFocusRequester = androidx.compose.runtime.remember { FocusRequester() }
    val firstDownloadFocusRequester = androidx.compose.runtime.remember { FocusRequester() }
    LaunchedEffect(Unit) { VodDownloads.init(context) }
    LaunchedEffect(Unit) {
        // Give TV remotes a reliable starting point when this route opens.
        runCatching { backFocusRequester.requestFocus() }
    }
    BackHandler(onBack = onBack)

    val destinations = RecordingStorage.choices(context)
    val destinationById = destinations.associateBy { it.id }
    val activeBytesByDestination = state.active.groupBy { it.destinationId }
        .mapValues { (_, items) -> items.sumOf { it.bytesDownloaded } }
    val completedBytesByDestination = state.completed.groupBy { it.destinationId }
        .mapValues { (_, items) -> items.sumOf { it.bytesDownloaded } }

    val downloading = state.queue.filter { it.status == VodDownloads.Status.DOWNLOADING }
        .sortedByDescending { it.startedAtMs }
    val failed = state.queue.filter { it.status == VodDownloads.Status.FAILED }
        .sortedByDescending { it.startedAtMs }
    val finished = state.queue.filter { it.status == VodDownloads.Status.COMPLETE }
        .sortedByDescending { it.startedAtMs }
    val hasClearable = failed.isNotEmpty() || finished.isNotEmpty()
    val firstItemId = (downloading + failed + finished).firstOrNull()?.id

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NuvioTheme.colors.Background)
            .padding(horizontal = 42.dp, vertical = 28.dp)
            .focusGroup()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Download, contentDescription = null, tint = NuvioTheme.colors.TextPrimary)
                Spacer(Modifier.size(14.dp))
                Column {
                    Text(stringResource(R.string.vod_downloads_title), style = MaterialTheme.typography.headlineMedium)
                    Text(
                        text = stringResource(
                            R.string.vod_downloads_summary,
                            state.active.size,
                            state.completed.size,
                            RecordingStorage.sizeLabel(state.totalDownloadedBytes, Locale.getDefault())
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = NuvioTheme.colors.TextSecondary
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (hasClearable) {
                    Button(
                        onClick = { VodDownloads.clearCompleted(context) },
                        modifier = Modifier.focusProperties {
                            if (firstItemId != null) down = firstDownloadFocusRequester
                        }
                    ) {
                        Icon(Icons.Default.ClearAll, contentDescription = null)
                        Spacer(Modifier.size(8.dp))
                        Text(stringResource(R.string.vod_downloads_clear_completed))
                    }
                }
                Button(
                    onClick = onBack,
                    modifier = Modifier
                        .focusRequester(backFocusRequester)
                        .focusProperties {
                            if (firstItemId != null) down = firstDownloadFocusRequester
                        }
                ) { Text(stringResource(R.string.action_back)) }
            }
        }

        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            destinations.forEach { destination ->
                val total = destination.totalBytes
                val stored = (completedBytesByDestination[destination.id] ?: 0L) +
                    (activeBytesByDestination[destination.id] ?: 0L)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .background(NuvioTheme.colors.BackgroundCard, RoundedCornerShape(12.dp))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Storage, contentDescription = null, tint = NuvioTheme.colors.TextSecondary)
                    Spacer(Modifier.size(12.dp))
                    Column {
                        Text(destination.label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        Text(
                            // A share reports free space but not its total capacity — jcifs has no
                            // call for it — so the total is left out rather than printed as
                            // "Space unavailable", which reads like a failure when nothing is wrong.
                            text = when {
                                destination.isSmb && destination.freeBytes > 0L -> stringResource(
                                    R.string.vod_downloads_storage_stats_share,
                                    RecordingStorage.sizeLabel(stored, Locale.getDefault()),
                                    RecordingStorage.sizeLabel(destination.freeBytes, Locale.getDefault())
                                )
                                destination.isSmb -> stringResource(R.string.vod_downloads_space_unknown)
                                else -> stringResource(
                                    R.string.vod_downloads_storage_stats,
                                    RecordingStorage.sizeLabel(stored, Locale.getDefault()),
                                    RecordingStorage.sizeLabel(destination.freeBytes, Locale.getDefault()),
                                    if (total > 0L) RecordingStorage.sizeLabel(total, Locale.getDefault()) else stringResource(R.string.vod_downloads_space_unknown)
                                )
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = NuvioTheme.colors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        if (firstItemId == null) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(Icons.Default.Download, contentDescription = null, tint = NuvioTheme.colors.TextSecondary, modifier = Modifier.size(44.dp))
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(
                        if (state.items.isEmpty()) R.string.vod_downloads_empty else R.string.vod_downloads_empty_queue
                    ),
                    color = NuvioTheme.colors.TextSecondary
                )
            }
        } else {
            val rowArgs = RowArgs(
                firstItemId = firstItemId,
                firstItemFocusRequester = firstDownloadFocusRequester,
                backFocusRequester = backFocusRequester,
                destinationName = { id ->
                    destinationById[id]?.label ?: context.getString(R.string.vod_downloads_storage_unavailable)
                },
                onCancel = { VodDownloads.cancel(it.id) },
                // Failed: gone. Finished: off this list only — the file and its Library card stay.
                onClear = { item ->
                    if (item.status == VodDownloads.Status.FAILED) VodDownloads.remove(context, item.id)
                    else VodDownloads.clearFromQueue(context, item.id)
                }
            )
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .focusRestorer(firstDownloadFocusRequester),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                section(R.string.vod_downloads_section_downloading, downloading, rowArgs)
                section(R.string.vod_downloads_section_failed, failed, rowArgs)
                section(R.string.vod_downloads_section_finished, finished, rowArgs)
            }
        }
    }
}

private class RowArgs(
    val firstItemId: String,
    val firstItemFocusRequester: FocusRequester,
    val backFocusRequester: FocusRequester,
    val destinationName: (String) -> String,
    val onCancel: (VodDownloads.Item) -> Unit,
    val onClear: (VodDownloads.Item) -> Unit
)

private fun LazyListScope.section(titleRes: Int, items: List<VodDownloads.Item>, args: RowArgs) {
    if (items.isEmpty()) return
    item(key = "header-$titleRes") {
        Text(
            text = "${stringResource(titleRes)} · ${items.size}",
            style = MaterialTheme.typography.titleSmall,
            color = NuvioTheme.colors.TextSecondary,
            modifier = Modifier.padding(top = 6.dp, start = 4.dp)
        )
    }
    items(items.size, key = { items[it].id }) { index ->
        val item = items[index]
        DownloadItemRow(
            item = item,
            destinationName = args.destinationName(item.destinationId),
            firstItemFocusRequester = if (item.id == args.firstItemId) args.firstItemFocusRequester else null,
            backFocusRequester = args.backFocusRequester,
            onCancel = { args.onCancel(item) },
            onClear = { args.onClear(item) }
        )
    }
}

@Composable
private fun DownloadItemRow(
    item: VodDownloads.Item,
    destinationName: String,
    firstItemFocusRequester: FocusRequester?,
    backFocusRequester: FocusRequester,
    onCancel: () -> Unit,
    onClear: () -> Unit
) {
    val downloading = item.status == VodDownloads.Status.DOWNLOADING
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(NuvioTheme.colors.BackgroundCard, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PosterThumb(item)
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                item.title,
                style = MaterialTheme.typography.titleMedium,
                color = NuvioTheme.colors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            episodeLabel(item)?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                text = destinationName,
                style = MaterialTheme.typography.bodySmall,
                color = NuvioTheme.colors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(8.dp))
            when (item.status) {
                VodDownloads.Status.DOWNLOADING -> {
                    val total = item.totalBytes?.takeIf { it > 0L }
                    if (total != null) {
                        LinearProgressIndicator(
                            progress = { (item.bytesDownloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = buildString {
                            if (total != null) {
                                append("${((item.bytesDownloaded * 100L) / total).coerceIn(0L, 100L)}% · ")
                            }
                            append(RecordingStorage.sizeLabel(item.bytesDownloaded, Locale.getDefault()))
                            if (total != null) {
                                append(" / ")
                                append(RecordingStorage.sizeLabel(total, Locale.getDefault()))
                            }
                            if (item.bytesPerSecond > 0L) {
                                append(" · ")
                                append(RecordingStorage.sizeLabel(item.bytesPerSecond, Locale.getDefault()))
                                append("/s")
                            }
                            item.remainingSeconds?.let {
                                append(" · ")
                                append(stringResource(R.string.vod_downloads_time_left, formatDuration(it)))
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = NuvioTheme.colors.TextSecondary
                    )
                }
                VodDownloads.Status.COMPLETE -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = NuvioTheme.colors.TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(
                        text = stringResource(R.string.vod_downloads_saved_size, RecordingStorage.sizeLabel(item.bytesDownloaded, Locale.getDefault())),
                        style = MaterialTheme.typography.bodySmall,
                        color = NuvioTheme.colors.TextSecondary
                    )
                }
                VodDownloads.Status.FAILED -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(
                        text = item.error ?: stringResource(R.string.vod_downloads_failed),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Spacer(Modifier.width(16.dp))
        Button(
            onClick = if (downloading) onCancel else onClear,
            modifier = if (firstItemFocusRequester != null) {
                Modifier
                    .focusRequester(firstItemFocusRequester)
                    .focusProperties { up = backFocusRequester }
            } else {
                Modifier
            }
        ) {
            Icon(if (downloading) Icons.Default.Close else Icons.Default.ClearAll, contentDescription = null)
            Spacer(Modifier.size(8.dp))
            Text(
                stringResource(
                    when (item.status) {
                        VodDownloads.Status.DOWNLOADING -> R.string.vod_downloads_cancel
                        VodDownloads.Status.FAILED -> R.string.vod_downloads_dismiss
                        VodDownloads.Status.COMPLETE -> R.string.vod_downloads_clear_one
                    }
                )
            )
        }
    }
}

/** The title's poster, from the saved file when it is still there, else its URL, else a plain tile. */
@Composable
private fun PosterThumb(item: VodDownloads.Item) {
    val model: Any? = item.posterFile?.takeIf { runCatching { File(it).exists() }.getOrDefault(false) }
        ?: item.poster?.takeIf { it.isNotBlank() }
    Box(
        modifier = Modifier
            .width(64.dp)
            .height(92.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(NuvioTheme.colors.Background),
        contentAlignment = Alignment.Center
    ) {
        if (model != null) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current).data(model).crossfade(false).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(Icons.Default.Download, contentDescription = null, tint = NuvioTheme.colors.TextSecondary)
        }
    }
}

/** "S1 E2 · Name" for an episode, null for a film. */
private fun episodeLabel(item: VodDownloads.Item): String? {
    val number = item.episode ?: return item.episodeTitle?.takeIf { it.isNotBlank() }
    val season = item.season?.let { "S$it " }.orEmpty()
    val name = item.episodeTitle?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
    return "${season}E$number$name"
}

private fun formatDuration(seconds: Long): String {
    val minutes = (seconds.coerceAtLeast(0L) + 59L) / 60L
    return when {
        minutes < 60L -> "${minutes}m"
        else -> "${minutes / 60L}h ${minutes % 60L}m"
    }
}
