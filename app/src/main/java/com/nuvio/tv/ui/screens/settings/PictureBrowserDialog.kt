@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import com.nuvio.tv.mobile.mobileTap
import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_PICTURES = 400
private const val COLUMNS = 4

private fun imagePermission(): String =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_IMAGES
    else Manifest.permission.READ_EXTERNAL_STORAGE

private fun hasImagePermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
        ContextCompat.checkSelfPermission(context, imagePermission()) == PackageManager.PERMISSION_GRANTED

/** The newest pictures the TV (and any USB drive it has indexed) knows about, newest first. */
private suspend fun queryPictures(context: Context): List<Uri> = withContext(Dispatchers.IO) {
    runCatching {
        val out = ArrayList<Uri>()
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Images.Media._ID),
            null,
            null,
            "${MediaStore.Images.Media.DATE_ADDED} DESC"
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            while (cursor.moveToNext() && out.size < MAX_PICTURES) {
                out += ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cursor.getLong(idCol))
            }
        }
        out
    }.getOrDefault(emptyList())
}

/**
 * A picture picker that works with a remote. The system pickers on TV boxes are either missing or phone-style
 * (touch-only) screens, so this lists the pictures the box has indexed (Pictures, Downloads, Screenshots, USB drives) as a
 * D-pad grid. Own file; used by the Apps row wallpaper.
 */
@Composable
fun PictureBrowserDialog(
    title: String,
    onDismiss: () -> Unit,
    onPicked: (Uri) -> Unit
) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(hasImagePermission(context)) }
    var denied by remember { mutableStateOf(false) }
    var pictures by remember { mutableStateOf<List<Uri>?>(null) }
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    var focusedIndex by remember { mutableIntStateOf(0) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        denied = !ok
    }

    LaunchedEffect(Unit) { if (!granted) permissionLauncher.launch(imagePermission()) }
    LaunchedEffect(granted) { if (granted) pictures = queryPictures(context) }
    val list = pictures
    // One requester per picture, so the grid can move focus itself (see the key handler below).
    val requesters = remember(list) { List(list?.size ?: 0) { FocusRequester() } }
    LaunchedEffect(list) { if (!list.isNullOrEmpty()) requesters[0].requestFocusAfterFrames() }

    /** Moves focus to picture [target], first scrolling it into the grid so it exists to take the focus. */
    fun focusPicture(target: Int) {
        scope.launch {
            val shown = gridState.layoutInfo.visibleItemsInfo.any { it.index == target }
            if (!shown) {
                gridState.scrollToItem(target)
                withFrameNanos { }
            }
            runCatching { requesters[target].requestFocus() }
        }
    }

    NuvioDialog(
        onDismiss = onDismiss,
        title = title,
        subtitle = stringResource(R.string.picture_browser_subtitle),
        width = 860.dp,
        usePlatformDefaultWidth = false,
        suppressFirstKeyUp = false
    ) {
        when {
            !granted -> {
                Text(
                    text = stringResource(if (denied) R.string.picture_browser_denied else R.string.picture_browser_asking),
                    style = MaterialTheme.typography.bodyLarge,
                    color = NuvioTheme.colors.TextSecondary
                )
                if (denied) {
                    SettingsActionRow(
                        title = stringResource(R.string.picture_browser_allow),
                        subtitle = null,
                        onClick = { permissionLauncher.launch(imagePermission()) }
                    )
                }
            }
            list == null -> Text(
                text = stringResource(R.string.picture_browser_loading),
                style = MaterialTheme.typography.bodyLarge,
                color = NuvioTheme.colors.TextSecondary
            )
            list.isEmpty() -> Text(
                text = stringResource(R.string.picture_browser_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = NuvioTheme.colors.TextSecondary
            )
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(COLUMNS),
                state = gridState,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp)
                    // The grid moves the focus itself: the default search loses the focus once the focused picture scrolls
                    // out of the grid (nothing is then focused and Up/Down do nothing).
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val count = list.size
                        val from = focusedIndex.coerceIn(0, count - 1)
                        val lastRowStart = (count - 1) / COLUMNS * COLUMNS
                        val target = when (event.key) {
                            Key.DirectionLeft -> if (from % COLUMNS > 0) from - 1 else from
                            Key.DirectionRight -> if (from % COLUMNS < COLUMNS - 1 && from + 1 < count) from + 1 else from
                            Key.DirectionUp -> if (from >= COLUMNS) from - COLUMNS else from
                            Key.DirectionDown -> when {
                                from + COLUMNS < count -> from + COLUMNS
                                from < lastRowStart -> count - 1
                                else -> from
                            }
                            else -> return@onPreviewKeyEvent false
                        }
                        if (target != from) focusPicture(target)
                        true
                    },
                // Room for a highlighted picture to grow without the grid's edge cutting it off.
                contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                itemsIndexed(list, key = { _, uri -> uri.toString() }) { index, uri ->
                    Card(
                        onClick = { onPicked(uri) },
                        modifier = Modifier.mobileTap(onClick = { onPicked(uri) }) // A finger tap in the mobile view
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .focusRequester(requesters[index])
                            .onFocusChanged { if (it.isFocused) focusedIndex = index },
                        shape = CardDefaults.shape(RoundedCornerShape(10.dp)),
                        colors = CardDefaults.colors(containerColor = NuvioTheme.colors.BackgroundCard),
                        scale = CardDefaults.scale(focusedScale = 1.05f)
                    ) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            AsyncImage(
                                model = ImageRequest.Builder(context).data(uri).size(480, 270).build(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                            )
                        }
                    }
                }
            }
        }
    }
}
