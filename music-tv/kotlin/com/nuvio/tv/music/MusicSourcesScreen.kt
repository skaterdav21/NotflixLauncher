/*
 * Nuvio One by zoga2o3-ops, samde and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicSourcesScreen.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import com.nuvio.tv.ui.components.pageBackground
import com.nuvio.tv.ui.util.tryRequestFocus

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.core.util.knownText
import com.nuvio.tv.livetv.ui.plainError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings → Music sources.
 *
 * Addons are plain HTTP JSON servers: Nuvio reads their manifest, asks `/search` for tracks and
 * `/stream/{id}` for audio. Nothing an addon serves is downloaded or executed as code.
 */
@Composable
internal fun MusicSourcesScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val addons by MusicAddonRegistry.configs.collectAsState()
    val lossless by MusicLosslessOutput.state.collectAsState()
    val preferAddons by MusicSettings.preferAddonSources.collectAsState()
    val scope = rememberCoroutineScope()
    val closeFocus = remember { FocusRequester() }
    val addFocus = remember { FocusRequester() }

    var url by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var testingId by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        MusicAddonRegistry.init(context)
        MusicLosslessOutput.init(context)
        MusicLosslessOutput.refresh()
        MusicSettings.init(context)
        withFrameNanos { }
        closeFocus.tryRequestFocus()
    }
    BackHandler(onBack = onClose)

    fun report(text: String, error: Boolean = false) {
        message = text
        messageIsError = error
    }

    Box(Modifier.fillMaxSize().pageBackground(NuvioTheme.colors.Page)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 26.dp, vertical = 8.dp)) {
            MusicPageHeader(
                title = stringResource(R.string.music_integrations_sources),
                subtitle = stringResource(R.string.music_sources_subtitle),
                onBack = onClose,
                backFocus = closeFocus,
                actions = {
                    Text(
                        text = if (addons.isEmpty()) stringResource(R.string.music_sources_none_added)
                        else stringResource(R.string.music_sources_added_count, addons.size),
                        color = MusicPalette.textMuted,
                        fontSize = MusicType.Small
                    )
                }
            )

            Spacer(Modifier.height(6.dp))
            Text(
                text = lossless.via?.takeIf { lossless.capable }
                    ?.let { stringResource(R.string.music_lossless_via, stringResource(it.labelRes)) }
                    ?: stringResource(R.string.music_lossless_no),
                color = if (lossless.capable) MusicPalette.accent else MusicPalette.textMuted,
                fontSize = MusicType.Tiny,
                modifier = Modifier.padding(start = 4.dp)
            )

            Spacer(Modifier.height(14.dp))

            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                MusicServiceCard(
                    icon = Icons.Default.Add,
                    tint = MusicPalette.accent,
                    title = stringResource(R.string.music_sources_add_title),
                    subtitle = stringResource(R.string.music_sources_add_subtitle)
                ) {
                    MusicTextField(
                        label = stringResource(R.string.music_sources_addon_url),
                        value = url,
                        placeholder = stringResource(R.string.music_example_addon),
                        onValueChange = { url = it },
                        modifier = Modifier.fillMaxWidth(),
                        downFocus = addFocus
                    )
                    Spacer(Modifier.height(NuvioTheme.spacing.md))
                    MusicButton(
                        icon = Icons.Default.Add,
                        label = if (working) stringResource(R.string.music_sources_checking)
                        else stringResource(R.string.music_sources_test_add),
                        modifier = Modifier.focusRequester(addFocus),
                        enabled = !working,
                        onClick = {
                            if (url.isBlank()) {
                                report(context.getString(R.string.music_sources_paste_url_first), error = true)
                            } else if (!working) {
                                working = true
                                report("")
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        MusicAddonRegistry.add(url)
                                    }
                                    result.fold(
                                        onSuccess = { addon ->
                                            url = ""
                                            report(context.getString(R.string.music_sources_added_name, addon.name))
                                        },
                                        onFailure = { error ->
                                            report(
                                                plainError(context, error, context.getString(R.string.music_sources_add_failed)),
                                                error = true
                                            )
                                        }
                                    )
                                    working = false
                                }
                            }
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.music_sources_protocol_help),
                        color = MusicPalette.textMuted,
                        fontSize = MusicType.Tiny,
                        lineHeight = MusicType.SmallLine
                    )
                }

                MusicServiceCard(
                    icon = Icons.Default.PlayArrow,
                    tint = MusicPalette.accent,
                    title = stringResource(R.string.music_sources_prefer_title),
                    subtitle = if (preferAddons) {
                        stringResource(R.string.music_sources_prefer_on_subtitle)
                    } else {
                        stringResource(R.string.music_sources_prefer_off_subtitle)
                    }
                ) {
                    MusicButton(
                        icon = Icons.Default.PlayArrow,
                        label = if (preferAddons) stringResource(R.string.music_sources_on)
                        else stringResource(R.string.music_sources_off),
                        active = preferAddons,
                        onClick = {
                            MusicSettings.setPreferAddonSources(!preferAddons)
                            report(
                                context.getString(
                                    if (preferAddons) R.string.music_sources_substitution_off
                                    else R.string.music_sources_substitution_on
                                )
                            )
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.music_sources_prefer_help),
                        color = MusicPalette.textMuted,
                        fontSize = MusicType.Tiny,
                        lineHeight = MusicType.SmallLine
                    )
                }

                if (addons.isEmpty()) {
                    MusicServiceCard(
                        icon = Icons.Default.Cloud,
                        tint = MusicPalette.accent,
                        title = stringResource(R.string.music_sources_none_title),
                        subtitle = stringResource(R.string.music_sources_none_subtitle)
                    ) {
                        Text(
                            text = stringResource(R.string.music_sources_none_help),
                            color = MusicPalette.textSecondary,
                            fontSize = MusicType.Small,
                            lineHeight = MusicType.SmallLine
                        )
                    }
                } else {
                    addons.forEach { addon ->
                        MusicServiceCard(
                            icon = Icons.Default.MusicNote,
                            tint = if (addon.enabled) MusicPalette.accent else MusicPalette.textMuted,
                            title = addon.name,
                            subtitle = addon.baseUrl
                        ) {
                            MusicActions {
                                addon.qualities.takeIf { it.size > 1 }?.let { options ->
                                    val currentIndex = options
                                        .indexOfFirst { it.value == addon.quality }
                                        .coerceAtLeast(0)
                                    MusicButton(
                                        icon = Icons.Default.MusicNote,
                                        label = stringResource(R.string.music_sources_quality, options[currentIndex].label),
                                        onClick = {
                                            val next = options[(currentIndex + 1) % options.size]
                                            MusicAddonRegistry.setQuality(addon.id, next.value)
                                            report(
                                                context.getString(
                                                    R.string.music_sources_quality_ask,
                                                    addon.name,
                                                    next.label
                                                )
                                            )
                                        }
                                    )
                                }
                                MusicButton(
                                    icon = Icons.Default.Cloud,
                                    label = if (testingId == addon.id) stringResource(R.string.music_sources_checking)
                                    else stringResource(R.string.plugin_test_btn),
                                    enabled = testingId == null,
                                    onClick = {
                                        testingId = addon.id
                                        report("")
                                        scope.launch {
                                            val result = withContext(Dispatchers.IO) {
                                                MusicAddonRegistry.test(addon.baseUrl)
                                            }
                                            result.fold(
                                                onSuccess = { manifest ->
                                                    report(
                                                        if (manifest.version.isBlank()) {
                                                            context.getString(
                                                                R.string.music_sources_answered,
                                                                manifest.displayName
                                                            )
                                                        } else {
                                                            context.getString(
                                                                R.string.music_sources_answered_version,
                                                                manifest.displayName,
                                                                manifest.version
                                                            )
                                                        }
                                                    )
                                                },
                                                onFailure = { error ->
                                                    report(
                                                        plainError(context, error, context.getString(R.string.music_sources_no_answer)),
                                                        error = true
                                                    )
                                                }
                                            )
                                            testingId = null
                                        }
                                    }
                                )
                                MusicButton(
                                    icon = Icons.Default.MusicNote,
                                    label = if (addon.enabled) stringResource(R.string.sentry_turn_off)
                                    else stringResource(R.string.sentry_turn_on),
                                    onClick = {
                                        MusicAddonRegistry.setEnabled(addon.id, !addon.enabled)
                                        report(
                                            context.getString(
                                                if (addon.enabled) R.string.music_sources_is_off
                                                else R.string.music_sources_is_on,
                                                addon.name
                                            )
                                        )
                                    }
                                )
                                MusicButton(
                                    icon = Icons.Default.Delete,
                                    label = stringResource(R.string.web_btn_remove),
                                    onClick = {
                                        MusicAddonRegistry.remove(addon.id)
                                        report(context.getString(R.string.music_sources_removed, addon.name))
                                    }
                                )
                            }
                            if (!addon.enabled) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = stringResource(R.string.music_sources_skipped),
                                    color = MusicPalette.textMuted,
                                    fontSize = MusicType.Tiny
                                )
                            }
                            if (addon.requiresLossless) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = if (lossless.capable) {
                                        stringResource(R.string.music_sources_lossless_only)
                                    } else {
                                        stringResource(R.string.music_sources_lossless_needed)
                                    },
                                    color = if (lossless.capable) MusicPalette.textMuted
                                    else MusicPalette.error,
                                    fontSize = MusicType.Tiny
                                )
                            }
                        }
                    }
                }

                message?.takeIf { it.isNotBlank() }?.let { text ->
                    Text(
                        text = knownText(text),
                        color = if (messageIsError) MusicPalette.error else MusicPalette.accent,
                        fontSize = MusicType.Small,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
        }
    }
}

