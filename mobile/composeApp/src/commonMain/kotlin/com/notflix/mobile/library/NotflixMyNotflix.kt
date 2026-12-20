package com.notflix.mobile.library

import nuvio.composeapp.generated.resources.notflix_tv_calendar_title
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.notflix.mobile.streams.NotflixProfileContext
import com.nuvio.app.core.auth.AuthRepository
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.notflix.mobile.age.rememberTitleFilter
import com.notflix.mobile.appearance.NotflixBrandFont
import com.notflix.mobile.appearance.NotflixColors
import com.notflix.mobile.home.ContinueCard
import com.notflix.mobile.home.PosterFallbackTitle
import com.notflix.mobile.home.ProfileAvatar
import com.notflix.mobile.home.RowTitle
import com.notflix.mobile.home.toPreview
import com.notflix.mobile.shell.LocalNotflixOpenSettings
import com.notflix.mobile.shell.LocalNotflixSwitchProfile
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.continueWatchingItemKey
import kotlinx.coroutines.flow.MutableStateFlow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.notflix_continue_watching
import nuvio.composeapp.generated.resources.notflix_my_downloads
import nuvio.composeapp.generated.resources.notflix_my_list
import nuvio.composeapp.generated.resources.notflix_my_switch_profile
import nuvio.composeapp.generated.resources.notflix_nav_my
import nuvio.composeapp.generated.resources.notflix_nav_settings
import nuvio.composeapp.generated.resources.notflix_tv_library_empty_message
import nuvio.composeapp.generated.resources.notflix_tv_library_empty_title
import org.jetbrains.compose.resources.stringResource

/**
 * What Notflix Home publishes for My Notflix: the same «Continuar viendo» and its actions.
 * shortcut: filled when Home is composed (it is the first tab, so always before My Notflix); move to a
 * repository if My Notflix ever opens first.
 */
internal object NotflixMyNotflixState {
    var owner by mutableStateOf<NotflixProfileContext?>(null)
    val continueWatching = MutableStateFlow<List<ContinueWatchingItem>>(emptyList())
    var onContinueClick: ((ContinueWatchingItem) -> Unit)? = null
    var onContinueMore: ((ContinueWatchingItem) -> Unit)? = null
    var onOpen: ((MetaPreview) -> Unit)? = null

    fun clear() {
        owner = null
        continueWatching.value = emptyList()
        onContinueClick = null
        onContinueMore = null
        onOpen = null
    }
}

private val Side = 16.dp

/**
 * Mi Notflix, as in the reference app: the profile, Downloads and Settings, «Continuar viendo» and
 * «Mi lista». NuvioMobile's library keeps loading the data; nothing here is drawn with the Nuvio look.
 */
@Composable
fun NotflixMyNotflixContent(
    items: List<LibraryItem>,
    onItemClick: ((LibraryItem) -> Unit)?,
    onDownloadsClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val titleFilter = rememberTitleFilter()
    val publishedResume by NotflixMyNotflixState.continueWatching.collectAsStateWithLifecycle()
    val myList = remember(items, titleFilter) {
        val allowed = titleFilter.items(items.map { it.toPreview() }).map { it.stableKey() }.toSet()
        items.filter { it.toPreview().stableKey() in allowed }
    }
    val profile by ProfileRepository.state.collectAsStateWithLifecycle()
    val account by AuthRepository.state.collectAsStateWithLifecycle()
    val resume = remember(publishedResume, profile, account, NotflixMyNotflixState.owner) {
        publishedResume.takeIf { NotflixMyNotflixState.owner?.isCurrent() == true }.orEmpty()
    }
    val switchProfile = LocalNotflixSwitchProfile.current
    val openSettings = LocalNotflixOpenSettings.current

    LazyColumn(
        modifier = modifier.fillMaxSize().background(NotflixColors.Background)
            // In landscape the system bar sits on a side: keep the content clear of it, as Home does.
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))
            .testTag("notflix-my"),
        contentPadding = PaddingValues(
            bottom = 24.dp + com.nuvio.app.core.ui.LocalNuvioBottomNavigationOverlayPadding.current,
        ),
    ) {
        item(key = "header") {
            Text(
                stringResource(Res.string.notflix_nav_my).uppercase(),
                color = NotflixColors.Text,
                fontFamily = NotflixBrandFont,
                fontSize = 36.sp,
                modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(start = Side, top = 18.dp, end = 72.dp),
            )
        }
        item(key = "profile") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Side, vertical = 10.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(NotflixColors.Surface)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ProfileAvatar()
                Text(
                    profile.activeProfile?.name.orEmpty(),
                    color = NotflixColors.Text,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (switchProfile != null) {
                    Text(
                        stringResource(Res.string.notflix_my_switch_profile),
                        color = NotflixColors.Secondary,
                        fontSize = 13.sp,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(role = Role.Button, onClick = switchProfile).padding(8.dp),
                    )
                }
            }
        }
        if (onDownloadsClick != null) {
            item(key = "downloads") { MenuRow(Icons.Filled.Download, stringResource(Res.string.notflix_my_downloads), onDownloadsClick) }
        }
        // The TV's release calendar (a tab there; here a row, keeping the three tabs of the mockup).
        item(key = "calendar") {
            MenuRow(Icons.Filled.DateRange, stringResource(Res.string.notflix_tv_calendar_title)) {
                com.notflix.mobile.shell.NotflixOpenScreens.calendar = true
            }
        }
        if (openSettings != null) {
            item(key = "settings") { MenuRow(Icons.Filled.Settings, stringResource(Res.string.notflix_nav_settings), openSettings) }
        }
        if (resume.isNotEmpty()) {
            item(key = "resume") {
                Spacer(Modifier.height(12.dp))
                RowTitle(stringResource(Res.string.notflix_continue_watching), null)
                LazyRow(
                    contentPadding = PaddingValues(horizontal = Side),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(resume, key = { continueWatchingItemKey(it) }) { entry ->
                        ContinueCard(
                            item = entry,
                            onPlay = { if (NotflixMyNotflixState.owner?.isCurrent() == true) NotflixMyNotflixState.onContinueClick?.invoke(entry) },
                            onInfo = { if (NotflixMyNotflixState.owner?.isCurrent() == true) NotflixMyNotflixState.onOpen?.invoke(entry.toPreview()) },
                            onMore = { if (NotflixMyNotflixState.owner?.isCurrent() == true) NotflixMyNotflixState.onContinueMore?.invoke(entry) },
                        )
                    }
                }
            }
        }
        item(key = "list_title") {
            Spacer(Modifier.height(12.dp))
            RowTitle(stringResource(Res.string.notflix_my_list), null)
        }
        if (myList.isEmpty()) {
            item(key = "list_empty") {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = Side).clip(RoundedCornerShape(8.dp)).background(NotflixColors.Surface).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(stringResource(Res.string.notflix_tv_library_empty_title), color = NotflixColors.Text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(stringResource(Res.string.notflix_tv_library_empty_message), color = NotflixColors.Secondary, fontSize = 14.sp)
                }
            }
        } else {
            items(myList.chunked(3), key = { row -> "list_" + row.first().toPreview().stableKey() }) { row ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = Side).padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    row.forEach { item ->
                        Box(
                            Modifier
                                .weight(1f)
                                .aspectRatio(2f / 3f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(NotflixColors.Card)
                                .clickable(role = Role.Button) { onItemClick?.invoke(item) }
                                .semantics { contentDescription = item.name },
                        ) {
                            PosterFallbackTitle(item.name)
                            val myContext = coil3.compose.LocalPlatformContext.current
                            val myRequest = remember(item.poster, myContext) {
                                item.poster?.takeIf { it.isNotBlank() }?.let { url ->
                                    coil3.request.ImageRequest.Builder(myContext)
                                        .data(url)
                                        .size(320, 480)
                                        .precision(coil3.size.Precision.INEXACT)
                                        .build()
                                }
                            }
                            AsyncImage(model = myRequest, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
    if (com.notflix.mobile.shell.NotflixOpenScreens.calendar) {
        // The screens' layer sits above the app: close it so the detail opens in front.
        com.notflix.mobile.calendar.NotflixCalendarScreen(
            onOpen = { preview ->
                com.notflix.mobile.shell.NotflixOpenScreens.calendar = false
                if (NotflixMyNotflixState.owner?.isCurrent() == true) NotflixMyNotflixState.onOpen?.invoke(preview)
            },
            onBack = { com.notflix.mobile.shell.NotflixOpenScreens.calendar = false },
        )
    }
}

@Composable
private fun MenuRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Side, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(18.dp)).background(NotflixColors.Card), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = NotflixColors.Text, modifier = Modifier.size(20.dp))
        }
        Text(label, color = NotflixColors.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = NotflixColors.Secondary)
    }
}
