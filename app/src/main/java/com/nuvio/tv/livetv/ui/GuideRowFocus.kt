package com.nuvio.tv.livetv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.structuralEqualityPolicy

/** What one guide row shows of the focus: the focused column and block, and whether its channel name has focus. */
internal data class GuideRowFocus(val column: GuideColumn?, val block: GuideBlock?, val nameFocused: Boolean)

/** The focused row's [GuideRowFocus], from the guide's focus state. */
internal fun guideRowFocus(
    column: GuideColumn,
    block: GuideBlock?,
    gridFocused: Boolean,
    pickerOpen: Boolean,
    nameFocus: Boolean,
    reorderActive: Boolean,
    reorderPicking: Boolean
) = GuideRowFocus(
    column = if ((gridFocused || pickerOpen) && !nameFocus && !reorderActive) column else null,
    block = block,
    nameFocused = (gridFocused && nameFocus) || reorderPicking
)

/**
 * The focus of the guide row at [index], or null when it isn't the focused row. Read through derivedStateOf, so a key
 * press re-runs only the rows whose focus changed, not every visible row. [focus] is read for the focused row only;
 * it and [focusedRow] must read state objects (not captured values), since they are kept from the first composition.
 */
@Composable
internal fun rememberGuideRowFocus(index: Int, focusedRow: () -> Int, focus: () -> GuideRowFocus): State<GuideRowFocus?> =
    remember(index) { derivedStateOf(structuralEqualityPolicy()) { if (focusedRow() == index) focus() else null } }
