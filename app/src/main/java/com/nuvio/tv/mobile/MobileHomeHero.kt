package com.nuvio.tv.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import androidx.compose.ui.text.style.TextOverflow

/** Home on a phone: the hero's "View Details" button and the page dots under it, like the official app. */
@Composable
fun MobileHomeHeroActions(canOpen: Boolean, onOpen: () -> Unit, count: Int, index: Int, modifier: Modifier = Modifier) {
    if (!rememberIsMobileView()) return
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (canOpen) {
            Box(
                Modifier
                    .height(44.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFFF5F6F8))
                    .mobileTap(onClick = onOpen)
                    .padding(horizontal = 28.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("View Details", color = Color(0xFF111111), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (count > 1) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                val shown = minOf(count, 6)
                val active = index.coerceIn(0, shown - 1)
                repeat(shown) { i ->
                    Box(
                        Modifier
                            .size(if (i == active) 8.dp else 6.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = if (i == active) 1f else 0.4f))
                    )
                }
            }
        }
    }
}

/** Home on a phone: a row's "See all" action, set by HomeScreen and used by the ">" next to each row title. */
val LocalMobileSeeAll = androidx.compose.runtime.staticCompositionLocalOf<(String, String, String) -> Unit> { { _, _, _ -> } }

/** The ">" after a row's title: opens the whole list as a grid (the same screen the other layouts' "See all" opens). */
@Composable
fun MobileRowArrow(catalogId: String?, addonId: String?, type: String?) {
    if (!rememberIsMobileView() || catalogId == null || addonId == null || type == null) return
    val open = LocalMobileSeeAll.current
    Box(Modifier.padding(start = 14.dp).size(36.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f)).mobileTap(onClick = { open(catalogId, addonId, type) }), contentAlignment = Alignment.Center) {
        Text("›", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
    }
}

/** Set while a collection's page is showing: the phone shows a banner and a title there instead of the hero. */
val LocalMobileNoHero = androidx.compose.runtime.compositionLocalOf { false }

/** A collection page's top on a phone: the folder's picture on black, then the back arrow and the title. */
@Composable
fun MobileFolderHeader(title: String, imageUrl: String?, onBack: () -> Unit) {
    if (!rememberIsMobileView()) return
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(170.dp).background(Color.Black), contentAlignment = Alignment.Center) {
            if (!imageUrl.isNullOrBlank()) {
                coil3.compose.AsyncImage(model = imageUrl, contentDescription = title, contentScale = androidx.compose.ui.layout.ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(24.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).mobileTap(onClick = onBack), contentAlignment = Alignment.Center) {
                androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = Color.White)
            }
            androidx.compose.foundation.layout.Spacer(Modifier.width(12.dp))
            Text(title, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
