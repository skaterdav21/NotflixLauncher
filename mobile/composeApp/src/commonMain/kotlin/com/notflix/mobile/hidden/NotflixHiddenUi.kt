package com.notflix.mobile.hidden

import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notflix.mobile.appearance.NotflixColors
import com.notflix.mobile.appearance.isNotflixAppearance
import com.notflix.mobile.home.PosterFallbackTitle
import com.notflix.mobile.shell.NotflixFullScreen
import com.notflix.mobile.shell.NotflixNavigationActions
import coil3.compose.AsyncImage
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.settings.SettingsNavigationRow
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.notflix_hidden_how_to
import nuvio.composeapp.generated.resources.notflix_tv_hide_title
import nuvio.composeapp.generated.resources.notflix_tv_profile_hidden_title_restore
import nuvio.composeapp.generated.resources.notflix_tv_profile_hidden_titles
import nuvio.composeapp.generated.resources.notflix_tv_profile_hidden_titles_empty
import nuvio.composeapp.generated.resources.notflix_tv_title_hidden
import nuvio.composeapp.generated.resources.notflix_tv_undo
import org.jetbrains.compose.resources.stringResource

/**
 * The hidden titles of the active profile, re-read on every change. Empty with the Nuvio appearance,
 * so NuvioMobile's screens stay exactly as they are.
 */
@Composable
fun rememberHiddenTitles(): HiddenTitlesData {
    val notflix = isNotflixAppearance
    val profile by ProfileRepository.state.collectAsStateWithLifecycle()
    val revision by NotflixHiddenTitles.revision.collectAsStateWithLifecycle()
    val profileId = profile.activeProfile?.profileIndex ?: ProfileRepository.activeProfileId
    return remember(notflix, profileId, revision) {
        if (notflix) NotflixHiddenTitles.dataFor(profileId) else HiddenTitlesData()
    }
}

/** «"Title" hidden · Undo». Disappears after 5 s, like on the TV. */
@Composable
fun NotflixHiddenUndoBar(modifier: Modifier = Modifier) {
    val undo by NotflixHiddenTitles.undo.collectAsStateWithLifecycle()
    val current = undo ?: return
    LaunchedEffect(current) {
        delay(5_000)
        NotflixHiddenTitles.clearUndo(current)
    }
    Row(
        modifier = modifier
            .background(NotflixColors.Surface, RoundedCornerShape(8.dp))
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(Res.string.notflix_tv_title_hidden, current.title),
            color = NotflixColors.Text,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        TextButton(onClick = { NotflixHiddenTitles.undoLast() }) {
            Text(stringResource(Res.string.notflix_tv_undo), color = NotflixColors.Accent)
        }
    }
}

/** Settings row «Hidden titles (n)» that opens the list. */
@Composable
internal fun NotflixHiddenTitlesRow(isTablet: Boolean, onClick: () -> Unit) {
    val count = rememberHiddenTitles().keys.size
    SettingsNavigationRow(
        title = stringResource(Res.string.notflix_tv_profile_hidden_titles, count),
        description = null,
        isTablet = isTablet,
        onClick = onClick,
    )
}

/**
 * Hidden titles of the active profile on a screen of its own: a grid of posters with the title below,
 * like the library. Tapping a poster opens its detail; «Show again» under it brings it back.
 */
@Composable
internal fun NotflixHiddenTitlesDialog(onDismiss: () -> Unit) {
    val hidden = rememberHiddenTitles()
    val items = remember(hidden) { hidden.asPreviews() }
    NotflixFullScreen(
        title = stringResource(Res.string.notflix_tv_profile_hidden_titles, hidden.keys.size),
        onBack = onDismiss,
    ) {
        if (items.isEmpty()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(Res.string.notflix_tv_profile_hidden_titles_empty), color = NotflixColors.Text, fontWeight = FontWeight.Bold)
                Text(stringResource(Res.string.notflix_hidden_how_to), color = NotflixColors.Secondary)
            }
            return@NotflixFullScreen
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 104.dp),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.weight(1f).testTag("notflix-hidden-grid"),
        ) {
            items(items, key = { hiddenTitleKey(it.type, it.id) }) { item ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(NotflixColors.Card)
                            .clickable(role = Role.Button) {
                                onDismiss()
                                NotflixNavigationActions.openPreview?.invoke(item)
                            }
                            .semantics { contentDescription = item.name },
                    ) {
                        PosterFallbackTitle(item.name)
                        if (item.poster != null) {
                            val hidContext = coil3.compose.LocalPlatformContext.current
                            val hidRequest = remember(item.poster, hidContext) {
                                coil3.request.ImageRequest.Builder(hidContext)
                                    .data(item.poster)
                                    .size(240, 360)
                                    .precision(coil3.size.Precision.INEXACT)
                                    .build()
                            }
                            AsyncImage(model = hidRequest, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                    }
                    Text(item.name, color = NotflixColors.Text, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        stringResource(Res.string.notflix_tv_profile_hidden_title_restore),
                        color = NotflixColors.Accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable(role = Role.Button) { NotflixHiddenTitles.show(hiddenTitleKey(item.type, item.id)) }
                            .padding(vertical = 4.dp),
                    )
                }
            }
        }
    }
}

/** The «Hide this title» entry of the poster long-press overlay (none with the Nuvio appearance). */
@Composable
fun notflixPosterHideActions(preview: com.nuvio.app.features.home.MetaPreview): List<com.nuvio.app.core.ui.PosterZoomOverlayAction> {
    if (!isNotflixAppearance) return emptyList()
    return listOf(
        com.nuvio.app.core.ui.PosterZoomOverlayAction(
            icon = Icons.Default.VisibilityOff,
            label = stringResource(Res.string.notflix_tv_hide_title),
            onSelected = { NotflixHiddenTitles.hide(preview) },
        ),
    )
}
