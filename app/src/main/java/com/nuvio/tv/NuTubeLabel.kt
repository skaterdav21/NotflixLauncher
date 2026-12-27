package com.nuvio.tv

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.nuvio.tv.ui.util.rememberRawSvgPainter

/** nuTube's name in the side menu. */
internal const val NUTUBE_LABEL = "nuTube"

private const val NU_ID = "nu"
// The "nu" of the Nuvio logo (raw/sidebar_nutube_nu, 300 x 128) at about the font's x-height, plus a letter gap.
private const val NU_HEIGHT_EM = 0.54f
private const val NU_ASPECT = 300f / 128f
private const val NU_GAP_EM = 0.07f

/** A label as text: the "nu" of nuTube in it becomes the Nuvio logo's lettering (see [sidebarLabelInline]). */
internal fun sidebarLabelText(text: String): AnnotatedString {
    val at = text.indexOf(NUTUBE_LABEL)
    if (at < 0) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text.take(at))
        appendInlineContent(NU_ID, "nu")
        append(text.drop(at + "nu".length))
    }
}

/** The pictures [sidebarLabelText] puts in a label, in the label's [color]. */
@Composable
internal fun sidebarLabelInline(color: Color): Map<String, InlineTextContent> = mapOf(
    NU_ID to InlineTextContent(
        Placeholder(
            width = (NU_HEIGHT_EM * NU_ASPECT + NU_GAP_EM).em,
            height = NU_HEIGHT_EM.em,
            placeholderVerticalAlign = PlaceholderVerticalAlign.AboveBaseline
        )
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
            Image(
                painter = rememberRawSvgPainter(R.raw.sidebar_nutube_nu, 64.dp),
                contentDescription = null,
                colorFilter = ColorFilter.tint(color),
                modifier = Modifier.fillMaxHeight().aspectRatio(NU_ASPECT)
            )
        }
    }
)
