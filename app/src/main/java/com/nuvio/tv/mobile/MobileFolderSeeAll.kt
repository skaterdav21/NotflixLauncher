package com.nuvio.tv.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.ui.components.GridContentCard
import com.nuvio.tv.ui.components.PosterCardStyle
import com.nuvio.tv.ui.util.spokenHeading

/** A phone's "see all" for a row inside a collection folder: the row's own items as a grid (the folder's rows are not Home's, so Home's list can't show them). */
@Composable
fun MobileFolderSeeAll(
    row: CatalogRow,
    onBack: () -> Unit,
    onLoadMore: () -> Unit,
    onOpen: (MetaPreview) -> Unit,
    onLongPress: (MetaPreview) -> Unit,
) {
    BackHandler(onBack = onBack)
    val state = rememberLazyGridState()
    LaunchedEffect(state, row.items.size, row.hasMore) {
        snapshotFlow { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= state.layoutInfo.totalItemsCount - 6 }
            .collect { near -> if (near && row.hasMore && !row.isLoading) onLoadMore() }
    }
    val style = PosterCardStyle(width = 112.dp, height = 168.dp, cornerRadius = 8.dp, focusedBorderWidth = 0.dp, focusedScale = 1f)
    Column(Modifier.fillMaxSize().background(Color(0xFF0D0E11)).statusBarsPadding()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.action_back), tint = Color.White)
            }
            Text(row.catalogName, color = Color.White, fontSize = 22.sp, modifier = Modifier.spokenHeading().padding(start = 8.dp))
        }
        LazyVerticalGrid(
            state = state,
            columns = GridCells.Adaptive(phonePosterCell(com.nuvio.tv.ui.components.LocalLandscapePosterMode.current)),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            itemsIndexed(row.items, key = { i, it -> "${it.id}_$i" }) { _, item ->
                GridContentCard(item = item, posterCardStyle = style, onClick = { onOpen(item) }, onLongPress = { onLongPress(item) })
            }
        }
    }
}
