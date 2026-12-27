package com.nuvio.tv.ui.screens.search

import com.nuvio.tv.mobile.besideMenuPill
import com.nuvio.tv.ui.components.skinShape
import com.nuvio.tv.ui.util.isRtlLayout
import com.nuvio.tv.ui.theme.NuvioTheme
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.focusGroup
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import com.nuvio.tv.ui.util.RtlKeyUtils
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.ui.util.textBoxKeys

@Composable
internal fun SearchInputField(
    modifier: Modifier = Modifier,
    query: String,
    canMoveToResults: Boolean,
    voiceFocusRequester: FocusRequester?,
    searchFocusRequester: FocusRequester,
    onSearchFieldFocusChanged: (Boolean) -> Unit,
    onVoiceFocusChanged: (Boolean) -> Unit,
    onQueryChanged: (String, cleared: Boolean) -> Unit,
    onSubmit: () -> Unit,
    showVoiceSearch: Boolean,
    isVoiceListening: Boolean,
    voiceRmsLevel: Float,
    onVoiceSearch: () -> Unit,
    onMoveToResults: () -> Unit,
    onOpenDiscover: () -> Unit,
    discoverFocusRequester: FocusRequester? = null,
    showDiscoverButton: Boolean,
    placeholder: String,
    keyboardController: androidx.compose.ui.platform.SoftwareKeyboardController?,
    clearHistoryFocusRequester: FocusRequester?,
    isScreenActive: Boolean = true
) {
    var isDiscoverButtonFocused by remember { mutableStateOf(false) }
    var isVoiceButtonFocused by remember { mutableStateOf(false) }
    val isRtl = isRtlLayout()
    // Upright on a phone the buttons are smaller, so the box has room for a line of text.
    val buttonSize = com.nuvio.tv.mobile.mobileDp(NuvioTheme.spacing.huge, 48.dp)
    val gap = com.nuvio.tv.mobile.mobileDp(NuvioTheme.spacing.md, NuvioTheme.spacing.sm)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = com.nuvio.tv.mobile.mobileDp(NuvioTheme.spacing.xxxl, NuvioTheme.spacing.lg))
            .besideMenuPill(NuvioTheme.spacing.lg)
            .focusGroup(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showDiscoverButton) {
            IconButton(
                onClick = onOpenDiscover,
                modifier = Modifier
                    .then(
                        discoverFocusRequester?.let { Modifier.focusRequester(it) } ?: Modifier
                    )
                    .onFocusChanged { isDiscoverButtonFocused = it.isFocused }
                    .size(buttonSize)
                    .border(
                        width = if (isDiscoverButtonFocused) NuvioTheme.spacing.xxs else NuvioTheme.spacing.hairline,
                        color = if (isDiscoverButtonFocused) NuvioTheme.colors.FocusRing else NuvioTheme.colors.Border,
                        shape = skinShape(NuvioTheme.skin.parts.fieldCorner)
                    )
                    .background(
                        color = NuvioTheme.colors.BackgroundCard,
                        shape = skinShape(NuvioTheme.skin.parts.fieldCorner)
                    )
            ) {
                Icon(
                    imageVector = Icons.Default.Explore,
                    contentDescription = stringResource(R.string.cd_open_discover),
                    tint = NuvioTheme.colors.TextPrimary
                )
            }

            Spacer(modifier = Modifier.width(gap))
        }

        if (showVoiceSearch) {
            val themeAccent = NuvioTheme.colors.Secondary

            // Pulsating animation (constant rhythm while listening)
            val pulseTransition = rememberInfiniteTransition(label = "voicePulse")
            val pulseScale by pulseTransition.animateFloat(
                initialValue = 1f,
                targetValue = 1.35f,
                animationSpec = infiniteRepeatable(
                    animation = tween(800, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "pulseScale"
            )
            val pulseAlpha by pulseTransition.animateFloat(
                initialValue = 0.5f,
                targetValue = 0f,
                animationSpec = infiniteRepeatable(
                    animation = tween(800, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "pulseAlpha"
            )

            // RMS-based ring — smoothly follows mic input level
            val animatedRms by animateFloatAsState(
                targetValue = if (isVoiceListening) voiceRmsLevel else 0f,
                animationSpec = tween(100),
                label = "rmsRing"
            )

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(com.nuvio.tv.mobile.mobileDp(72.dp, 48.dp)) // extra room for rings
            ) {
                // Layer 1: Pulsating ring (constant rhythm)
                if (isVoiceListening) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        val radius = (size.minDimension / 2f) * pulseScale
                        drawCircle(
                            color = themeAccent.copy(alpha = pulseAlpha * 0.4f),
                            radius = radius
                        )
                    }
                }

                // Layer 2: RMS level ring (voice-reactive)
                if (isVoiceListening && animatedRms > 0.01f) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        val rmsRadius = (size.minDimension / 2f) * (1f + animatedRms * 0.35f)
                        drawCircle(
                            color = themeAccent.copy(alpha = 0.25f + animatedRms * 0.25f),
                            radius = rmsRadius,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(
                                width = 2.5f + animatedRms * 3f
                            )
                        )
                    }
                }

                // Layer 3: Actual button
                IconButton(
                    onClick = onVoiceSearch,
                    modifier = Modifier
                        .then(
                            if (voiceFocusRequester != null) {
                                Modifier.focusRequester(voiceFocusRequester)
                            } else {
                                Modifier
                            }
                        )
                        .onFocusChanged {
                            isVoiceButtonFocused = it.isFocused
                            onVoiceFocusChanged(it.isFocused)
                        }
                        .size(buttonSize)
                        .border(
                            width = if (isVoiceButtonFocused || isVoiceListening) NuvioTheme.spacing.xxs else NuvioTheme.spacing.hairline,
                            color = if (isVoiceListening) themeAccent else if (isVoiceButtonFocused) NuvioTheme.colors.FocusRing else NuvioTheme.colors.Border,
                            shape = skinShape(NuvioTheme.skin.parts.fieldCorner)
                        )
                        .background(
                            color = if (isVoiceListening) themeAccent.copy(alpha = 0.15f) else NuvioTheme.colors.BackgroundCard,
                            shape = skinShape(NuvioTheme.skin.parts.fieldCorner)
                        )
                ) {
                    Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = stringResource(R.string.cd_voice_search),
                        tint = if (isVoiceListening) themeAccent else NuvioTheme.colors.TextPrimary
                    )
                }
            }

            Spacer(modifier = Modifier.width(gap))
        }

        // The Leanback IME restarts its input session when the field regains focus or is selected
        // again, and within milliseconds reports an empty value that nobody typed. Such an edit
        // is dropped so the query survives (NuvioTV 1.2.0-beta.7).
        var focusGainedAtMs by remember { mutableLongStateOf(Long.MIN_VALUE) }

        // Hold the TextFieldValue here instead of using the String overload. That overload starts
        // its selection at 0 whenever the field is recreated, which happens each time this
        // LazyColumn item scrolls out and back in, so the cursor landed before the query.
        var fieldValue by remember {
            mutableStateOf(TextFieldValue(text = query, selection = TextRange(query.length)))
        }
        if (fieldValue.text != query) {
            // External change (voice, recent search, clear): keep the cursor at the end.
            fieldValue = TextFieldValue(text = query, selection = TextRange(query.length))
        }

        OutlinedTextField(
            value = fieldValue,
            onValueChange = { newValue ->
                val isImeResetOnFocus = newValue.text.isEmpty() && fieldValue.text.isNotEmpty() &&
                    SystemClock.uptimeMillis() - focusGainedAtMs < IME_FOCUS_RESET_WINDOW_MS
                if (!isImeResetOnFocus) {
                    fieldValue = newValue
                    if (newValue.text != query) onQueryChanged(newValue.text, false)
                }
            },
            modifier = Modifier
                .weight(1f)
                .focusRequester(searchFocusRequester)
                .focusProperties {
                    canFocus = isScreenActive
                }
                .onFocusChanged { focusState ->
                    if (focusState.isFocused) focusGainedAtMs = SystemClock.uptimeMillis()
                    onSearchFieldFocusChanged(focusState.isFocused)
                }
                .onPreviewKeyEvent { keyEvent ->
                    if (keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_CENTER &&
                        keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN
                    ) {
                        // Selecting the field reopens the keyboard, which resets the same way.
                        focusGainedAtMs = SystemClock.uptimeMillis()
                    }
                    when (keyEvent.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_ENTER,
                        KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                onSubmit()
                            }
                            return@onPreviewKeyEvent true
                        }

                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (canMoveToResults) {
                                if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                    keyboardController?.hide()
                                    onMoveToResults()
                                }
                                return@onPreviewKeyEvent true
                            }
                        }

                        else -> {
                            val clearHistoryKey = RtlKeyUtils.getClearHistoryDpadKey(isRtl)
                            if (keyEvent.nativeKeyEvent.keyCode == clearHistoryKey) {
                                if (clearHistoryFocusRequester != null) {
                                    if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                        keyboardController?.hide()
                                        runCatching { clearHistoryFocusRequester.requestFocus() }
                                    }
                                    return@onPreviewKeyEvent true
                                }
                            }
                        }
                    }
                    false
                }
                .textBoxKeys(),
            keyboardOptions = KeyboardOptions.Default.copy(
                 imeAction = ImeAction.Done,
                 autoCorrectEnabled = false
             ),
            keyboardActions = KeyboardActions(
                onDone = {
                    onSubmit()
                    keyboardController?.hide()
                }
            ),
            singleLine = true,
            shape = skinShape(NuvioTheme.skin.parts.fieldCorner),
            placeholder = {
                Text(
                    text = placeholder,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    color = NuvioTheme.colors.TextTertiary
                )
            },
            textStyle = TextStyle(
                textDirection = TextDirection.Content
            ),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = NuvioTheme.colors.BackgroundCard,
                unfocusedContainerColor = NuvioTheme.colors.BackgroundCard,
                focusedIndicatorColor = NuvioTheme.colors.FocusRing,
                unfocusedIndicatorColor = NuvioTheme.colors.Border,
                focusedTextColor = NuvioTheme.colors.TextPrimary,
                unfocusedTextColor = NuvioTheme.colors.TextPrimary,
                cursorColor = NuvioTheme.colors.FocusRing
            )
        )

        // Clear button, requested in review. Placed beside the field rather than as a trailing
        // icon so it is reachable with the D-pad, matching the voice button's treatment.
        if (query.isNotEmpty()) {
            var isClearButtonFocused by remember { mutableStateOf(false) }
            Spacer(modifier = Modifier.width(gap))
            IconButton(
                onClick = {
                    // Clearing drops this button from the row, so hand focus back first.
                    runCatching { searchFocusRequester.requestFocus() }
                    onQueryChanged("", true)
                },
                modifier = Modifier
                    .onFocusChanged { isClearButtonFocused = it.isFocused }
                    .size(buttonSize)
                    .border(
                        width = if (isClearButtonFocused) NuvioTheme.spacing.xxs else NuvioTheme.spacing.hairline,
                        color = if (isClearButtonFocused) NuvioTheme.colors.FocusRing else NuvioTheme.colors.Border,
                        shape = skinShape(NuvioTheme.skin.parts.fieldCorner)
                    )
                    .background(
                        color = NuvioTheme.colors.BackgroundCard,
                        shape = skinShape(NuvioTheme.skin.parts.fieldCorner)
                    )
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.cd_clear_search),
                    tint = NuvioTheme.colors.TextPrimary
                )
            }
        }
    }
}

private const val IME_FOCUS_RESET_WINDOW_MS = 500L
