package com.nuvio.tv.mobile

import androidx.activity.compose.BackHandler
import androidx.annotation.RawRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.nuvio.tv.ui.theme.NuvioTheme

/** One row of the mobile Settings list. [startsGroup] puts a gap above it, so the rows read as grouped cards. */
class MobileSettingsEntry(
    val title: String,
    val icon: ImageVector?,
    @param:RawRes val rawIconRes: Int?,
    val startsGroup: Boolean,
    val onClick: () -> Unit,
)

/** The phone's Settings page: a big title, a search field, and the sections as rows grouped in cards. */
@Composable
fun MobileSettingsList(entries: List<MobileSettingsEntry>, onSearch: () -> Unit) {
    LazyColumn(
        Modifier
            .fillMaxSize()
            .background(NuvioTheme.colors.Background)
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 24.dp),
    ) {
        item {
            Text("Settings", color = NuvioTheme.colors.TextPrimary, fontSize = 38.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(NuvioTheme.colors.BackgroundCard)
                    .clickable(role = Role.Button, onClick = onSearch)
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Search, contentDescription = null, tint = NuvioTheme.colors.TextSecondary)
                Text("Search settings…", color = NuvioTheme.colors.TextTertiary, fontSize = 16.sp, modifier = Modifier.padding(start = 12.dp))
            }
        }
        itemsIndexed(entries) { index, entry ->
            val first = index == 0 || entry.startsGroup
            val last = index == entries.lastIndex || entries[index + 1].startsGroup
            val shape = RoundedCornerShape(
                topStart = if (first) 20.dp else 0.dp, topEnd = if (first) 20.dp else 0.dp,
                bottomStart = if (last) 20.dp else 0.dp, bottomEnd = if (last) 20.dp else 0.dp,
            )
            if (first) Spacer(Modifier.height(16.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(NuvioTheme.colors.BackgroundCard)
                    .clickable(role = Role.Button, onClick = entry.onClick)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(NuvioTheme.colors.Secondary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    val painter = entry.icon?.let { rememberVectorPainter(it) }
                        ?: entry.rawIconRes?.let { com.nuvio.tv.ui.util.rememberRawSvgPainter(it) }
                    if (painter != null) Icon(painter, contentDescription = null, tint = NuvioTheme.colors.Secondary, modifier = Modifier.size(24.dp))
                }
                Text(entry.title, color = NuvioTheme.colors.TextPrimary, fontSize = 18.sp, modifier = Modifier.padding(start = 16.dp))
            }
        }
        MobileMode.switchProfile?.let { switch ->
            item {
                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(NuvioTheme.colors.BackgroundCard)
                        .clickable(role = Role.Button, onClick = switch)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(NuvioTheme.colors.Secondary.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Default.Person, contentDescription = null, tint = NuvioTheme.colors.Secondary, modifier = Modifier.size(24.dp))
                    }
                    Text("Switch profile", color = NuvioTheme.colors.TextPrimary, fontSize = 18.sp, modifier = Modifier.padding(start = 16.dp))
                }
            }
        }
    }
}

/** The bar above an opened settings section: a back arrow and the section name. Back (button or gesture) returns to the list. */
@Composable
fun MobileSettingsHeader(title: String, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = onBack), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = NuvioTheme.colors.TextPrimary)
        }
        Text(title, color = NuvioTheme.colors.TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
    }
}
