@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.mui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.ui.util.textBoxKeys


/** The buttons row at the foot of a dialog. */
@Composable
internal fun MuiDialogButtons(content: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { content() }
}



/**
 * The PIN dialog: the digits show as dots in an accent-outlined field. [wrongCount] goes up by one for every wrong
 * try; "Wrong PIN, try again" shows until the next key is typed.
 */
@Composable
internal fun MuiPinDialog(
    title: String,
    confirmLabel: String,
    wrongCount: Int,
    onDone: (String) -> Unit,
    onClose: () -> Unit,
    subtitle: String? = null,
) {
    var pin by remember { mutableStateOf("") }
    var clearedAt by remember { mutableStateOf(0) }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { muiTakeFocus(field) }
    val wrong = wrongCount > 0 && clearedAt < wrongCount
    MuiDialogFrame(title = title, onClose = onClose, subtitle = subtitle) {
        Box(
            Modifier.fillMaxWidth().height(60.dp).clip(RoundedCornerShape(14.dp)).background(Mui.Card)
                .border(2.dp, if (wrong) Mui.Live else Mui.accent, RoundedCornerShape(14.dp)).padding(horizontal = 18.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = pin,
                onValueChange = { v -> pin = v.filter { it.isDigit() }.take(8); clearedAt = wrongCount },
                singleLine = true,
                // The digits are never drawn: the dots below stand for them.
                textStyle = TextStyle(color = Color.Transparent, fontSize = 1.sp),
                cursorBrush = SolidColor(Color.Transparent),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onDone(pin) }),
                modifier = Modifier.fillMaxWidth().focusRequester(field).textBoxKeys(),
                decorationBox = {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        val slots = maxOf(4, pin.length)
                        for (i in 0 until slots) {
                            val on = i < pin.length
                            Box(
                                Modifier.size(14.dp).clip(CircleShape)
                                    .background(if (on) Mui.Text else Color.Transparent)
                                    .border(2.dp, if (on) Mui.Text else Mui.Dim, CircleShape)
                            )
                        }
                    }
                },
            )
        }
        if (wrong) MuiText(stringResource(R.string.servers_pin_wrong), size = 15, color = Mui.Live, modifier = Modifier.padding(top = 10.dp))
        Spacer(Modifier.height(20.dp))
        MuiDialogButtons {
            MuiPill(confirmLabel, selected = true, onClick = { onDone(pin) })
            MuiPill(stringResource(R.string.action_cancel), selected = false, onClick = onClose)
        }
    }
}
