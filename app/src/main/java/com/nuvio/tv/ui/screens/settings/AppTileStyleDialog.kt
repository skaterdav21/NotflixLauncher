@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import com.nuvio.tv.mobile.mobileTap
import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.apps.AppTileShape
import com.nuvio.tv.core.apps.InstalledApp
import com.nuvio.tv.core.apps.InstalledAppsViewModel
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * Launcher: picking a tile style, each shown with three of the user's own apps drawn in it, so the choice is seen
 * before it is made. The highlight starts on the current style.
 */
@Composable
internal fun AppTileStyleDialog(
    title: String,
    options: List<AppTileShape>,
    selected: AppTileShape,
    label: @Composable (AppTileShape) -> String,
    onSelect: (AppTileShape) -> Unit,
    onDismiss: () -> Unit
) {
    val apps: InstalledAppsViewModel = hiltViewModel()
    val all by apps.homeApps.collectAsState()
    val samples = remember(all) { all.take(3) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocusAfterFrames() }
    NuvioDialog(onDismiss = onDismiss, title = title, width = 560.dp, suppressFirstKeyUp = false) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(options, key = { it.key }) { shape ->
                val isSelected = shape == selected
                val ring = NuvioTheme.colors.FocusRing
                val cardShape = RoundedCornerShape(14.dp)
                Card(
                    onClick = { onSelect(shape) },
                    modifier = Modifier.mobileTap(onClick = { onSelect(shape) }).fillMaxWidth().then(if (isSelected) Modifier.focusRequester(first) else Modifier),
                    shape = CardDefaults.shape(cardShape),
                    colors = CardDefaults.colors(
                        containerColor = Color.White.copy(alpha = if (isSelected) 0.09f else 0.05f),
                        focusedContainerColor = ring.copy(alpha = 0.14f)
                    ),
                    border = CardDefaults.border(
                        border = Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.07f)), shape = cardShape),
                        focusedBorder = Border(BorderStroke(2.dp, ring), shape = cardShape)
                    ),
                    scale = CardDefaults.scale(focusedScale = 1f)
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(label(shape), color = Color.White, fontSize = 16.sp, modifier = Modifier.width(120.dp))
                        Row(
                            Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            samples.forEach { app -> PreviewTile(app, shape) { a, s -> apps.image(a, s) } }
                        }
                        if (isSelected) Icon(Icons.Default.Check, stringResource(R.string.cd_selected), tint = ring, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

/** One small, non-focusable tile in [shape], drawn from the same art the real tile uses. */
@Composable
private fun PreviewTile(app: InstalledApp, shape: AppTileShape, load: suspend (InstalledApp, AppTileShape) -> Bitmap?) {
    val bitmap by produceState<Bitmap?>(null, app.packageName, app.iconKey, shape) { value = load(app, shape) }
    val height: Dp = 40.dp
    val (width, clip: Shape) = when (shape) {
        AppTileShape.BANNER -> height * (16f / 9f) to RoundedCornerShape(8.dp)
        AppTileShape.PILL -> 104.dp to RoundedCornerShape(50)
        AppTileShape.CIRCLE -> height to CircleShape
        AppTileShape.ROUNDED_SQUARE -> height to RoundedCornerShape(11.dp)
        AppTileShape.SQUARE -> height to RectangleShape
    }
    Box(
        Modifier
            .width(width)
            .height(height)
            .clip(clip)
            .background(if (shape == AppTileShape.PILL || shape == AppTileShape.BANNER) Color.White.copy(alpha = 0.08f) else Color.Transparent)
    ) {
        if (shape == AppTileShape.PILL) {
            Row(Modifier.fillMaxHeight().padding(4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(height - 8.dp).clip(CircleShape)) { Art(bitmap, ContentScale.Crop) }
                Text(app.label, color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = 6.dp))
            }
        } else {
            Art(bitmap, if (shape == AppTileShape.BANNER && !app.isTvApp) ContentScale.Fit else ContentScale.Crop)
        }
    }
}

@Composable
private fun Art(bitmap: Bitmap?, scale: ContentScale) {
    bitmap ?: return
    Image(bitmap.asImageBitmap(), contentDescription = null, contentScale = scale, modifier = Modifier.fillMaxWidth().fillMaxHeight())
}
