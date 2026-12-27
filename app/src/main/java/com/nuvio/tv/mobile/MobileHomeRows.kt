package com.nuvio.tv.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioPrimitives
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenButton
import com.nuvio.tv.ui.util.spokenHeading

/** Home on a phone: a row's "See all" action, set by HomeScreen and used by the ">" next to each row title. */
val LocalMobileSeeAll = androidx.compose.runtime.staticCompositionLocalOf<(String, String, String) -> Unit> { { _, _, _ -> } }

/** The ">" at the end of a row's title line: opens the whole list as a grid (the other layouts' "See all"). */
@Composable
fun MobileRowArrow(catalogId: String?, addonId: String?, type: String?) {
    if (!rememberIsMobileView() || catalogId == null || addonId == null || type == null) return
    val see = LocalMobileSeeAll.current
    val open = { see(catalogId, addonId, type) }
    Box(Modifier.size(width = 48.dp, height = 36.dp).clip(CircleShape).mobileTap(onClick = open).spokenButton(stringResource(R.string.action_see_all), open), contentAlignment = Alignment.Center) {
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = NuvioTheme.colors.TextSecondary, modifier = Modifier.size(28.dp))
    }
}

/** Set while a collection's page is showing: the phone shows a banner and a title there instead of the hero. */
val LocalMobileNoHero = androidx.compose.runtime.compositionLocalOf { false }

/** A collection page's top on a phone: the folder's picture on black, then the back arrow and the title. */
@Composable
fun MobileFolderHeader(title: String, imageUrl: String?, onBack: () -> Unit) {
    if (!rememberIsMobileView()) return
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(170.dp).background(NuvioPrimitives.black), contentAlignment = Alignment.Center) {
            if (!imageUrl.isNullOrBlank()) {
                coil3.compose.AsyncImage(model = imageUrl, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(24.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).mobileTap(onClick = onBack).spokenButton(stringResource(R.string.action_back), onBack), contentAlignment = Alignment.Center) {
                androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = NuvioTheme.colors.TextPrimary)
            }
            androidx.compose.foundation.layout.Spacer(Modifier.width(12.dp))
            Text(title, color = NuvioTheme.colors.TextPrimary, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.spokenHeading())
        }
    }
}
