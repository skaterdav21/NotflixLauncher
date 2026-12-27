/*
 * Nuvio One by zoga2o3-ops and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicWebDavScreen.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import com.nuvio.tv.ui.components.pageBackground
import com.nuvio.tv.ui.components.listTopFade
import com.nuvio.tv.ui.util.tryRequestFocus

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.livetv.record.RecordingStorage
import com.nuvio.tv.mobile.mobileDp
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.music.bitchord.data.model.Song
import com.nuvio.tv.core.util.knownText
import com.nuvio.tv.livetv.ui.plainError
import com.nuvio.tv.ui.util.spokenHeading

/** Browse and stream a WebDAV music collection. */
@Composable
internal fun MusicWebDavScreen(
    onClose: () -> Unit,
    onPlay: (List<Song>, Int) -> Unit
) {
    val context = LocalContext.current
    val config by MusicWebDav.config.collectAsState()
    val closeFocus = remember { FocusRequester() }
    var editing by remember { mutableStateOf(false) }
    var showPhone by remember { mutableStateOf(false) }
    var browseUrl by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<WebDavEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        MusicWebDav.init(context)
        withFrameNanos { }
        closeFocus.tryRequestFocus()
    }

    LaunchedEffect(config.configured) {
        if (!config.configured) {
            editing = true
            browseUrl = ""
        } else {
            editing = false
            if (browseUrl.isBlank()) browseUrl = config.url
        }
    }

    val folderError = stringResource(R.string.music_webdav_folder_error)
    LaunchedEffect(config.configured, browseUrl, reload) {
        if (!config.configured || browseUrl.isBlank()) return@LaunchedEffect
        loading = true
        error = null
        MusicWebDav.list(context, browseUrl).fold(
            onSuccess = { entries = it },
            onFailure = { error = plainError(context, it, folderError) }
        )
        loading = false
    }

    BackHandler(onBack = onClose)

    Box(Modifier.fillMaxSize().pageBackground(NuvioTheme.colors.Page)) {
        Column(Modifier.fillMaxSize().padding(horizontal = mobileDp(40.dp, 20.dp), vertical = mobileDp(20.dp, 12.dp))) {
            MusicPageHeader(
                title = stringResource(R.string.music_integrations_webdav),
                subtitle = stringResource(R.string.music_webdav_subtitle),
                onBack = onClose,
                backFocus = closeFocus,
                actions = {
                    if (config.configured && !editing) {
                        MusicButton(
                            icon = Icons.Default.Refresh,
                            label = stringResource(R.string.music_refresh),
                            onClick = { reload++ }
                        )
                        MusicButton(
                            icon = Icons.Default.Settings,
                            label = stringResource(R.string.music_server),
                            onClick = { editing = true }
                        )
                    } else {
                        MusicButton(
                            icon = Icons.Default.QrCode2,
                            label = stringResource(R.string.music_link_with_phone),
                            onClick = { showPhone = true }
                        )
                    }
                }
            )

            Spacer(Modifier.height(16.dp))

            if (editing || !config.configured) {
                WebDavConnectForm(
                    current = config,
                    onCancel = if (config.configured) {
                        { editing = false }
                    } else {
                        null
                    },
                    onSave = { url, user, password ->
                        MusicWebDav.save(context, url, user, password)
                        browseUrl = if (url.trim().endsWith("/")) url.trim() else url.trim() + "/"
                        editing = false
                    }
                )
            } else {
                WebDavBrowser(
                    entries = entries,
                    loading = loading,
                    error = error,
                    browseUrl = browseUrl,
                    rootUrl = config.url,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    onBack = {
                        browseUrl = parentUrl(browseUrl.takeIf { it != config.url } ?: config.url)
                            .takeIf { it.length >= config.url.length } ?: config.url
                    },
                    onFolder = { browseUrl = it.url },
                    onFile = { entry ->
                        val audio = entries.filter { !it.isDirectory && MusicWebDav.isAudio(it.name) }
                        val index = audio.indexOfFirst { it.url == entry.url }
                        if (index >= 0) onPlay(audio.map(::webDavSong), index)
                    },
                    onPlayAll = {
                        val audio = entries.filter { !it.isDirectory && MusicWebDav.isAudio(it.name) }
                        if (audio.isNotEmpty()) onPlay(audio.map(::webDavSong), 0)
                    },
                    onRetry = { reload++ }
                )
            }
        }
        if (showPhone) {
            MusicPhoneLinkPanel(
                target = MusicPhoneTarget.WEBDAV,
                onClose = { showPhone = false }
            )
        }
    }
}

@Composable
private fun WebDavConnectForm(
    current: WebDavConfig,
    onCancel: (() -> Unit)?,
    onSave: (String, String, String) -> Unit
) {
    val keyboard = LocalSoftwareKeyboardController.current
    var url by remember(current.url) { mutableStateOf(current.url) }
    var user by remember(current.username) { mutableStateOf(current.username) }
    var password by remember(current.password) { mutableStateOf(current.password) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .musicPanel()
                .padding(24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Cloud,
                    contentDescription = null,
                    tint = MusicPalette.accent,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.music_webdav_connect),
                    color = MusicPalette.text,
                    fontSize = MusicType.Large,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.spokenHeading()
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.music_webdav_help),
                color = MusicPalette.textSecondary,
                fontSize = MusicType.Small,
                lineHeight = MusicType.SmallLine
            )
            Spacer(Modifier.height(18.dp))
            MusicTextField(
                label = stringResource(R.string.music_server_url),
                value = url,
                placeholder = stringResource(R.string.music_example_webdav),
                onValueChange = { url = it },
                onDone = { keyboard?.hide() }
            )
            Spacer(Modifier.height(12.dp))
            MusicPair(
                first = { width ->
                    MusicTextField(
                            label = stringResource(R.string.music_integrations_username),
                            value = user,
                            placeholder = stringResource(R.string.music_optional),
                            onValueChange = { user = it },
                            onDone = { keyboard?.hide() },
                            modifier = width
                        )
                },
                second = { width ->
                    MusicTextField(
                            label = stringResource(R.string.music_integrations_password),
                            value = password,
                            placeholder = stringResource(R.string.music_optional),
                            onValueChange = { password = it },
                            onDone = { keyboard?.hide() },
                            password = true,
                            modifier = width
                        )
                }
            )
            error?.let {
                Spacer(Modifier.height(10.dp))
                Text(text = knownText(it), color = MusicPalette.error, fontSize = MusicType.Small)
            }
            val urlError = stringResource(R.string.music_webdav_url_error)
            Spacer(Modifier.height(20.dp))
            MusicActions {
                MusicButton(
                    icon = Icons.Default.Cloud,
                    label = if (current.configured) stringResource(R.string.music_webdav_save_changes)
                    else stringResource(R.string.music_webdav_connect_button),
                    onClick = {
                        keyboard?.hide()
                        if (!url.trim().startsWith("http://") &&
                            !url.trim().startsWith("https://")
                        ) {
                            error = urlError
                        } else {
                            error = null
                            onSave(url, user, password)
                        }
                    }
                )
                if (onCancel != null) {
                    MusicButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        label = stringResource(R.string.action_cancel),
                        onClick = {
                            keyboard?.hide()
                            onCancel()
                        }
                    )
                }
            }
        }
    }
}


@Composable
private fun WebDavBrowser(
    entries: List<WebDavEntry>,
    loading: Boolean,
    error: String?,
    browseUrl: String,
    rootUrl: String,
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
    onFolder: (WebDavEntry) -> Unit,
    onFile: (WebDavEntry) -> Unit,
    onPlayAll: () -> Unit,
    onRetry: () -> Unit
) {
    val audio = entries.filter { !it.isDirectory && MusicWebDav.isAudio(it.name) }
    val folders = entries.count { it.isDirectory }
    Column(modifier) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (browseUrl != rootUrl) {
            MusicButton(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                label = stringResource(R.string.music_back),
                onClick = onBack
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = folderLabel(browseUrl, rootUrl),
                color = MusicPalette.text,
                fontSize = MusicType.Large,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.spokenHeading()
            )
            Text(
                text = pluralStringResource(R.plurals.music_folder_count, folders, folders) + " · " +
                    pluralStringResource(R.plurals.music_track_count, audio.size, audio.size),
                color = MusicPalette.textMuted,
                fontSize = MusicType.Small
            )
        }
        if (audio.isNotEmpty()) {
            MusicButton(
                icon = Icons.Default.PlayArrow,
                label = stringResource(R.string.music_play_folder),
                onClick = onPlayAll
            )
        }
    }
    Spacer(Modifier.height(12.dp))
    val listState = rememberLazyListState()
    when {
        loading -> MusicLoading(Modifier.fillMaxWidth().height(220.dp))
        error != null -> MusicErrorState(
            message = error,
            onRetry = onRetry,
            modifier = Modifier.fillMaxWidth().height(260.dp)
        )
        entries.isEmpty() -> Box(
            Modifier.fillMaxWidth().height(220.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.music_webdav_no_files),
                color = MusicPalette.textSecondary,
                fontSize = MusicType.Body
            )
        }
        else -> LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth().weight(1f).listTopFade(listState),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            itemsIndexed(
                items = entries,
                key = { _, entry -> entry.url }
            ) { _, entry ->
                WebDavRow(
                    entry = entry,
                    onClick = {
                        if (entry.isDirectory) onFolder(entry) else onFile(entry)
                    }
                )
            }
        }
    }
    }
}

@Composable
private fun WebDavRow(entry: WebDavEntry, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .height(58.dp)
            .musicHighlight(focused, RoundedCornerShape(11.dp), MusicPalette.surface)
            .onFocusChanged { focused = it.isFocused }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            if (entry.isDirectory) Icons.Default.Folder else Icons.Default.MusicNote,
            contentDescription = null,
            tint = MusicPalette.accent,
            modifier = Modifier.size(20.dp)
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = if (entry.isDirectory) entry.name else entry.name.substringBeforeLast('.'),
                color = MusicPalette.text,
                fontSize = MusicType.Body,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (entry.isDirectory) stringResource(R.string.music_webdav_folder) else RecordingStorage.sizeLabel(LocalContext.current, entry.size),
                color = MusicPalette.textMuted,
                fontSize = MusicType.Tiny
            )
        }
        Text(
            text = if (entry.isDirectory) stringResource(R.string.music_p2_open) else stringResource(R.string.music_action_play),
            color = MusicPalette.textSecondary,
            fontSize = MusicType.Tiny,
            fontWeight = FontWeight.SemiBold
        )
    }
}


private fun webDavSong(entry: WebDavEntry): Song = Song(
    videoId = "webdav:${entry.url}",
    title = entry.name.substringBeforeLast('.').ifBlank { entry.name },
    artist = "WebDAV",
    thumbnailUrl = null,
    localUri = entry.url
)

@Composable
private fun folderLabel(url: String, rootUrl: String): String {
    if (url == rootUrl) return stringResource(R.string.music_webdav_root)
    val decoded = runCatching { java.net.URLDecoder.decode(url, "UTF-8") }.getOrDefault(url)
    return decoded.trimEnd('/').substringAfterLast('/').ifBlank { stringResource(R.string.music_webdav_folder) }
}

private fun parentUrl(url: String): String {
    val trimmed = url.trimEnd('/')
    val cut = trimmed.lastIndexOf('/')
    return if (cut > 8) trimmed.substring(0, cut + 1) else url
}
