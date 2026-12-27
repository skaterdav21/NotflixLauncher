package com.nuvio.tv.youtube

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.LocalSidebarExpanded
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.textBoxKeys
import com.nuvio.tv.ui.util.tryRequestFocus
import kotlinx.coroutines.delay

/** What a page's search box is doing: closed to its magnifier, open, or being typed in. nuTube and Music share it. */
@Stable
internal class NuTubeSearchState {
    var query by mutableStateOf("")
    var suggestionsOpen by mutableStateOf(false)
    /** Search stays a magnifier until it's opened, so the header isn't dominated by a text box. */
    var expanded by mutableStateOf(false)
    var editing by mutableStateOf(false)
    /** The box stays on screen while it shrinks back to the magnifier. */
    var shown by mutableStateOf(false)
    /** After the box closes, the remote's highlight goes back to the magnifier. */
    var toIcon by mutableStateOf(false)
    val iconFocus = FocusRequester()
    val firstSuggestion = FocusRequester()

    /** Puts the magnifier back, so no text box is left in the header of the next page. */
    fun collapse() {
        suggestionsOpen = false
        editing = false
        expanded = false
        query = ""
    }

    /** While recent searches or suggestions are showing, Down goes into them first. */
    fun downFocus(suggestions: List<String>, page: FocusRequester?): FocusRequester? =
        if (suggestionsOpen && suggestions.isNotEmpty()) firstSuggestion else page
}

/** How wide the search box opens. */
internal val SEARCH_WIDTH = 420.dp

/** The magnifier at the start of a header, which opens into a text box with a microphone beside it. */
@Composable
internal fun NuTubeSearchBox(
    state: NuTubeSearchState,
    suggestions: List<String>,
    /** Where Down goes when there are no suggestions under the box. */
    downFocus: FocusRequester?,
    onSuggest: (String) -> Unit,
    onSearch: (String) -> Unit,
    @StringRes label: Int = R.string.nutube_search,
    openWidth: Dp = SEARCH_WIDTH,
    iconModifier: Modifier = Modifier
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val width by animateDpAsState(
        if (state.expanded) openWidth else 44.dp, tween(240), label = "searchWidth" // theme-check: ok: animation label, not shown
    )
    LaunchedEffect(state.expanded) {
        if (state.expanded) state.shown = true else { delay(240); state.shown = false }
    }
    // Opening the side menu ends the search. Left open, the suggestions stayed up and Down from the tabs had
    // nowhere to go when you came back.
    val sidebarExpanded = LocalSidebarExpanded.current
    LaunchedEffect(sidebarExpanded) {
        if (sidebarExpanded) {
            keyboard?.hide()
            state.collapse()
        }
    }
    LaunchedEffect(state.toIcon, state.shown) {
        if (state.toIcon && !state.shown) {
            repeat(6) {
                delay(30)
                if (state.iconFocus.tryRequestFocus()) {
                    state.toIcon = false
                    return@LaunchedEffect
                }
            }
            state.toIcon = false
        }
    }
    // Back out of a search closes the suggestions and the box together, and the highlight returns to the magnifier.
    BackHandler(enabled = state.suggestionsOpen || state.expanded) {
        keyboard?.hide()
        state.collapse()
        state.toIcon = true
    }
    if (!state.shown) {
        IconChip(
            Icons.Default.Search,
            stringResource(label),
            state.iconFocus,
            downFocusRequester = state.downFocus(suggestions, downFocus),
            modifier = iconModifier
        ) {
            state.expanded = true
            // Open straight into typing: the field takes focus and the
            // keyboard comes up without an extra OK press.
            state.editing = true
        }
    } else {
        // The box is selected like any other item on the page (it's just something the arrows land on),
        // and only starts taking text, with the keyboard, once OK is pressed on it.
        var boxFocused by remember { mutableStateOf(false) }
        var boxHadFocus by remember { mutableStateOf(false) }
        var textPlaced by remember { mutableStateOf(false) }
        // Moving across to the microphone is not leaving the search: the box closes only when focus
        // has settled somewhere else.
        var micFocused by remember { mutableStateOf(false) }
        var collapseCheck by remember { mutableIntStateOf(0) }
        LaunchedEffect(collapseCheck) {
            if (collapseCheck > 0) {
                delay(80)
                // The box itself isn't focused while its text field is, so typing and "something inside
                // has focus" count as still being in the search (the mic reports a focus loss as it appears).
                if (!micFocused && !boxFocused && !boxHadFocus && !state.editing) {
                    state.expanded = false
                    state.suggestionsOpen = false
                }
            }
        }
        // The keyboard coming up can knock focus off the field without the remote moving. Only an arrow
        // press just before the loss counts as leaving; otherwise the field takes its focus back.
        var lastArrowAt by remember { mutableLongStateOf(0L) }
        var reclaims by remember { mutableIntStateOf(0) }
        var reclaimTick by remember { mutableIntStateOf(0) }
        val voiceSearch = rememberYouTubeVoiceSearch { spoken ->
            state.collapse()
            keyboard?.hide()
            state.toIcon = true
            onSearch(spoken)
        }
        // The field gets a focus-lost callback as it enters composition. Only
        // leave typing mode after it has actually held focus and then lost it.
        var hadTextFocus by remember { mutableStateOf(false) }
        val textFocus = remember { FocusRequester() }
        val clearFocus = remember { FocusRequester() }
        LaunchedEffect(reclaimTick) {
            if (reclaimTick > 0 && state.editing) {
                delay(40)
                if (textFocus.tryRequestFocus()) keyboard?.show()
            }
        }
        LaunchedEffect(state.editing, textPlaced) {
            if (state.editing) reclaims = 0
            if (state.editing && textPlaced) {
                // Focus restoration after the search icon disappears can land on the
                // account chip. Keep asking for the field across a few frames until
                // it actually owns focus.
                repeat(6) {
                    delay(30)
                    if (textFocus.tryRequestFocus()) {
                        keyboard?.show()
                        return@LaunchedEffect
                    }
                }
                keyboard?.show()
            }
        }
        Box(
            Modifier
                .width(width)
                .focusRequester(state.iconFocus)
                .clip(RoundedCornerShape(NuvioTheme.radii.full))
                .background(CardBg)
                .border(if (boxFocused || state.editing) NuvioTheme.focusRing.border(NuvioTheme.spacing.xxs) else BorderStroke(2.dp, Color.Transparent), RoundedCornerShape(NuvioTheme.radii.full))
                // Down from the box goes into the suggestions when they're showing.
                .focusProperties {
                    if (state.query.isNotEmpty()) right = clearFocus
                    if (state.suggestionsOpen && suggestions.isNotEmpty()) down = state.firstSuggestion
                    else if (downFocus != null) down = downFocus
                }
                .onFocusChanged { focusState ->
                    boxFocused = focusState.isFocused
                    // Moving focus out to the page (not down into a visible suggestion list) means the
                    // search is done: collapse it. While typing, the field itself decides (below).
                    if (boxHadFocus && !focusState.hasFocus && !state.editing &&
                        !(state.suggestionsOpen && suggestions.isNotEmpty())
                    ) {
                        collapseCheck++
                    }
                    boxHadFocus = focusState.hasFocus
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { state.editing = true }
                .padding(horizontal = 20.dp, vertical = 10.dp)
        ) {
            Row(
                // Laid out at full size and revealed as the box widens, not squeezed with it.
                Modifier.wrapContentWidth(Alignment.Start, unbounded = true).width(openWidth - 40.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BasicTextField(
                    value = state.query,
                    onValueChange = {
                        state.query = it
                        onSuggest(it)
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = NuvioTheme.colors.TextPrimary),
                    cursorBrush = SolidColor(NuvioTheme.colors.TextPrimary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        // Close the keyboard and move on to the results.
                        keyboard?.hide()
                        state.suggestionsOpen = false
                        state.editing = false
                        focusManager.moveFocus(FocusDirection.Down)
                        onSearch(state.query)
                        state.query = ""
                    }),
                    modifier = Modifier
                        .weight(1f)
                        .onPlaced { textPlaced = true }
                        .focusRequester(textFocus)
                        .onPreviewKeyEvent { e ->
                            if (e.type == KeyEventType.KeyDown && (e.key == Key.DirectionDown || e.key == Key.DirectionUp ||
                                    e.key == Key.DirectionLeft || e.key == Key.DirectionRight)
                            ) lastArrowAt = android.os.SystemClock.uptimeMillis()
                            false
                        }
                        // Only while typing: the arrows never land inside the text field by themselves.
                        .focusProperties {
                            canFocus = state.editing
                            if (state.suggestionsOpen && suggestions.isNotEmpty()) {
                                down = state.firstSuggestion
                            } else if (downFocus != null) {
                                down = downFocus
                            }
                        }
                        .onFocusChanged {
                            if (it.isFocused) {
                                hadTextFocus = true
                                // Each key tapped on the on-screen keyboard can knock focus off the field and
                                // back; only a run of failed returns counts as giving up.
                                reclaims = 0
                                state.suggestionsOpen = true
                                onSuggest(state.query)
                            } else if (hadTextFocus && state.editing) {
                                hadTextFocus = false
                                val moved = android.os.SystemClock.uptimeMillis() - lastArrowAt < 600
                                if (!moved && reclaims < 3) {
                                    // Not the remote: keep typing.
                                    reclaims++
                                    reclaimTick++
                                } else {
                                    // Focus left the box (down into the suggestions, say): done typing.
                                    state.editing = false
                                    // With no suggestion list to browse, the arrows have moved on to the
                                    // page itself, so put the magnifier back instead of leaving the box open.
                                    if (!(state.suggestionsOpen && suggestions.isNotEmpty())) {
                                        collapseCheck++
                                    }
                                }
                            }
                        }
                        .textBoxKeys(),
                    decorationBox = { inner ->
                        if (state.query.isEmpty()) Text(stringResource(label), color = NuvioTheme.colors.TextTertiary, style = MaterialTheme.typography.bodyLarge)
                        inner()
                    }
                )
                if (state.query.isNotEmpty()) {
                    var clearFocused by remember { mutableStateOf(false) }
                    Box(
                        Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(
                                if (clearFocused) NuvioTheme.colors.TextPrimary.copy(alpha = 0.16f)
                                else Color.Transparent
                            )
                            .focusRequester(clearFocus)
                            .onFocusChanged { clearFocused = it.isFocused }
                            .clickable(role = Role.Button) {
                                state.query = ""
                                onSuggest("")
                                if (state.editing) {
                                    runCatching { textFocus.requestFocus() }
                                } else {
                                    runCatching { state.iconFocus.requestFocus() }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = stringResource(R.string.nutube_clear_search),
                            tint = if (clearFocused) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextTertiary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
        // The microphone, in its own circle beside the box (SmartTube's search page has the same).
        if (voiceSearch != null) {
            IconChip(
                Icons.Default.Mic,
                stringResource(R.string.nutube_voice_search),
                // Down leaves the search for the page's first card. Leaving closes the recent searches, so
                // going into them from here lost the highlight, which then jumped to the Home tab.
                downFocusRequester = downFocus,
                onFocusChange = { micFocused = it; if (!it) collapseCheck++ },
                modifier = Modifier.listeningGlow(voiceSearch),
                onClick = voiceSearch::press
            )
        }
    }
}

/** The line under the header with recent searches, or what to search for while typing. */
@Composable
internal fun NuTubeSearchSuggestions(
    state: NuTubeSearchState,
    suggestions: List<String>,
    downFocus: FocusRequester?,
    onSearch: (String) -> Unit,
    onClearHistory: () -> Unit
) {
    if (!state.suggestionsOpen || suggestions.isEmpty()) return
    val keyboard = LocalSoftwareKeyboardController.current
    SuggestionRow(
        items = suggestions,
        recent = state.query.isBlank(),
        first = state.firstSuggestion,
        upFocusRequester = state.iconFocus,
        downFocusRequester = downFocus,
        onPick = { text ->
            state.query = text
            state.suggestionsOpen = false
            keyboard?.hide()
            onSearch(text)
        },
        onClearHistory = {
            onClearHistory()
            state.suggestionsOpen = false
        }
    )
}
