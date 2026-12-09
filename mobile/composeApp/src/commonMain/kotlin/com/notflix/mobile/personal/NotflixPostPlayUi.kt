package com.notflix.mobile.personal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.notflix.mobile.appearance.NotflixColors
import com.notflix.mobile.shell.NotflixWordmark
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.notflix_tv_player_post_play_because
import nuvio.composeapp.generated.resources.notflix_tv_player_post_play_recommended
import nuvio.composeapp.generated.resources.notflix_tv_player_post_play_return_to_player
import nuvio.composeapp.generated.resources.notflix_tv_still_watching_continue
import nuvio.composeapp.generated.resources.notflix_tv_still_watching_countdown
import nuvio.composeapp.generated.resources.notflix_tv_still_watching_exit
import nuvio.composeapp.generated.resources.notflix_tv_still_watching_title
import org.jetbrains.compose.resources.stringResource

/**
 * «¿Sigues viendo?»: full-screen question after several episodes in a row. [onContinue] plays the next
 * episode; [onExit] (or the 60 s countdown ending) leaves the player.
 */
@Composable
fun NotflixStillWatchingHost(
    active: Boolean,
    nextEpisodeLabel: String?,
    onContinue: () -> Unit,
    onExit: () -> Unit,
) {
    if (!active) return
    var remaining by rememberSaveable { mutableIntStateOf(NotflixStillWatchingRules.COUNTDOWN_SECONDS) }
    val exit by rememberUpdatedState(onExit)
    PlatformBackHandler(enabled = true, onBack = onExit)
    LaunchedEffect(Unit) {
        while (remaining > 0) {
            delay(1_000)
            remaining--
        }
        exit()
    }
    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.82f)).testTag("notflix-still-watching"),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.matchParentSize().pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent().changes.forEach { it.consume() }
                }
            })
        val inset = if (maxWidth >= 600.dp) 56.dp else 24.dp
        Column(
            Modifier.safeDrawingPadding().padding(horizontal = inset).widthIn(max = 320.dp).fillMaxWidth()
                .verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            NotflixWordmark(sizeSp = 22)
            Text(
                stringResource(Res.string.notflix_tv_still_watching_title),
                color = NotflixColors.Text,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
            )
            nextEpisodeLabel?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = NotflixColors.Secondary, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OverlayButton(stringResource(Res.string.notflix_tv_still_watching_continue), primary = true,
                "notflix-still-watching-continue", tvStyle = true, onClick = onContinue)
            OverlayButton(stringResource(Res.string.notflix_tv_still_watching_exit), primary = false,
                "notflix-still-watching-exit", tvStyle = true, onClick = onExit)
            Text(
                stringResource(Res.string.notflix_tv_still_watching_countdown, remaining),
                color = NotflixColors.Secondary,
                fontSize = 13.sp,
            )
        }
    }
}

/** Similar titles when a film (or the last episode) ends: tap one to open it, or go back to the player. */
@Composable
fun NotflixRecommendationsHost(
    visible: Boolean,
    becauseOf: String?,
    items: List<MetaPreview>,
    onOpen: (MetaPreview) -> Unit,
    onReturn: () -> Unit,
) {
    if (!visible || items.isEmpty()) return
    val titleFilter = com.notflix.mobile.age.rememberTitleFilter()
    val filteredItems = androidx.compose.runtime.remember(items, titleFilter) {
        titleFilter.items(items).distinctBy { it.stableKey() }.take(8)
    }
    if (filteredItems.isEmpty()) return
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.88f)).clickable(enabled = false) {}.testTag("notflix-recommendations")) {
        Column(Modifier.align(Alignment.Center).padding(vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(
                if (becauseOf.isNullOrBlank()) stringResource(Res.string.notflix_tv_player_post_play_recommended)
                else stringResource(Res.string.notflix_tv_player_post_play_because, becauseOf),
                color = NotflixColors.Text,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            LazyRow(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(filteredItems, key = { it.stableKey() }, contentType = { "postplay_rec" }) { item ->
                    Column(
                        Modifier.width(110.dp).clickable(role = Role.Button) { onOpen(item) },
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val ppContext = coil3.compose.LocalPlatformContext.current
                        val ppRequest = androidx.compose.runtime.remember(item.poster, ppContext) {
                            item.poster?.takeIf { it.isNotBlank() }?.let { url ->
                                coil3.request.ImageRequest.Builder(ppContext)
                                    .data(url)
                                    .size(320, 480)
                                    .precision(coil3.size.Precision.INEXACT)
                                    .build()
                            }
                        }
                        AsyncImage(
                            model = ppRequest,
                            contentDescription = item.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp)).background(NotflixColors.Card),
                        )
                        Text(item.name, color = NotflixColors.Text, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Row(Modifier.padding(horizontal = 24.dp)) {
                OverlayButton(stringResource(Res.string.notflix_tv_player_post_play_return_to_player), primary = false, "notflix-recommendations-return", onClick = onReturn)
            }
        }
    }
}

@Composable
private fun OverlayButton(label: String, primary: Boolean, tag: String, tvStyle: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (primary) Color.White else Color.Black.copy(alpha = 0.55f))
            .then(when {
                primary -> Modifier
                tvStyle -> Modifier.border(1.dp, Color.White.copy(alpha = 0.6f), shape)
                else -> Modifier.background(Color.White.copy(alpha = 0.12f))
            })
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 20.dp)
            .testTag(tag),
        contentAlignment = if (tvStyle) Alignment.CenterStart else Alignment.Center,
    ) {
        val color = if (primary) NotflixColors.Background else NotflixColors.Text
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (tvStyle && primary) Icon(Icons.Default.PlayArrow, null, Modifier.size(20.dp), tint = color)
            Text(label, color = color, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}
