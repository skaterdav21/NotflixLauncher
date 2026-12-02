package com.notflix.mobile.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Forward5
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Replay30
import androidx.compose.material.icons.rounded.Replay5
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun NotflixSeekStepIcon(
    seconds: Int,
    forward: Boolean,
    contentDescription: String,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val builtIn = when {
        !forward && seconds == 5 -> Icons.Rounded.Replay5
        !forward && seconds == 10 -> Icons.Rounded.Replay10
        !forward && seconds == 30 -> Icons.Rounded.Replay30
        forward && seconds == 5 -> Icons.Rounded.Forward5
        forward && seconds == 10 -> Icons.Rounded.Forward10
        forward && seconds == 30 -> Icons.Rounded.Forward30
        else -> null
    }
    if (builtIn != null) {
        Icon(
            imageVector = builtIn,
            contentDescription = contentDescription,
            tint = tint,
            modifier = modifier,
        )
    } else {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Rounded.Replay,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { if (forward) scaleX = -1f },
            )
            Text(
                text = seconds.toString(),
                color = tint,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 10.sp,
                maxLines = 1,
                modifier = Modifier.offset(y = 2.dp),
            )
        }
    }
}
