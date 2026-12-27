package com.nuvio.tv.music

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioTheme

/** Integrations' Gemini card. Once saved, only that there is a key is shown, never the key. */
@Composable
internal fun MusicGeminiCard() {
    val context = LocalContext.current
    LaunchedEffect(Unit) { MusicGemini.init(context) }
    val state by MusicGemini.state.collectAsState()
    val settings by MusicGeminiSettings.state.collectAsState()
    var key by remember { mutableStateOf("") }
    var replacing by remember { mutableStateOf(false) }
    var model by remember(settings.model) { mutableStateOf(settings.model) }

    fun save() {
        MusicGemini.saveKey(key)
        if (key.isNotBlank()) replacing = false
        key = ""
    }

    MusicServiceCard(
        icon = Icons.Default.AutoAwesome,
        title = stringResource(R.string.music_gemini_title),
        subtitle = stringResource(R.string.music_gemini_subtitle)
    ) {
        if (state.configured && !replacing) {
            CardLine(stringResource(R.string.music_gemini_key_saved), MusicPalette.textSecondary)
            Spacer(Modifier.height(NuvioTheme.spacing.md))
            MusicActions {
                Toggle(
                    stringResource(if (settings.enabled) R.string.music_gemini_suggestions_on else R.string.music_gemini_suggestions_off),
                    settings.enabled
                ) { MusicGemini.setEnabled(it) }
                MusicButton(stringResource(R.string.music_gemini_replace), { replacing = true }, icon = Icons.Default.Edit)
                MusicButton(stringResource(R.string.music_gemini_remove), { MusicGemini.removeKey() }, icon = Icons.Default.Delete)
            }
        } else {
            MusicTextField(
                label = stringResource(R.string.music_gemini_key),
                value = key,
                placeholder = stringResource(R.string.music_gemini_key_placeholder),
                onValueChange = { key = it },
                password = true,
                modifier = Modifier.fillMaxWidth(),
                onDone = ::save
            )
            Spacer(Modifier.height(NuvioTheme.spacing.md))
            MusicActions {
                MusicButton(stringResource(R.string.music_gemini_save), ::save, icon = Icons.Default.Save)
                if (state.configured) MusicButton(stringResource(R.string.music_gemini_cancel), {
                    key = ""
                    replacing = false
                })
            }
            if (!state.configured) CardLine(stringResource(R.string.music_gemini_no_key), MusicPalette.textMuted)
        }
        // The rest is only of use with a key.
        if (state.configured) {
            Spacer(Modifier.height(NuvioTheme.spacing.lg))
            MusicTextField(
                label = stringResource(R.string.music_gemini_model),
                value = model,
                placeholder = GeminiSettings.DEFAULT_MODEL,
                onValueChange = { model = it },
                modifier = Modifier.fillMaxWidth(),
                onDone = { MusicGemini.update { it.copy(model = model.trim()) } }
            )
            CardLine(stringResource(R.string.music_gemini_share_title), MusicPalette.textMuted)
            Spacer(Modifier.height(NuvioTheme.spacing.sm))
            MusicActions {
                Toggle(stringResource(R.string.music_gemini_top_artists), settings.shareTopArtists) { on -> MusicGemini.update { it.copy(shareTopArtists = on) } }
                Toggle(stringResource(R.string.music_gemini_liked), settings.shareLiked) { on -> MusicGemini.update { it.copy(shareLiked = on) } }
                Toggle(stringResource(R.string.music_gemini_recents), settings.shareRecents) { on -> MusicGemini.update { it.copy(shareRecents = on) } }
                Toggle(stringResource(R.string.music_gemini_playlists), settings.sharePlaylists) { on -> MusicGemini.update { it.copy(sharePlaylists = on) } }
            }
            Spacer(Modifier.height(NuvioTheme.spacing.lg))
            MusicActions {
                MusicButton(
                    stringResource(if (state.generating) R.string.music_gemini_generating else R.string.music_gemini_generate),
                    { MusicGemini.generate() }, icon = Icons.Default.Refresh
                )
                if (!state.picks.isEmpty) MusicButton(stringResource(R.string.music_gemini_clear), { MusicGemini.clear() }, icon = Icons.Default.Delete)
            }
        }
        CardLine(state.error, MusicPalette.error)
        CardLine(state.notice, MusicPalette.accent)
        CardLine(stringResource(R.string.music_gemini_note), MusicPalette.textMuted)
    }
}

/** A choice that is on or off: a tick and Nuvio's selected fill while on. */
@Composable
private fun Toggle(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val spoken = stringResource(if (on) R.string.music_sources_on else R.string.music_sources_off)
    MusicButton(
        label, { onChange(!on) }, active = on, icon = if (on) Icons.Default.Check else null,
        modifier = Modifier.semantics { stateDescription = spoken }
    )
}
