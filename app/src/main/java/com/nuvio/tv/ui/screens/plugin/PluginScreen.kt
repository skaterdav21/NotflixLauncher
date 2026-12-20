@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.plugin

import com.nuvio.tv.ui.theme.NuvioTheme

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.focus.focusRestorer
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.domain.model.PluginRepository
import com.nuvio.tv.ui.components.NuvioDialog
import kotlinx.coroutines.delay
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R

@Composable
fun PluginScreen(
    viewModel: PluginViewModel = hiltViewModel(),
    onBackPress: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()

    BackHandler { onBackPress() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NuvioTheme.colors.Background)
    ) {
        PluginScreenContent(
            uiState = uiState,
            viewModel = viewModel
        )
    }
}

@Composable
fun PluginScreenContent(
    uiState: PluginUiState = PluginUiState(),
    viewModel: PluginViewModel = hiltViewModel(),
    showHeader: Boolean = true
) {
    var repoUrl by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val manageFromPhoneFocusRequester = remember { FocusRequester() }
    val deleteDialogFocusRequester = remember { FocusRequester() }
    val pluginGroupingFocusRequester = remember { FocusRequester() }
    val repoDeleteFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    var repoPendingDeletion by remember { mutableStateOf<PluginRepository?>(null) }
    var repoRefocusRequester by remember { mutableStateOf<FocusRequester?>(null) }
    var hasEnteredQrMode by remember { mutableStateOf(false) }

    LaunchedEffect(repoPendingDeletion) {
        if (repoPendingDeletion != null) {
            repeat(2) { withFrameNanos { } }
            runCatching { deleteDialogFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(repoRefocusRequester) {
        val requester = repoRefocusRequester ?: return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        runCatching { requester.requestFocus() }
        repoRefocusRequester = null
    }

    DisposableEffect(Unit) {
        onDispose { viewModel.stopQrMode() }
    }

    LaunchedEffect(uiState.isQrModeActive) {
        if (uiState.isQrModeActive) {
            hasEnteredQrMode = true
        } else if (hasEnteredQrMode && uiState.pendingRepoChange == null) {
            repeat(2) { withFrameNanos { } }
            manageFromPhoneFocusRequester.requestFocus()
            hasEnteredQrMode = false
        }
    }

    // Clear messages after delay
    LaunchedEffect(uiState.successMessage) {
        if (uiState.successMessage != null) {
            delay(3000)
            viewModel.onEvent(PluginUiEvent.ClearSuccess)
        }
    }

    LaunchedEffect(uiState.errorMessage) {
        if (uiState.errorMessage != null) {
            delay(5000)
            viewModel.onEvent(PluginUiEvent.ClearError)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NuvioTheme.colors.Background)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = NuvioTheme.spacing.xxxl, vertical = NuvioTheme.spacing.xl)
        ) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = NuvioTheme.spacing.xxl),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg),
                modifier = Modifier
                    .fillMaxSize()
                    .focusRestorer(manageFromPhoneFocusRequester)
            ) {
            if (viewModel.isReadOnly) {
                item {
                    androidx.compose.material3.Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = androidx.compose.material3.CardDefaults.cardColors(
                            containerColor = androidx.compose.ui.graphics.Color(0xFF1A3A5C)
                        ),
                        shape = RoundedCornerShape(NuvioTheme.radii.md)
                    ) {
                        androidx.tv.material3.Text(
                            text = stringResource(R.string.plugin_readonly_notice),
                            style = androidx.tv.material3.MaterialTheme.typography.bodyMedium,
                            color = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextSecondary,
                            modifier = Modifier.padding(NuvioTheme.spacing.lg)
                        )
                    }
                }
            }

            if (!viewModel.isReadOnly) {
                item {
                    AddRepositoryInline(
                        url = repoUrl,
                        onUrlChange = { repoUrl = it },
                        onConfirm = {
                            if (repoUrl.isNotBlank()) {
                                viewModel.onEvent(PluginUiEvent.AddRepository(repoUrl))
                                repoUrl = ""
                            }
                        },
                        isLoading = uiState.isAddingRepo
                    )
                }

                // Manage from phone card
                item {
                    ManageFromPhoneCard(
                        onClick = { viewModel.onEvent(PluginUiEvent.StartQrMode) },
                        focusRequester = manageFromPhoneFocusRequester
                    )
                }
            }

            item {
                PluginsEnabledCard(
                    pluginsEnabled = uiState.pluginsEnabled,
                    isReadOnly = viewModel.isReadOnly,
                    onPluginsEnabledChange = { viewModel.onEvent(PluginUiEvent.SetPluginsEnabled(it)) }
                )
            }

            item {
                PluginStreamGroupingCard(
                    groupStreamsByRepository = uiState.groupStreamsByRepository,
                    isReadOnly = viewModel.isReadOnly,
                    focusRequester = pluginGroupingFocusRequester,
                    onGroupStreamsByRepositoryChange = {
                        viewModel.onEvent(PluginUiEvent.SetGroupStreamsByRepository(it))
                    }
                )
            }

            // Repositories section
            item {
                Text(
                    text = stringResource(R.string.plugin_repositories_section, uiState.repositories.size),
                    style = MaterialTheme.typography.titleLarge,
                    color = NuvioTheme.colors.TextPrimary
                )
            }

            if (uiState.repositories.isEmpty()) {
                item {
                    EmptyState(
                        message = stringResource(R.string.plugin_no_repos),
                        modifier = Modifier.padding(vertical = NuvioTheme.spacing.xl)
                    )
                }
            }

            items(uiState.repositories, key = { it.id }) { repo ->
                val repoScrapers = uiState.scrapers.filter { it.repositoryId == repo.id }
                RepositoryCard(
                    repository = repo,
                    repoScrapers = repoScrapers,
                    onRefresh = { viewModel.onEvent(PluginUiEvent.RefreshRepository(repo.id)) },
                    onRemove = { repoPendingDeletion = repo },
                    onToggleAll = { enabled ->
                        viewModel.onEvent(PluginUiEvent.ToggleAllScrapersForRepo(repo.id, enabled))
                    },
                    removeFocusRequester = repoDeleteFocusRequesters.getOrPut(repo.id) { FocusRequester() },
                    isLoading = uiState.isLoading,
                    isReadOnly = viewModel.isReadOnly
                )
            }

            // Scrapers section
            if (uiState.scrapers.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(NuvioTheme.spacing.lg))
                    Text(
                        text = stringResource(R.string.plugin_providers_section, uiState.scrapers.size),
                        style = MaterialTheme.typography.titleLarge,
                        color = NuvioTheme.colors.TextPrimary
                    )
                }

                items(uiState.scrapers, key = { it.id }) { scraper ->
                    ScraperCard(
                        scraper = scraper,
                        onToggle = { enabled ->
                            viewModel.onEvent(PluginUiEvent.ToggleScraper(scraper.id, enabled))
                        },
                        onTest = { viewModel.onEvent(PluginUiEvent.TestScraper(scraper.id)) },
                        isTesting = uiState.isTesting && uiState.testScraperId == scraper.id,
                        testResults = if (uiState.testScraperId == scraper.id) uiState.testResults else null,
                        testDiagnostics = if (uiState.testScraperId == scraper.id) uiState.testDiagnostics else null,
                        isReadOnly = viewModel.isReadOnly
                    )
                }
            }
            }
        }

    // Success/Error Messages
    MessageOverlay(
        successMessage = uiState.successMessage,
        errorMessage = uiState.errorMessage
    )

    if (uiState.isQrModeActive || uiState.pendingRepoChange != null || uiState.pendingScraperEnable != null) {
        if (uiState.isQrModeActive) {
            QrCodeOverlay(
                qrBitmap = uiState.qrCodeBitmap,
                serverUrl = uiState.serverUrl,
                onClose = { viewModel.onEvent(PluginUiEvent.StopQrMode) },
                hasPendingChange = uiState.pendingRepoChange != null
            )
        }

        uiState.pendingRepoChange?.let { pending ->
            ConfirmRepoChangesDialog(
                pendingChange = pending,
                onConfirm = { viewModel.onEvent(PluginUiEvent.ConfirmPendingRepoChange) },
                onReject = { viewModel.onEvent(PluginUiEvent.RejectPendingRepoChange) }
            )
        }

        uiState.pendingScraperEnable?.let { pending ->
            ConfirmScraperEnableDialog(
                scraperName = pending.scraperName,
                onConfirm = { viewModel.onEvent(PluginUiEvent.ConfirmPendingScraperEnable) },
                onDismiss = { viewModel.onEvent(PluginUiEvent.DismissPendingScraperEnable) }
            )
        }
    }

    repoPendingDeletion?.let { repo ->
        NuvioDialog(
            onDismiss = {
                repoRefocusRequester = repoDeleteFocusRequesters[repo.id]
                repoPendingDeletion = null
            },
            title = stringResource(R.string.plugin_repo_delete_confirm_title),
            subtitle = stringResource(R.string.plugin_repo_delete_confirm_message),
            suppressFirstKeyUp = false
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md, Alignment.End)
            ) {
                Button(
                    onClick = {
                        repoRefocusRequester = repoDeleteFocusRequesters[repo.id]
                        repoPendingDeletion = null
                    },
                    modifier = Modifier
                        .focusRequester(deleteDialogFocusRequester)
                        .semantics { role = Role.Button }
                ) {
                    Text(stringResource(R.string.plugin_repo_delete_no))
                }
                Button(
                    onClick = {
                        val index = uiState.repositories.indexOfFirst { it.id == repo.id }
                        val neighborId = uiState.repositories.getOrNull(index + 1)?.id
                            ?: uiState.repositories.getOrNull(index - 1)?.id
                        repoRefocusRequester = neighborId?.let { repoDeleteFocusRequesters[it] }
                            ?: pluginGroupingFocusRequester
                        viewModel.onEvent(PluginUiEvent.RemoveRepository(repo.id))
                        repoPendingDeletion = null
                    },
                    modifier = Modifier.semantics { role = Role.Button }
                ) {
                    Text(stringResource(R.string.plugin_repo_delete_yes))
                }
            }
        }
    }
    }
}
