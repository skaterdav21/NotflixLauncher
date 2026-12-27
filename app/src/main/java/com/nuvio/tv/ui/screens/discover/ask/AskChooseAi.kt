@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.discover.ask

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.ui.components.OpenLinkButton
import com.nuvio.tv.R
import com.nuvio.tv.core.discover.ask.AskProvider
import com.nuvio.tv.ui.screens.discover.discoverReadingStyle
import com.nuvio.tv.ui.theme.NuvioTheme

internal fun AskProvider.initial(): String? = when (this) {
    AskProvider.OPENROUTER -> "OR"
    AskProvider.GEMINI -> "G"
    AskProvider.CHATGPT -> "O"
    AskProvider.CLAUDE -> "C"
    AskProvider.GROQ -> null
}

internal fun AskProvider.tileColor(): Color = when (this) {
    AskProvider.OPENROUTER -> Color(0xFFC8553D)  // theme-check: ok: the provider's own tile
    AskProvider.GEMINI -> Color(0xFF4A5BD0)  // theme-check: ok: the provider's own tile
    AskProvider.GROQ -> Color(0xFF0E8A8A)  // theme-check: ok: the provider's own tile
    AskProvider.CHATGPT -> Color(0xFF2F7D4F)  // theme-check: ok: the provider's own tile
    AskProvider.CLAUDE -> Color(0xFF8A5CD6)  // theme-check: ok: the provider's own tile
}

@Composable
internal fun ProviderMark(provider: AskProvider, size: Dp) {
    Box(
        Modifier.size(size).background(provider.tileColor(), RoundedCornerShape(NuvioTheme.radii.sm)),
        contentAlignment = Alignment.Center
    ) {
        val letter = provider.initial()
        if (letter == null) {
            Icon(painterResource(R.drawable.ic_ai_groq), null, Modifier.size(size * 0.62f), tint = Color.White)  // theme-check: ok: the provider's own tile
        } else {
            Text(
                letter,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = (size.value * (if (letter.length > 1) 0.38f else 0.48f)).sp),
                color = Color.White,  // theme-check: ok: the provider's own tile
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
internal fun ChooseAiContent(state: AskUiState, viewModel: AskViewModel) {
    val requesters = remember { HashMap<AskProvider, FocusRequester>() }
    fun requester(provider: AskProvider) = requesters.getOrPut(provider) { FocusRequester() }
    val test = remember { FocusRequester() }
    val hasKey = state.selected in state.keys.configs
    LaunchedEffect(state.keys.configs.size) { runCatching { requester(state.selected).requestFocus() } }

    val background = NuvioTheme.colors.Background
    PosterWall(
        posters = state.wall,
        drift = false,
        scrim = Brush.horizontalGradient(0f to background.copy(alpha = .97f), .6f to background.copy(alpha = .9f), 1f to background.copy(alpha = .76f))
    )
    val providers: @Composable (Modifier) -> Unit = { part ->
        Column(part) {
            Eyebrow(stringResource(R.string.discover_question_search_line))
            Spacer(Modifier.height(NuvioTheme.spacing.xs))
            Text(stringResource(R.string.discover_ai_title), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = NuvioTheme.colors.TextPrimary)
            Spacer(Modifier.height(NuvioTheme.spacing.xs))
            Text(
                stringResource(R.string.discover_ai_stored_lead),
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextSecondary
            )
            Spacer(Modifier.height(NuvioTheme.spacing.lg))
            Column(verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)) {
                AskProvider.entries.forEach { provider ->
                    ProviderRow(
                        provider = provider,
                        hasKey = provider in state.keys.configs,
                        inUse = provider == state.keys.active,
                        onClick = { viewModel.selectProvider(provider) },
                        onFocused = { viewModel.lookAtProvider(provider) },
                        modifier = Modifier
                            .focusRequester(requester(provider))
                            .focusProperties {
                                end = if (hasKey) test else FocusRequester.Cancel
                                start = FocusRequester.Cancel
                            }
                    )
                }
            }
        }
    }
    val keyPanel: @Composable (Modifier) -> Unit = { part ->
        val shape = RoundedCornerShape(NuvioTheme.radii.xl)
        val oneKeyInUse = hasKey && state.selected == AskProvider.OPENROUTER
        Column(
            modifier = part.askGlass(shape).padding(NuvioTheme.spacing.xl),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
        ) {
            if (oneKeyInUse) {
                OneKeyPanel(state, viewModel, Modifier.focusRequester(test).focusProperties { start = requester(state.selected) })
                return@Column
            }
            state.phoneQr?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = stringResource(R.string.cd_qr_code),
                    modifier = Modifier.size(150.dp).clip(RoundedCornerShape(NuvioTheme.radii.sm))
                )
                state.phoneUrl?.let { link -> OpenLinkButton(link, page = link) }
            }
            Text(
                stringResource(R.string.discover_ai_add_title, state.selected.displayName()),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = NuvioTheme.colors.TextPrimary
            )
            Column(verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)) {
                listOf(R.string.discover_ai_step_1, R.string.discover_ai_step_2, R.string.discover_ai_step_3).forEachIndexed { index, step ->
                    Text("${index + 1}. ${stringResource(step)}", style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary)
                }
            }
            if (state.selected == AskProvider.OPENROUTER) {
                Text(stringResource(R.string.discover_ai_openrouter_add_note), style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary)
            }
            state.phoneError?.let { Text(it, style = discoverReadingStyle(), color = NuvioTheme.colors.Error) }
            state.testMessage?.let { message ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)) {
                    if (state.testGood) Icon(Icons.Filled.Check, null, Modifier.size(22.dp), tint = NuvioTheme.colors.Success)
                    Text(message, style = MaterialTheme.typography.bodyMedium, color = if (state.testGood) NuvioTheme.colors.Success else NuvioTheme.colors.Error)
                }
            }
            if (hasKey) {
                Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
                    AskButton(
                        stringResource(if (state.testing) R.string.discover_ai_testing else R.string.discover_ai_test),
                        viewModel::testSelected,
                        Modifier.focusRequester(test).focusProperties { start = requester(state.selected) },
                        enabled = !state.testing
                    )
                    AskButton(stringResource(R.string.discover_ai_remove), viewModel::removeSelectedKey)
                }
            }
        }
    }
    val page = Modifier
        .fillMaxSize()
        .padding(pagePadding())
        .verticalScroll(rememberScrollState())
        .padding(ASK_FOCUS_ROOM)
    if (com.nuvio.tv.mobile.rememberIsMobileView()) Column(page, verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xl)) {
        providers(Modifier.fillMaxWidth())
        keyPanel(Modifier.fillMaxWidth())
    } else Row(page, horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xl)) {
        providers(Modifier.weight(1.25f))
        keyPanel(Modifier.weight(1f))
    }
}

/** An OpenRouter key in use: what it runs, and that Nuvio chooses the AI for each job. */
@Composable
private fun OneKeyPanel(state: AskUiState, viewModel: AskViewModel, testModifier: Modifier) {
    state.testMessage?.let { message ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)) {
            if (state.testGood) Icon(Icons.Filled.Check, null, Modifier.size(18.dp), tint = NuvioTheme.colors.Success)
            Text(message, style = MaterialTheme.typography.bodySmall, color = if (state.testGood) NuvioTheme.colors.Success else NuvioTheme.colors.Error)
        }
    }
    if (state.keys.active == AskProvider.OPENROUTER) {
        Text(
            stringResource(R.string.discover_ai_openrouter_runs_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = NuvioTheme.colors.TextPrimary
        )
        Column {
            Text(stringResource(R.string.discover_ai_openrouter_job_discover), style = MaterialTheme.typography.bodyLarge, color = NuvioTheme.colors.TextPrimary)
            Text(stringResource(R.string.discover_ai_openrouter_job_discover_sub), style = MaterialTheme.typography.bodySmall, color = NuvioTheme.colors.TextSecondary)
        }
    } else {
        Text(stringResource(R.string.discover_ai_openrouter_runs_none), style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary)
    }
    Text(stringResource(R.string.discover_ai_openrouter_choice), style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary)
    state.phoneQr?.let {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = stringResource(R.string.cd_qr_code),
                modifier = Modifier.size(96.dp).clip(RoundedCornerShape(NuvioTheme.radii.sm))
            )
            Column(verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)) {
                Text(stringResource(R.string.discover_ai_openrouter_replace), style = MaterialTheme.typography.bodySmall, color = NuvioTheme.colors.TextSecondary)
                state.phoneUrl?.let { link -> OpenLinkButton(link, page = link) }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
        AskButton(
            stringResource(if (state.testing) R.string.discover_ai_testing else R.string.discover_ai_test),
            viewModel::testSelected,
            testModifier,
            enabled = !state.testing
        )
        AskButton(stringResource(R.string.discover_ai_remove), viewModel::removeSelectedKey)
    }
}

@Composable
private fun ProviderRow(
    provider: AskProvider,
    hasKey: Boolean,
    inUse: Boolean,
    onClick: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(NuvioTheme.radii.lg)
    val secondary = NuvioTheme.colors.Secondary
    val name = provider.displayName()
    val sub = stringResource(
        when (provider) {
            AskProvider.OPENROUTER -> R.string.discover_ai_openrouter_line
            AskProvider.GEMINI -> R.string.discover_ai_gemini_line
            AskProvider.GROQ -> R.string.discover_ai_groq_line
            AskProvider.CHATGPT -> R.string.discover_ai_chatgpt_line
            AskProvider.CLAUDE -> R.string.discover_ai_claude_line
        }
    )
    val badge = stringResource(
        when {
            inUse -> R.string.discover_ai_in_use
            hasKey -> R.string.discover_ai_key_added
            provider.freeTier -> R.string.discover_ai_free
            else -> R.string.discover_ai_paid
        }
    )
    AskCard(
        onClick = onClick,
        onFocused = onFocused,
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        focusedFill = secondary.copy(alpha = .22f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = NuvioTheme.spacing.md, vertical = NuvioTheme.spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)
        ) {
            ProviderMark(provider, 36.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)) {
                Text(
                    name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = NuvioTheme.colors.TextPrimary
                )
                Text(sub, style = MaterialTheme.typography.bodySmall, color = NuvioTheme.colors.TextSecondary)
            }
            if (inUse) {
                Text(
                    badge,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = NuvioTheme.colors.OnSecondary,
                    modifier = Modifier.background(secondary, RoundedCornerShape(NuvioTheme.radii.xl)).padding(horizontal = NuvioTheme.spacing.sm, vertical = NuvioTheme.spacing.xxs)
                )
            } else {
                Text(badge, style = MaterialTheme.typography.bodySmall, color = NuvioTheme.colors.TextSecondary)
            }
        }
    }
}
