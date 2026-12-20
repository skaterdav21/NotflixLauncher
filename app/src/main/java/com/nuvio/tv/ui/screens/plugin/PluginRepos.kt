@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.plugin

import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import com.nuvio.tv.ui.theme.NuvioPrimitives
import com.nuvio.tv.ui.theme.NuvioTheme
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Switch
import androidx.tv.material3.SwitchDefaults
import androidx.tv.material3.Text
import com.nuvio.tv.domain.model.LocalScraperResult
import com.nuvio.tv.domain.model.PluginRepository
import com.nuvio.tv.domain.model.ScraperInfo
import com.nuvio.tv.ui.components.LoadingIndicator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R

@Composable
internal fun RepositoryCard(
    repository: PluginRepository,
    repoScrapers: List<ScraperInfo>,
    onRefresh: () -> Unit,
    onRemove: () -> Unit,
    onToggleAll: (Boolean) -> Unit,
    removeFocusRequester: FocusRequester,
    isLoading: Boolean,
    isReadOnly: Boolean = false
) {
    val enabledCount = repoScrapers.count { it.enabled }
    val allEnabled = repoScrapers.isNotEmpty() && enabledCount == repoScrapers.size
    val anyEnabled = enabledCount > 0
    // M50: Notflix draws the repository as a flat row with white inverted actions and a divider.
    val notflix = com.nuvio.tv.ui.appearance.LocalNotflixPresentation.current.active
    val spec = com.nuvio.tv.ui.appearance.NotflixVisualSpec
    val repoActionContainer = if (notflix) Color.Transparent else NuvioTheme.colors.Surface
    val repoActionContent = if (notflix) spec.Secondary else NuvioTheme.colors.TextSecondary
    val repoActionFocusedContainer = if (notflix) spec.Text else NuvioTheme.colors.FocusBackground
    val repoActionFocusedContent = if (notflix) spec.Background else NuvioTheme.colors.Primary
    val repoDangerFocusedContent = if (notflix) spec.Background else NuvioTheme.colors.Error
    var isToggleFocused by remember { mutableStateOf(false) }
    var isRefreshFocused by remember { mutableStateOf(false) }
    var isRemoveFocused by remember { mutableStateOf(false) }
    val isCardFocused = isToggleFocused || isRefreshFocused || isRemoveFocused
    val cardBorderColor by animateColorAsState(
        targetValue = if (isCardFocused) NuvioTheme.colors.FocusRing else Color.Transparent,
        label = "repositoryCardBorder"
    )
    val cardScale by animateFloatAsState(
        targetValue = if (isCardFocused) 1.01f else 1f,
        label = "repositoryCardScale"
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = if (notflix) 1f else cardScale
                scaleY = if (notflix) 1f else cardScale
            }
            .background(
                color = if (notflix) Color.Transparent else NuvioTheme.colors.BackgroundCard,
                shape = RoundedCornerShape(18.dp)
            )
            .border(
                width = if (isCardFocused && !notflix) NuvioTheme.spacing.xxs else NuvioTheme.spacing.none,
                color = if (notflix) Color.Transparent else cardBorderColor,
                shape = RoundedCornerShape(18.dp)
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(NuvioTheme.spacing.lg),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = repository.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = NuvioTheme.colors.TextPrimary
                )
                Spacer(modifier = Modifier.height(NuvioTheme.spacing.xs))
                Text(
                    text = stringResource(R.string.plugin_providers_count, repository.scraperCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = NuvioTheme.colors.TextSecondary
                )
                Text(
                    text = stringResource(R.string.plugin_updated_format, formatDate(repository.lastUpdated)),
                    style = MaterialTheme.typography.bodySmall,
                    color = NuvioTheme.colors.TextSecondary
                )
            }

            if (!isReadOnly) Row(
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (repoScrapers.isNotEmpty()) {
                    Surface(
                        onClick = { onToggleAll(!anyEnabled) },
                        modifier = Modifier
                            .onFocusChanged { isToggleFocused = it.isFocused }
                            .semantics {
                                role = Role.Switch
                                toggleableState = if (anyEnabled) ToggleableState.On else ToggleableState.Off
                            },
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = repoActionContainer,
                            focusedContainerColor = repoActionFocusedContainer
                        ),
                        border = ClickableSurfaceDefaults.border(
                            focusedBorder = if (notflix) {
                                Border.None
                            } else {
                                Border(
                                    border = NuvioTheme.focusRing.border(NuvioTheme.spacing.xxs),
                                    shape = RoundedCornerShape(NuvioTheme.radii.md)
                                )
                            }
                        ),
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(NuvioTheme.radii.md)),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = NuvioTheme.spacing.md, vertical = NuvioTheme.spacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "$enabledCount/${repoScrapers.size}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (notflix) {
                                    when {
                                        isToggleFocused -> spec.Background
                                        anyEnabled -> spec.Accent
                                        else -> spec.Secondary
                                    }
                                } else if (anyEnabled) {
                                    NuvioTheme.colors.Secondary
                                } else {
                                    NuvioTheme.colors.TextSecondary
                                }
                            )
                            Switch(
                                checked = anyEnabled,
                                onCheckedChange = null,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = if (notflix) Color.White else NuvioTheme.colors.Secondary,
                                    checkedTrackColor = if (notflix) {
                                        spec.Accent
                                    } else {
                                        NuvioTheme.colors.Secondary.copy(alpha = 0.3f)
                                    }
                                )
                            )
                        }
                    }
                }

                Button(
                    onClick = onRefresh,
                    enabled = !isLoading,
                    modifier = Modifier
                        .onFocusChanged { isRefreshFocused = it.isFocused }
                        .semantics { role = Role.Button },
                    colors = ButtonDefaults.colors(
                        containerColor = repoActionContainer,
                        contentColor = repoActionContent,
                        focusedContainerColor = repoActionFocusedContainer,
                        focusedContentColor = repoActionFocusedContent
                    ),
                    shape = ButtonDefaults.shape(RoundedCornerShape(NuvioTheme.radii.md))
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.cd_refresh)
                    )
                }

                Button(
                    onClick = onRemove,
                    enabled = !isLoading,
                    modifier = Modifier
                        .focusRequester(removeFocusRequester)
                        .onFocusChanged { isRemoveFocused = it.isFocused }
                        .semantics { role = Role.Button },
                    colors = ButtonDefaults.colors(
                        containerColor = repoActionContainer,
                        contentColor = repoActionContent,
                        focusedContainerColor = repoActionFocusedContainer,
                        focusedContentColor = repoDangerFocusedContent
                    ),
                    shape = ButtonDefaults.shape(RoundedCornerShape(NuvioTheme.radii.md))
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = stringResource(R.string.cd_remove)
                    )
                }
            }
        }
        if (notflix) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(spec.Divider)
            )
        }
    }
}

@Composable
internal fun ScraperCard(
    scraper: ScraperInfo,
    onToggle: (Boolean) -> Unit,
    onTest: () -> Unit,
    isTesting: Boolean,
    testResults: List<LocalScraperResult>?,
    testDiagnostics: com.nuvio.tv.core.plugin.TestDiagnostics? = null,
    isReadOnly: Boolean = false
) {
    var showResults by remember { mutableStateOf(false) }
    var isTestFocused by remember { mutableStateOf(false) }
    var isToggleFocused by remember { mutableStateOf(false) }
    // M50: same flat Notflix row as the repositories, with the scraper logo at 40 dp.
    val notflix = com.nuvio.tv.ui.appearance.LocalNotflixPresentation.current.active
    val spec = com.nuvio.tv.ui.appearance.NotflixVisualSpec
    val scraperActionContainer = if (notflix) Color.Transparent else NuvioTheme.colors.Surface
    val scraperActionContent = if (notflix) spec.Secondary else NuvioTheme.colors.TextPrimary
    val scraperActionFocusedContainer = if (notflix) spec.Text else NuvioTheme.colors.FocusBackground
    val scraperActionFocusedContent = if (notflix) spec.Background else NuvioTheme.colors.Primary
    val isCardFocused = isTestFocused || isToggleFocused
    val cardBorderColor by animateColorAsState(
        targetValue = if (isCardFocused) NuvioTheme.colors.FocusRing else Color.Transparent,
        label = "scraperCardBorder"
    )
    val cardScale by animateFloatAsState(
        targetValue = if (isCardFocused) 1.01f else 1f,
        label = "scraperCardScale"
    )

    LaunchedEffect(testResults, testDiagnostics) {
        showResults = testResults != null || testDiagnostics != null
    }

    // Use Box instead of focusable Surface to allow child focus
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = if (notflix) 1f else cardScale
                scaleY = if (notflix) 1f else cardScale
            }
            .background(
                color = if (notflix) Color.Transparent else NuvioTheme.colors.BackgroundCard,
                shape = RoundedCornerShape(18.dp)
            )
            .border(
                width = if (isCardFocused && !notflix) NuvioTheme.spacing.xxs else NuvioTheme.spacing.none,
                color = if (notflix) Color.Transparent else cardBorderColor,
                shape = RoundedCornerShape(18.dp)
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(NuvioTheme.spacing.lg)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (notflix && !scraper.logo.isNullOrBlank()) {
                    coil3.compose.AsyncImage(
                        model = scraper.logo,
                        contentDescription = null,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        contentScale = ContentScale.Fit
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
                    ) {
                        Text(
                            text = scraper.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (notflix) spec.Text else NuvioTheme.colors.TextPrimary
                        )

                        // Type badges
                        scraper.supportedTypes.forEach { type ->
                            TypeBadge(type = type)
                        }
                    }

                    Spacer(modifier = Modifier.height(NuvioTheme.spacing.xs))

                    Text(
                        text = stringResource(R.string.plugin_version, scraper.version),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (notflix) spec.Secondary else NuvioTheme.colors.TextSecondary
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Test button
                    Button(
                        onClick = onTest,
                        enabled = !isTesting && scraper.enabled,
                        modifier = Modifier
                            .focusProperties { start = FocusRequester.Cancel }
                            .onFocusChanged { isTestFocused = it.isFocused }
                            .semantics { role = Role.Button },
                        colors = ButtonDefaults.colors(
                            containerColor = scraperActionContainer,
                            contentColor = scraperActionContent,
                            focusedContainerColor = scraperActionFocusedContainer,
                            focusedContentColor = scraperActionFocusedContent
                        ),
                        shape = ButtonDefaults.shape(RoundedCornerShape(NuvioTheme.radii.md))
                    ) {
                        if (isTesting) {
                            LoadingIndicator(modifier = Modifier.size(NuvioTheme.spacing.lg))
                        } else {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = stringResource(R.string.cd_test),
                                modifier = Modifier.size(NuvioTheme.spacing.lg)
                            )
                        }
                        Spacer(modifier = Modifier.width(NuvioTheme.spacing.xs))
                        Text(stringResource(R.string.plugin_test_btn))
                    }

                    // Enable toggle
                    if (!isReadOnly) {
                        // The card carries the name as visible text, but the toggle is its own
                        // node, so without this a screen reader hears only "switch, on".
                        val toggleLabel = stringResource(R.string.cd_enable_scraper, scraper.name)
                        Surface(
                            onClick = { onToggle(!scraper.enabled) },
                            modifier = Modifier
                                .onFocusChanged { isToggleFocused = it.isFocused }
                                .semantics {
                                    role = Role.Switch
                                    contentDescription = toggleLabel
                                    toggleableState = if (scraper.enabled) ToggleableState.On else ToggleableState.Off
                                },
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = scraperActionContainer,
                                focusedContainerColor = scraperActionFocusedContainer
                            ),
                            border = ClickableSurfaceDefaults.border(
                                focusedBorder = if (notflix) {
                                    Border.None
                                } else {
                                    Border(
                                        border = NuvioTheme.focusRing.border(NuvioTheme.spacing.xxs),
                                        shape = RoundedCornerShape(NuvioTheme.radii.md)
                                    )
                                }
                            ),
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(NuvioTheme.radii.md)),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Switch(
                                    checked = scraper.enabled,
                                    onCheckedChange = null,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = if (notflix) Color.White else NuvioTheme.colors.Secondary,
                                        checkedTrackColor = if (notflix) {
                                            spec.Accent
                                        } else {
                                            NuvioTheme.colors.Secondary.copy(alpha = 0.3f)
                                        }
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // Test results with diagnostics
            AnimatedVisibility(visible = showResults && (testResults != null || testDiagnostics != null)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = NuvioTheme.spacing.md)
                ) {
                    // Diagnostic steps — collapsible, click to expand/collapse
                    if (testDiagnostics != null && testDiagnostics.steps.isNotEmpty()) {
                        var diagnosticsExpanded by remember { mutableStateOf(false) }
                        Surface(
                            onClick = { diagnosticsExpanded = !diagnosticsExpanded },
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = NuvioTheme.colors.Surface,
                                focusedContainerColor = NuvioTheme.colors.Surface,
                                contentColor = NuvioTheme.colors.TextSecondary,
                                focusedContentColor = NuvioTheme.colors.TextSecondary
                            ),
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
                            border = ClickableSurfaceDefaults.border(
                                focusedBorder = Border(
                                    BorderStroke(NuvioTheme.spacing.xxs, NuvioTheme.colors.Primary),
                                    shape = RoundedCornerShape(6.dp)
                                )
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { role = Role.Button }
                        ) {
                            Column(modifier = Modifier.padding(NuvioTheme.spacing.sm)) {
                                Text(
                                    text = if (diagnosticsExpanded) stringResource(R.string.plugin_diagnostics_collapse) else stringResource(R.string.plugin_diagnostics_expand),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = NuvioTheme.colors.TextTertiary
                                )
                                androidx.compose.animation.AnimatedVisibility(visible = diagnosticsExpanded) {
                                    Text(
                                        text = testDiagnostics.steps.joinToString("\n"),
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(top = NuvioTheme.spacing.xs)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(NuvioTheme.spacing.sm))
                    }

                    Text(
                        text = stringResource(R.string.plugin_test_results, testResults?.size ?: 0),
                        style = MaterialTheme.typography.bodySmall,
                        color = NuvioTheme.colors.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(NuvioTheme.spacing.sm))

                    testResults?.take(3)?.forEach { result ->
                        TestResultItem(result = result)
                        Spacer(modifier = Modifier.height(NuvioTheme.spacing.xs))
                    }

                    if ((testResults?.size ?: 0) > 3) {
                        Text(
                            text = stringResource(R.string.plugin_and_more, testResults!!.size - 3),
                            style = MaterialTheme.typography.bodySmall,
                            color = NuvioTheme.colors.TextSecondary
                        )
                    }
                }
            }
        }
        if (notflix) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(spec.Divider)
            )
        }
    }
}

@Composable
private fun TypeBadge(type: String) {
    val color = when (type.lowercase()) {
        "movie" -> Color(0xFF4CAF50)
        "series", "show", "tv" -> Color(0xFF2196F3)
        else -> NuvioTheme.colors.TextSecondary
    }

    Box(
        modifier = Modifier
            .background(
                color = color.copy(alpha = 0.2f),
                shape = RoundedCornerShape(NuvioTheme.radii.xs)
            )
            .padding(horizontal = 6.dp, vertical = NuvioTheme.spacing.xxs)
    ) {
        Text(
            text = type.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = color
        )
    }
}

@Composable
private fun TestResultItem(result: LocalScraperResult) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = NuvioTheme.colors.Surface,
                shape = RoundedCornerShape(6.dp)
            )
            .padding(NuvioTheme.spacing.sm)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = result.title,
                    style = MaterialTheme.typography.bodySmall,
                    color = NuvioTheme.colors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                result.quality?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = NuvioTheme.colors.Primary
                    )
                }
            }

            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = NuvioPrimitives.success,
                modifier = Modifier.size(NuvioTheme.spacing.lg)
            )
        }
    }
}


@Composable
internal fun EmptyState(
    message: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = NuvioTheme.colors.TextSecondary,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
internal fun MessageOverlay(
    successMessage: String?,
    errorMessage: String?
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(NuvioTheme.spacing.xl),
        contentAlignment = Alignment.BottomCenter
    ) {
        AnimatedVisibility(
            visible = successMessage != null || errorMessage != null,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            val isSuccess = successMessage != null
            val message = successMessage ?: errorMessage ?: ""

            Surface(
                onClick = { },
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = if (isSuccess)
                        NuvioPrimitives.green700.copy(alpha = 0.9f)
                    else
                        NuvioPrimitives.red600.copy(alpha = 0.9f)
                ),
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(NuvioTheme.radii.md))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = NuvioTheme.spacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
                ) {
                    Icon(
                        imageVector = if (isSuccess) Icons.Default.Check else Icons.Default.Close,
                        contentDescription = null,
                        tint = Color.White
                    )
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White
                    )
                }
            }
        }
    }
}

private fun formatDate(timestamp: Long): String {
    val locale = Locale.getDefault()
    return SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(locale, "dMMMy"), locale).format(Date(timestamp))
}
