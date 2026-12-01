package com.arslan.drivebox.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arslan.drivebox.AppContainer
import com.arslan.drivebox.data.local.DownloadEntity
import com.arslan.drivebox.domain.model.DownloadStatus
import com.arslan.drivebox.ui.components.formatFileSize
import com.arslan.drivebox.ui.theme.DriveBoxColors
import kotlinx.coroutines.launch

@Composable
fun DownloadsScreen(
    container: AppContainer,
    onPlayOffline: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val downloads by container.downloadRepository.observeDownloads().collectAsState(initial = emptyList())
    val totalUsedBytes = downloads.sumOf { it.downloadedBytes }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DriveBoxColors.Background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Offline Downloads",
                color = DriveBoxColors.TextPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text = formatFileSize(totalUsedBytes),
                color = DriveBoxColors.Primary,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )
        }

        if (downloads.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.DownloadForOffline,
                        contentDescription = null,
                        tint = DriveBoxColors.TextMuted,
                        modifier = Modifier.size(56.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "No downloads",
                        color = DriveBoxColors.TextPrimary,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            return
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(downloads, key = { it.driveFileId }) { dl ->
                DownloadCard(
                    download = dl,
                    onPlay = { onPlayOffline(dl.mediaItemId) },
                    onPause = { scope.launch { container.downloadRepository.pauseDownload(dl.driveFileId) } },
                    onResume = {
                        scope.launch {
                            val ver = container.database.mediaDao().getVersionByFileId(dl.driveFileId)
                            container.downloadRepository.resumeDownload(dl.driveFileId, ver?.streamUrl)
                        }
                    },
                    onDelete = { scope.launch { container.downloadRepository.deleteDownload(dl.driveFileId) } }
                )
            }
        }
    }
}

@Composable
private fun DownloadCard(
    download: DownloadEntity,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(DriveBoxColors.Surface)
            .border(1.dp, DriveBoxColors.CardBorder, RoundedCornerShape(14.dp))
            .clickable(enabled = download.status == DownloadStatus.COMPLETED, onClick = onPlay)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = download.title,
                    color = DriveBoxColors.TextPrimary,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val statusLabel = when (download.status) {
                    DownloadStatus.COMPLETED -> "Ready Offline • ${download.qualityLabel} • ${formatFileSize(download.downloadedBytes)}"
                    DownloadStatus.DOWNLOADING -> "Downloading • ${formatFileSize(download.downloadedBytes)} / ${formatFileSize(download.totalBytes)}"
                    DownloadStatus.PAUSED -> "Paused • ${formatFileSize(download.downloadedBytes)} / ${formatFileSize(download.totalBytes)}"
                    DownloadStatus.QUEUED -> "Queued..."
                    DownloadStatus.FAILED -> "Failed: ${download.errorMessage ?: "Network error"}"
                }
                Text(
                    text = statusLabel,
                    color = when (download.status) {
                        DownloadStatus.COMPLETED -> DriveBoxColors.Success
                        DownloadStatus.FAILED -> DriveBoxColors.Danger
                        else -> DriveBoxColors.TextSecondary
                    },
                    style = MaterialTheme.typography.labelSmall
                )
            }

            when (download.status) {
                DownloadStatus.COMPLETED -> {
                    IconButton(onClick = onPlay) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Play", tint = DriveBoxColors.Primary)
                    }
                }
                DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED -> {
                    IconButton(onClick = onPause) {
                        Icon(Icons.Rounded.Pause, contentDescription = "Pause", tint = DriveBoxColors.AccentGold)
                    }
                }
                DownloadStatus.PAUSED, DownloadStatus.FAILED -> {
                    IconButton(onClick = onResume) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Resume", tint = DriveBoxColors.Primary)
                    }
                }
            }

            IconButton(onClick = onDelete) {
                Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = DriveBoxColors.TextMuted)
            }
        }

        if (download.status != DownloadStatus.COMPLETED) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { download.progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = DriveBoxColors.Primary,
                trackColor = DriveBoxColors.SurfaceElevated
            )
        }
    }
}
