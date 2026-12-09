package com.nuvio.tv.ui.screens.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.ui.components.GlassFill
import com.nuvio.tv.ui.components.GlassBackdropLayer
import com.nuvio.tv.ui.components.GlassRimColor
import com.nuvio.tv.ui.components.rememberGlassBackdrop
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * Choosing an episode to download, from a series poster.
 *
 * Seasons run across the top and the chosen season's episodes down the list, the way the detail
 * screen presents them. Picking an episode does not save it here: it hands the episode to the
 * source list, so what to save is chosen exactly as it is for a film.
 */
@Composable
internal fun EpisodePickerDialog(
    state: EpisodePickerState,
    onDismiss: () -> Unit,
    onSelectSeason: (Int) -> Unit,
    onPickEpisode: (Video) -> Unit
) {
    val backdrop = rememberGlassBackdrop()
    val firstSeasonFocus = remember { FocusRequester() }
    val firstEpisodeFocus = remember { FocusRequester() }
    LaunchedEffect(state.loading, state.selectedSeason) {
        if (!state.loading && state.error == null) {
            runCatching { firstEpisodeFocus.requestFocus() }
        }
    }
    NuvioDialog(
        onDismiss = onDismiss,
        title = state.title,
        subtitle = when {
            state.loading -> stringResource(R.string.episode_picker_loading)
            state.error != null -> state.error
            else -> stringResource(R.string.episode_picker_subtitle)
        },
        // Wide enough for a season strip and an episode name on one line; the default clipped
        // both, and a long show pushed the later seasons out of the strip.
        width = 860.dp,
        // Without this Android caps the window at its own narrow default and ignores the width.
        usePlatformDefaultWidth = false,
        containerBrush = GlassFill,
        containerBorderColor = GlassRimColor,
        backgroundContent = { GlassBackdropLayer(backdrop) }
    ) {
        if (state.seasons.size > 1) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
            ) {
                items(state.seasons, key = { it }) { season ->
                    Button(
                        onClick = { onSelectSeason(season) },
                        modifier = if (season == state.seasons.first()) {
                            Modifier.focusRequester(firstSeasonFocus)
                        } else {
                            Modifier
                        },
                        colors = ButtonDefaults.colors(
                            containerColor = if (season == state.selectedSeason) {
                                NuvioTheme.colors.FocusBackground
                            } else {
                                NuvioTheme.colors.BackgroundCard
                            },
                            contentColor = NuvioTheme.colors.TextPrimary
                        )
                    ) {
                        Text(stringResource(R.string.episode_picker_season, season))
                    }
                }
            }
        }

        if (!state.loading && state.error == null) {
            // Capped rather than fixed: a show with a handful of episodes gets a short dialog, and
            // a long season scrolls inside the same box instead of running off the screen.
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                // Inset so the focus outline of the first and last card is not cut off at the edges.
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)
            ) {
                items(state.episodes, key = { it.id }) { episode ->
                    Button(
                        onClick = { onPickEpisode(episode) },
                        // No grow on focus: the card would spill past the dialog edges.
                        scale = ButtonDefaults.scale(focusedScale = 1f),
                        modifier = if (episode == state.episodes.first()) {
                            Modifier.fillMaxWidth().focusRequester(firstEpisodeFocus)
                        } else {
                            Modifier.fillMaxWidth()
                        },
                        colors = ButtonDefaults.colors(
                            containerColor = NuvioTheme.colors.BackgroundCard,
                            contentColor = NuvioTheme.colors.TextPrimary
                        )
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = episodeLabel(episode),
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center
                            )
                            val name = episode.title.takeIf { it.isNotBlank() }
                            if (name != null) {
                                Text(
                                    text = name,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = NuvioTheme.colors.TextSecondary,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** "E3" inside a season, because the season is already chosen above it. */
private fun episodeLabel(episode: Video): String =
    episode.episode?.let { "E$it" } ?: episode.title
