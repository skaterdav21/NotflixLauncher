package com.nuvio.tv.mobile

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonColors
import androidx.tv.material3.ButtonDefaults

/** The TV [Button] plus a finger tap in the mobile view (the TV button only answers the remote). */
@Composable
fun MobileButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    colors: ButtonColors = ButtonDefaults.colors(),
    content: @Composable RowScope.() -> Unit
) {
    Button(onClick = onClick, modifier = modifier.mobileTap(onClick = onClick), colors = colors, content = content)
}
