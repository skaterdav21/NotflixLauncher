package com.nuvio.tv.ui.screens.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.data.local.InternalPlayerEngine
import com.nuvio.tv.data.local.SecondSubtitlePosition
import com.nuvio.tv.data.local.SecondSubtitleStyle
import com.nuvio.tv.data.local.SubtitleStyleSettings
import com.nuvio.tv.domain.model.Subtitle
import com.nuvio.tv.ui.components.NuvioTab
import com.nuvio.tv.ui.components.NuvioTabRow
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * Fork: dual subtitles (Nuvio One) as two tabs at the top of the player's subtitle menu. Subtitle 1 is the menu as it
 * always was. Subtitle 2 is the same menu (languages, then subtitles, then style) for the second line: its subtitles
 * are the add-on text tracks that can be drawn as a second line, None turns it off, and its Style column holds the
 * second line's size, colour and place. Each tab keeps its own picks and style. No tabs where the second line can't
 * be drawn (MPV).
 */
internal data class SecondSubtitleRail(
    val available: Boolean,
    val addonSubtitles: List<Subtitle>,
    val mainSubtitle: Subtitle?,
    val selected: Subtitle?,
    val style: SecondSubtitleStyle
)

internal fun secondSubtitleRail(ui: PlayerUiState) = SecondSubtitleRail(
    available = ui.internalPlayerEngine != InternalPlayerEngine.MVP_PLAYER,
    addonSubtitles = ui.addonSubtitles,
    mainSubtitle = ui.selectedAddonSubtitle,
    selected = ui.secondAddonSubtitle,
    style = ui.secondSubtitleStyle
)

@Composable
internal fun SubtitleSlotsOverlay(
    visible: Boolean,
    internalTracks: List<TrackInfo>,
    selectedInternalIndex: Int,
    addonSubtitles: List<Subtitle>,
    selectedAddonSubtitle: Subtitle?,
    subtitleStyle: SubtitleStyleSettings,
    isEditingHdrStyle: Boolean,
    subtitleDelayMs: Int,
    installedSubtitleAddonOrder: List<String>,
    isLoadingAddons: Boolean,
    useLibass: Boolean,
    isUsingMpv: Boolean,
    onInternalTrackSelected: (Int) -> Unit,
    onAddonSubtitleSelected: (Subtitle) -> Unit,
    onDisableSubtitles: () -> Unit,
    isSyncPanelOpen: Boolean,
    onOpenSyncPanel: () -> Unit,
    onEvent: (PlayerEvent) -> Unit,
    onDismiss: () -> Unit,
    secondSubtitle: SecondSubtitleRail,
    modifier: Modifier = Modifier,
    onSwitchToAudio: (() -> Unit)? = null
) {
    var slot by remember(visible) { mutableIntStateOf(1) }
    val tabs: (@Composable () -> Unit)? = if (secondSubtitle.available) {
        { SubtitleSlotTabs(slot) { slot = it } }
    } else null
    key(slot) {
        if (slot == 1 || !secondSubtitle.available) {
            SubtitleSelectionOverlay(
                visible = visible,
                internalTracks = internalTracks,
                selectedInternalIndex = selectedInternalIndex,
                addonSubtitles = addonSubtitles,
                selectedAddonSubtitle = selectedAddonSubtitle,
                subtitleStyle = subtitleStyle,
                isEditingHdrStyle = isEditingHdrStyle,
                subtitleDelayMs = subtitleDelayMs,
                installedSubtitleAddonOrder = installedSubtitleAddonOrder,
                isLoadingAddons = isLoadingAddons,
                useLibass = useLibass,
                isUsingMpv = isUsingMpv,
                onInternalTrackSelected = onInternalTrackSelected,
                onAddonSubtitleSelected = onAddonSubtitleSelected,
                onDisableSubtitles = onDisableSubtitles,
                isSyncPanelOpen = isSyncPanelOpen,
                onOpenSyncPanel = onOpenSyncPanel,
                onEvent = onEvent,
                onDismiss = onDismiss,
                modifier = modifier,
                header = tabs,
                onSwitchToAudio = onSwitchToAudio
            )
        } else {
            val candidates = remember(secondSubtitle.addonSubtitles, secondSubtitle.mainSubtitle) {
                secondSubtitleCandidates(secondSubtitle.addonSubtitles, secondSubtitle.mainSubtitle)
            }
            SubtitleSelectionOverlay(
                visible = visible,
                internalTracks = emptyList(),
                selectedInternalIndex = -1,
                addonSubtitles = candidates,
                selectedAddonSubtitle = secondSubtitle.selected,
                subtitleStyle = subtitleStyle,
                subtitleDelayMs = subtitleDelayMs,
                installedSubtitleAddonOrder = installedSubtitleAddonOrder,
                isLoadingAddons = isLoadingAddons,
                onInternalTrackSelected = {},
                onAddonSubtitleSelected = { onEvent(SecondSubtitleEvent.Select(it)) },
                onDisableSubtitles = { onEvent(SecondSubtitleEvent.Select(null)) },
                onEvent = onEvent,
                onDismiss = onDismiss,
                modifier = modifier,
                header = tabs,
                styleRail = { listState, onMoveLeft, requesters, onFocused ->
                    SecondSubtitleStyleRail(secondSubtitle.style, listState, onMoveLeft, requesters, onFocused, onEvent)
                },
                defaultStyleKey = SecondStyleFocusKey.SizeDecrease,
                showAutoSync = false
            )
        }
    }
}

@Composable
private fun SubtitleSlotTabs(slot: Int, onSlot: (Int) -> Unit) {
    NuvioTabRow(modifier = Modifier.padding(bottom = NuvioTheme.spacing.md)) {
        NuvioTab(text = stringResource(R.string.dual_sub_slot_1), selected = slot == 1, onClick = { onSlot(1) })
        NuvioTab(text = stringResource(R.string.dual_sub_slot_2), selected = slot == 2, onClick = { onSlot(2) })
    }
}

/** Subtitle 2's Style column: the second line's size, colour and place, in the main Style column's controls. */
@Composable
private fun SecondSubtitleStyleRail(
    style: SecondSubtitleStyle,
    listState: LazyListState,
    onMoveLeft: () -> Unit,
    focusRequesters: Map<String, FocusRequester>,
    onFocused: (String) -> Unit,
    onEvent: (PlayerEvent) -> Unit
) {
    fun change(f: (SecondSubtitleStyle) -> SecondSubtitleStyle) = onEvent(SecondSubtitleEvent.SetStyle(f))
    RailColumn(width = 280.dp, title = stringResource(R.string.subtitle_style_title)) {
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = NuvioTheme.spacing.sm),
            modifier = Modifier.heightIn(max = 720.dp)
        ) {
            item {
                OverlaySectionCard(title = stringResource(R.string.subtitle_style_font_size)) {
                    StepperRow(
                        value = "${style.sizePercent}%",
                        onDecrease = { change { it.copy(sizePercent = (it.sizePercent - 5).coerceAtLeast(SecondSubtitleStyle.MIN_SIZE_PERCENT)) } },
                        onIncrease = { change { it.copy(sizePercent = (it.sizePercent + 5).coerceAtMost(SecondSubtitleStyle.MAX_SIZE_PERCENT)) } },
                        onMoveLeft = onMoveLeft,
                        decrementFocusRequester = focusRequesters[SecondStyleFocusKey.SizeDecrease],
                        incrementFocusRequester = focusRequesters[SecondStyleFocusKey.SizeIncrease],
                        decrementFocusKey = SecondStyleFocusKey.SizeDecrease,
                        incrementFocusKey = SecondStyleFocusKey.SizeIncrease,
                        onFocusChanged = onFocused
                    )
                }
            }
            item {
                OverlaySectionCard(title = stringResource(R.string.subtitle_style_text_color)) {
                    ColorChipRow(
                        colors = SecondSubtitleChipColors,
                        selectedColor = style.textColor ?: 0,
                        onMoveLeft = onMoveLeft,
                        focusRequesters = focusRequesters,
                        focusKeyPrefix = SecondStyleFocusKey.ColorPrefix,
                        onFocused = onFocused,
                        onColorSelected = { color -> change { it.copy(textColor = color) } }
                    )
                }
            }
            item {
                OverlaySectionCard(title = stringResource(R.string.dual_sub_position)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ToggleChip(
                            label = stringResource(R.string.dual_sub_above_main),
                            isEnabled = style.position == SecondSubtitlePosition.ABOVE_MAIN,
                            onMoveLeft = onMoveLeft,
                            focusRequester = focusRequesters[SecondStyleFocusKey.AboveMain],
                            focusKey = SecondStyleFocusKey.AboveMain,
                            onFocused = onFocused,
                            onClick = { change { it.copy(position = SecondSubtitlePosition.ABOVE_MAIN) } }
                        )
                        ToggleChip(
                            label = stringResource(R.string.dual_sub_top),
                            isEnabled = style.position == SecondSubtitlePosition.TOP,
                            focusRequester = focusRequesters[SecondStyleFocusKey.Top],
                            focusKey = SecondStyleFocusKey.Top,
                            onFocused = onFocused,
                            onClick = { change { it.copy(position = SecondSubtitlePosition.TOP) } }
                        )
                    }
                }
            }
        }
    }
}

/** Focus keys for Subtitle 2's Style column, so the menu can put focus back. */
internal object SecondStyleFocusKey {
    const val SizeDecrease = "second_size_decrease"
    const val SizeIncrease = "second_size_increase"
    const val ColorPrefix = "second_color"
    const val AboveMain = "second_position_above"
    const val Top = "second_position_top"
}

/** Where each Subtitle 2 key sits in its Style column, or 0. */
internal fun secondSubtitleStyleIndex(focusKey: String): Int = when {
    focusKey.startsWith("${SecondStyleFocusKey.ColorPrefix}:") -> 1
    focusKey == SecondStyleFocusKey.AboveMain || focusKey == SecondStyleFocusKey.Top -> 2
    else -> 0
}

internal fun secondSubtitleFocusRequesters(): Map<String, FocusRequester> =
    (
        listOf(SecondStyleFocusKey.SizeDecrease, SecondStyleFocusKey.SizeIncrease, SecondStyleFocusKey.AboveMain, SecondStyleFocusKey.Top) +
            SecondSubtitleChipColors.map { "${SecondStyleFocusKey.ColorPrefix}:${it.toArgb()}" }
        ).associateWith { FocusRequester() }

/** The colour dots, as in Nuvio One. "Same as main" is offered in Settings -> Subtitles. */
internal val SecondSubtitleChipColors = listOf(
    Color(SecondSubtitleStyle.SOFT_YELLOW), // theme-check: ok (a subtitle colour to pick, not the theme)
    Color.White, // theme-check: ok (a subtitle colour to pick)
    Color(0xFFD9D9D9), // theme-check: ok (a subtitle colour to pick)
    Color.Yellow, // theme-check: ok (a subtitle colour to pick)
    Color.Cyan, // theme-check: ok (a subtitle colour to pick)
    Color(0xFF90EE90) // theme-check: ok (a subtitle colour to pick)
)

/** A colour's name for Settings; null is "same as main". */
@Composable
internal fun secondSubtitleColorLabel(color: Int?): String = when (color) {
    null -> stringResource(R.string.dual_sub_same_as_main)
    SecondSubtitleStyle.SOFT_YELLOW -> stringResource(R.string.dual_sub_color_soft_yellow)
    0xFFFFFFFF.toInt() -> stringResource(R.string.dual_sub_color_white)
    0xFFD9D9D9.toInt() -> stringResource(R.string.dual_sub_color_grey)
    0xFFFFFF00.toInt() -> stringResource(R.string.dual_sub_color_yellow)
    0xFF00FFFF.toInt() -> stringResource(R.string.dual_sub_color_cyan)
    0xFF90EE90.toInt() -> stringResource(R.string.dual_sub_color_green)
    else -> "#%06X".format(0xFFFFFF and color) // theme-check: ok (a colour's hex code, not text)
}

/**
 * Every add-on subtitle that can be the second line, for Subtitle 2's columns: text tracks only (the second line is
 * drawn as plain cues, so no ASS/SSA), not the one already playing as the main subtitle.
 */
internal fun secondSubtitleCandidates(addonSubtitles: List<Subtitle>, mainSubtitle: Subtitle?): List<Subtitle> =
    addonSubtitles
        .filterNot { it.url.substringBefore('?').lowercase().let { path -> path.endsWith(".ass") || path.endsWith(".ssa") } }
        .filterNot { it.url == mainSubtitle?.url }

/**
 * One second-line track per language (the best source first), not the main subtitle's language: what Show
 * Automatically picks from. From Nuvio One.
 */
internal fun secondSubtitleOptions(
    addonSubtitles: List<Subtitle>,
    selectedAddonSubtitle: Subtitle?,
    installedAddonOrder: List<String>
): List<Subtitle> {
    val order = installedAddonOrder.withIndex().associate { (index, name) -> name to index }
    val mainKey = selectedAddonSubtitle?.let { normalizeOverlayLanguageKey(it.lang) }
    return secondSubtitleCandidates(addonSubtitles, selectedAddonSubtitle)
        .groupBy { normalizeOverlayLanguageKey(it.lang) }
        .filterKeys { it != SubtitleUnknownLanguageKey && it != mainKey }
        .values
        .map { subs ->
            subs.withIndex()
                .sortedWith(
                    compareBy(
                        { (_, subtitle) -> if (subtitle.isStreamProvided) 0 else 1 },
                        { (_, subtitle) -> order[subtitle.addonName] ?: Int.MAX_VALUE },
                        { (index, _) -> index }
                    )
                )
                .first()
                .value
        }
        .sortedBy { Subtitle.languageCodeToName(normalizeOverlayLanguageKey(it.lang)) }
}
