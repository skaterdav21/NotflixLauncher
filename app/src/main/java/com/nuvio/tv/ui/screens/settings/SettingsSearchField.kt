package com.nuvio.tv.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.ui.components.skinControlRing
import com.nuvio.tv.ui.components.skinNavContent
import com.nuvio.tv.ui.components.skinNavFill
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.textBoxKeys

/** The search box's width among the tabs of the top bar style. */
internal val SettingsSearchTabWidth = 200.dp

/**
 * The rail's Search Settings: a button that turns into the search box where it stands. OK starts typing, and the page
 * beside it shows what's found. [onSubmit] is the keyboard's search key. [onFocusedPositioned]: the top bar style, whose
 * gliding pill draws the highlight.
 */
@Composable
internal fun SettingsSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    onEdit: () -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    onFocusedPositioned: ((LayoutCoordinates) -> Unit)? = null
) {
    var focused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val colors = NuvioTheme.colors
    val inTopBar = onFocusedPositioned != null
    val shape = if (isFlatSettingsStyle() && !inTopBar) SettingsZenRowShape else RoundedCornerShape(SettingsPillRadius)
    val fill = when {
        editing || !focused -> colors.Inset
        inTopBar -> Color.Transparent
        settingsRowsAreSoft() -> skinNavFill(true, settingsFocusFillColor())
        else -> colors.BackgroundCard
    }
    val content = when {
        editing -> colors.TextPrimary
        !focused -> if (query.isEmpty()) colors.TextSecondary else colors.TextPrimary
        inTopBar -> colors.OnSecondary
        settingsRowsAreSoft() -> skinNavContent(true, colors.TextPrimary)
        else -> colors.TextPrimary
    }
    val style = MaterialTheme.typography.titleSmall.copy(fontWeight = if (focused || editing) FontWeight.SemiBold else FontWeight.Medium)
    val outline = when {
        editing || (focused && !settingsRowsAreSoft() && !inTopBar) -> skinControlRing(NuvioTheme.spacing.xxs) // theme-check: ok: a Settings row, drawn in the chosen Settings style
        focused -> null
        else -> BorderStroke(NuvioTheme.spacing.hairline, colors.Border)
    }

    Card( // theme-check: ok: a Settings row, drawn in the chosen Settings style
        onClick = {
            onEdit()
            editing = true
        },
        modifier = modifier
            .focusRequester(focusRequester)
            .then(if (inTopBar) Modifier else Modifier.padding(vertical = NuvioTheme.spacing.xxs).fillMaxWidth())
            .onGloballyPositioned {
                coordinates = it
                if (focused) onFocusedPositioned?.invoke(it)
            }
            .onFocusChanged { state ->
                if (focused != state.isFocused) {
                    focused = state.isFocused
                    if (focused) {
                        onFocused()
                        coordinates?.let { onFocusedPositioned?.invoke(it) }
                    }
                }
            }
            .semantics { contentDescription = placeholder },
        colors = CardDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Color.Transparent),
        border = CardDefaults.border(border = Border.None, focusedBorder = Border.None),
        shape = CardDefaults.shape(shape),
        scale = CardDefaults.scale(focusedScale = 1f, pressedScale = 1f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(fill, shape)
                .then(if (outline != null) Modifier.border(outline, shape) else Modifier)
                .heightIn(min = if (inTopBar) 0.dp else SettingsRailItemHeight)
                .padding(horizontal = 18.dp, vertical = if (inTopBar) 10.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(if (inTopBar) 16.dp else 18.dp)
            )
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty() || !editing) Text(
                    text = query.ifEmpty { placeholder },
                    style = style,
                    color = if (editing) colors.TextTertiary else content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (editing) SettingsSearchInput(
                    query = query,
                    onQueryChange = onQueryChange,
                    style = style.copy(color = content),
                    onStop = { focusRequester.requestFocus() },
                    onSubmit = {
                        focusRequester.requestFocus()
                        onSubmit()
                    },
                    onLeft = { editing = false }
                )
            }
        }
    }
}

/** The text being typed. [onStop] puts focus back on the button; [onLeft] once focus is elsewhere. */
@Composable
private fun SettingsSearchInput(
    query: String,
    onQueryChange: (String) -> Unit,
    style: TextStyle,
    onStop: () -> Unit,
    onSubmit: () -> Unit,
    onLeft: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val input = remember { FocusRequester() }
    var hadFocus by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf(TextFieldValue(query, TextRange(query.length))) }
    LaunchedEffect(Unit) {
        input.requestFocus()
        keyboard?.show()
    }
    BackHandler(onBack = onStop)
    BasicTextField(
        value = text,
        onValueChange = {
            text = it
            onQueryChange(it.text)
        },
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(input)
            .onFocusChanged {
                if (it.isFocused) {
                    hadFocus = true
                } else if (hadFocus) {
                    keyboard?.hide()
                    onLeft()
                }
            }
            // The arrows reach here once the keyboard is closed: they leave the box, as from any other button.
            .onPreviewKeyEvent { event ->
                val direction = when (event.key) {
                    Key.DirectionUp -> FocusDirection.Up
                    Key.DirectionDown -> FocusDirection.Down
                    Key.DirectionLeft -> FocusDirection.Left
                    Key.DirectionRight -> FocusDirection.Right
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown && !focusManager.moveFocus(direction)) onStop()
                true
            }
            .textBoxKeys(),
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
        textStyle = style,
        cursorBrush = SolidColor(NuvioTheme.colors.Secondary)
    )
}
