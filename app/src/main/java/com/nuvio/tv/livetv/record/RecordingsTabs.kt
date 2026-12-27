@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.record

import com.nuvio.tv.livetv.ui.LiveLook
import com.nuvio.tv.livetv.ui.LiveType
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.liveCorner
import com.nuvio.tv.ui.theme.NuvioTheme
import java.util.Locale

/** The same title written a little differently ("The Chase", "the chase ") finds the same poster. */
internal fun posterKey(title: String): String = title.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

/**
 * A show's portrait poster, like the guide's. With no poster found, the channel's logo on the
 * tile color with the title under it.
 */
@Composable
internal fun PosterThumb(
    poster: String?,
    channelLogo: String?,
    title: String,
    modifier: Modifier,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {}
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(liveCorner()))
            .background(com.nuvio.tv.livetv.ui.guideSurfaceVariant())
    ) {
        if (poster != null) {
            AsyncImage(
                model = poster,
                contentDescription = null, // The title is beside it
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            // A little darker at the bottom, so the progress bar and labels stand out.
            Box(
                Modifier.fillMaxSize().background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.7f to Color.Transparent,
                        1f to LiveLook.Shade.copy(alpha = 0.6f)
                    )
                )
            )
        } else {
            Column(
                modifier = Modifier.fillMaxSize().padding(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                if (channelLogo != null) {
                    AsyncImage(
                        model = channelLogo,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth(0.7f).height(48.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                }
                LiveText(
                    title,
                    size = LiveType.Body,
                    weight = FontWeight.SemiBold,
                    color = NuvioTheme.colors.TextSecondary,
                    maxLines = 3,
                    align = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        }
        content()
    }
}

