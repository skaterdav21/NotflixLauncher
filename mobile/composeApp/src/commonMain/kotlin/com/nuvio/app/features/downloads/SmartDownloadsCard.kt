package com.nuvio.app.features.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notflix.mobile.downloads.NotflixSmartDownloads
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.extras_smart_downloads_auto_delete
import nuvio.composeapp.generated.resources.extras_smart_downloads_cap
import nuvio.composeapp.generated.resources.extras_smart_downloads_desc
import nuvio.composeapp.generated.resources.extras_smart_downloads_title
import nuvio.composeapp.generated.resources.extras_smart_downloads_used
import nuvio.composeapp.generated.resources.extras_smart_downloads_wifi_only
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SmartDownloadsCard(items: List<DownloadItem>) {
    LaunchedEffect(Unit) { NotflixSmartDownloads.ensureLoaded() }
    val settings by NotflixSmartDownloads.settings.collectAsStateWithLifecycle()
    val usedBytes = remember(items) {
        items.sumOf { (if (it.status == DownloadStatus.Completed) it.totalBytes ?: it.downloadedBytes else it.downloadedBytes).coerceAtLeast(0L) }
    }
    val progress = remember(usedBytes, settings.maxStorageBytes) {
        (usedBytes.toFloat() / settings.maxStorageBytes.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    text = stringResource(Res.string.extras_smart_downloads_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = stringResource(Res.string.extras_smart_downloads_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = settings.enabled,
                onCheckedChange = { checked ->
                    NotflixSmartDownloads.update { it.copy(enabled = checked) }
                    if (checked) DownloadsRepository.enforceSmartStorageCap()
                },
            )
        }

        // Storage usage bar
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = stringResource(Res.string.extras_smart_downloads_used, NotflixSmartDownloads.formatBytes(usedBytes)),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(Res.string.extras_smart_downloads_cap, settings.maxStorageGb),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable {
                        val nextGb = when (settings.maxStorageGb) {
                            4 -> 8
                            8 -> 16
                            16 -> 32
                            else -> 4
                        }
                        NotflixSmartDownloads.update { it.copy(maxStorageGb = nextGb) }
                        if (settings.enabled) DownloadsRepository.enforceSmartStorageCap()
                    }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
        )

        if (settings.enabled) {
            Spacer(Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(stringResource(Res.string.extras_smart_downloads_auto_delete), fontSize = 13.sp)
                Switch(
                    checked = settings.autoDeleteWatched,
                    onCheckedChange = { checked -> NotflixSmartDownloads.update { it.copy(autoDeleteWatched = checked) } },
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(stringResource(Res.string.extras_smart_downloads_wifi_only), fontSize = 13.sp)
                Switch(
                    checked = settings.wifiOnly,
                    onCheckedChange = { checked -> NotflixSmartDownloads.update { it.copy(wifiOnly = checked) } },
                )
            }
        }
    }
}
