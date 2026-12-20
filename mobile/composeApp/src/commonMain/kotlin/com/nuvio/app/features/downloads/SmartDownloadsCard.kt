package com.nuvio.app.features.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notflix.mobile.appearance.NotflixColors
import com.notflix.mobile.downloads.NotflixDownloadLocation
import com.notflix.mobile.downloads.NotflixSmartDownloads
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.extras_download_location_free
import nuvio.composeapp.generated.resources.extras_download_location_internal
import nuvio.composeapp.generated.resources.extras_download_location_sd
import nuvio.composeapp.generated.resources.extras_smart_downloads_cap
import nuvio.composeapp.generated.resources.extras_smart_downloads_cap_unlimited
import nuvio.composeapp.generated.resources.extras_smart_downloads_used
import org.jetbrains.compose.resources.stringResource

/**
 * Compact storage usage bar shown at the top of the Downloads screen.
 * All download toggles, storage cap and SD card location settings live in Settings -> Downloads.
 */
@Composable
internal fun SmartDownloadsCard(items: List<DownloadItem>) {
    LaunchedEffect(Unit) { NotflixSmartDownloads.ensureLoaded() }
    val settings by NotflixSmartDownloads.settings.collectAsStateWithLifecycle()
    val usedBytes = remember(items) {
        items.sumOf {
            (if (it.status == DownloadStatus.Completed) it.totalBytes ?: it.downloadedBytes else it.downloadedBytes)
                .coerceAtLeast(0L)
        }
    }
    val progress = remember(usedBytes, settings.maxStorageGb) {
        if (settings.isUnlimited) 0f
        else (usedBytes.toFloat() / settings.maxStorageBytes.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
    }

    val storageLocations = remember { NotflixDownloadLocation.availableLocations() }
    val selectedLocationId = remember(storageLocations) { NotflixDownloadLocation.selectedLocationId() }
    val activeLocation = storageLocations.firstOrNull { it.id == selectedLocationId } ?: storageLocations.firstOrNull()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(NotflixColors.Card)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(Res.string.extras_smart_downloads_used, NotflixSmartDownloads.formatBytes(usedBytes)),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = NotflixColors.Text,
            )
            Text(
                text = if (settings.isUnlimited) {
                    stringResource(Res.string.extras_smart_downloads_cap_unlimited)
                } else {
                    stringResource(Res.string.extras_smart_downloads_cap, settings.maxStorageGb)
                },
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = NotflixColors.Secondary,
            )
        }
        if (!settings.isUnlimited) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = NotflixColors.Accent,
                trackColor = Color.White.copy(alpha = 0.14f),
            )
        }
        if (activeLocation != null) {
            val locationLabel = if (activeLocation.isRemovable) {
                stringResource(Res.string.extras_download_location_sd)
            } else {
                stringResource(Res.string.extras_download_location_internal)
            }
            val freeLabel = stringResource(
                Res.string.extras_download_location_free,
                NotflixSmartDownloads.formatBytes(activeLocation.freeBytes),
            )
            Text(
                text = "$locationLabel · $freeLabel",
                fontSize = 12.sp,
                color = NotflixColors.Secondary,
            )
        }
    }
}
