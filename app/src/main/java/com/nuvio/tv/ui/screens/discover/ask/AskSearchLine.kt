@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.discover.ask

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.discover.ask.AskKeyVault
import com.nuvio.tv.core.discover.ask.AskSpend
import com.nuvio.tv.core.discover.ask.DiscoverAskFeature
import com.nuvio.tv.ui.components.skinControlRing
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

private const val MIN_WORDS = 3

/** A sentence, or a search with nothing to show. Short searches look like titles. */
internal fun askLineWanted(query: String, noResults: Boolean): Boolean {
    val trimmed = query.trim()
    return trimmed.isNotEmpty() && (noResults || askLineSentence(trimmed))
}

internal fun askLineSentence(query: String): Boolean =
    query.trim().split(Regex("\\s+")).count { it.isNotEmpty() } >= MIN_WORDS

/** True once this profile has an AI key. Stage 2's Ask button uses the same answer. */
@HiltViewModel
class AskAccessViewModel @Inject constructor(vault: dagger.Lazy<AskKeyVault>, val spend: AskSpend) : ViewModel() {
    private val keyPresent =
        if (DiscoverAskFeature.available) vault.get().keys.map { it.activeConfig != null }.flowOn(Dispatchers.IO) else flowOf(false)
    val hasKey: StateFlow<Boolean> = keyPresent.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Null until the key store has answered. */
    val hasKeyKnown: StateFlow<Boolean?> = keyPresent.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun AskSearchLine(query: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(NuvioTheme.radii.full)
    val secondary = NuvioTheme.colors.Secondary
    Card(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = NuvioTheme.spacing.xxxl),
        shape = CardDefaults.shape(shape),
        scale = CardDefaults.scale(focusedScale = 1f),
        colors = CardDefaults.colors(
            containerColor = NuvioTheme.colors.BackgroundCard,
            focusedContainerColor = secondary,
            contentColor = NuvioTheme.colors.TextPrimary,
            focusedContentColor = NuvioTheme.colors.OnSecondary
        ),
        border = CardDefaults.border(
            focusedBorder = Border(skinControlRing(NuvioTheme.spacing.xxs), shape = shape)
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
        ) {
            Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(stringResource(R.string.discover_question_search_line), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(query, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
