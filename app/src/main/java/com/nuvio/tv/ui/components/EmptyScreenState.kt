package com.nuvio.tv.ui.components

import com.nuvio.tv.R

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun EmptyScreenState(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
    height: Dp = 400.dp,
    /** It couldn't be loaded: a Retry button under the text. */
    onRetry: (() -> Unit)? = null
) {
    NuvioMessage(
        title, subtitle, modifier.fillMaxWidth().height(height), icon,
        action = if (onRetry != null) stringResource(R.string.action_retry) else null, onAction = { onRetry?.invoke() }
    )
}
