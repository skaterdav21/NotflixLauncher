package com.nuvio.tv.ui.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.core.curio.CurioReaction
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * "How was it?" at the end of a film or a season.
 *
 * Deliberately small and out of the way: it sits over the credits, which are still playing, and
 * asks one question that can be answered with a single press. It never blocks the picture and it
 * never comes back once answered — including "not for me".
 *
 * Only shown when there is nothing to watch next, so a season's middle episodes never ask.
 */
@Composable
fun CurioRatingCard(
    title: String,
    onReaction: (CurioReaction) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val loveFocus = remember { FocusRequester() }
    val likeFocus = remember { FocusRequester() }
    val hideFocus = remember { FocusRequester() }

    // The card arrives on its own, so focus has to be put on it deliberately; otherwise the
    // remote is still pointed at the player controls underneath.
    LaunchedEffect(title) {
        androidx.compose.runtime.withFrameNanos { }
        runCatching { loveFocus.requestFocus() }
    }

    Column(
        modifier = modifier
            .width(340.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black.copy(alpha = 0.86f))
            .padding(horizontal = NuvioTheme.spacing.lg, vertical = NuvioTheme.spacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.curio_rate_question),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.66f),
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )

        Spacer(Modifier.height(NuvioTheme.spacing.md))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlayerOverlayButton(
                text = stringResource(R.string.curio_rate_love),
                onClick = { onReaction(CurioReaction.Loved) },
                primary = true,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(loveFocus)
                    .focusProperties { down = likeFocus },
            )
            PlayerOverlayButton(
                text = stringResource(R.string.curio_rate_like),
                onClick = { onReaction(CurioReaction.Liked) },
                primary = false,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(likeFocus)
                    .focusProperties { down = hideFocus },
            )
            PlayerOverlayButton(
                text = stringResource(R.string.curio_rate_not_for_me),
                onClick = { onReaction(CurioReaction.Hidden) },
                primary = false,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(hideFocus)
                    .focusProperties { up = likeFocus },
            )
        }

        Spacer(Modifier.height(NuvioTheme.spacing.xs))
        Text(
            text = stringResource(R.string.curio_rate_dismiss_hint),
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.4f),
            textAlign = TextAlign.Center,
        )
    }
}
