package com.arslan.drivebox.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.arslan.drivebox.AppContainer
import com.arslan.drivebox.data.local.CastMember
import com.arslan.drivebox.data.local.MediaVersionEntity
import com.arslan.drivebox.data.local.MediaWithDetails
import com.arslan.drivebox.domain.model.MediaType
import com.arslan.drivebox.domain.model.PlayerEngineType
import com.arslan.drivebox.ui.components.fallbackPosterGradient
import com.arslan.drivebox.ui.components.formatDurationMs
import com.arslan.drivebox.ui.components.formatFileSize
import com.arslan.drivebox.ui.theme.DriveBoxColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MediaDetailScreen(
    container: AppContainer,
    mediaItemId: String,
    onBack: () -> Unit,
    onPlay: (mediaItemId: String, driveFileId: String?, engineOverride: PlayerEngineType?) -> Unit
) {
    val scope = rememberCoroutineScope()
    val media by container.mediaRepository.observeMediaById(mediaItemId).collectAsState(initial = null)
    var showDownloadVersionDialog by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    val currentMedia = media
    if (currentMedia == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(DriveBoxColors.Background),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = DriveBoxColors.Primary)
        }
        return
    }

    val item = currentMedia.item
    val bestVersion = currentMedia.bestVersion
    val showEpisodes by remember(item.showTmdbId, item.showTitle) {
        container.mediaRepository.observeShowEpisodes(currentMedia)
    }.collectAsState(initial = emptyList())

    val seasons = remember(showEpisodes) {
        showEpisodes.map { it.item.seasonNumber ?: 1 }.distinct().sorted()
    }
    var selectedSeason by remember(seasons, item.seasonNumber) {
        mutableIntStateOf(item.seasonNumber ?: seasons.firstOrNull() ?: 1)
    }
    val seasonEpisodes = remember(showEpisodes, selectedSeason) {
        showEpisodes.filter { (it.item.seasonNumber ?: 1) == selectedSeason }
    }

    val castList = remember(item.castJson) {
        item.castJson?.takeIf { it.isNotBlank() }?.let { raw ->
            runCatching { container.json.decodeFromString<List<CastMember>>(raw) }.getOrNull()
        }.orEmpty()
    }

    val isDownloaded = currentMedia.completedDownload != null
    val resumePosMs = currentMedia.progress?.takeIf { !it.isWatched && it.positionMs > 10_000L }?.positionMs
    val fallbackGradient = fallbackPosterGradient(item.title)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(DriveBoxColors.Background),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        // VidHub-style Full-Bleed TMDB Backdrop + Poster Header
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(310.dp)
                    .background(Brush.verticalGradient(fallbackGradient))
            ) {
                if (!item.backdropUrl.isNullOrBlank() || !item.posterUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = item.backdropUrl ?: item.posterUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color(0x44090B10), Color(0x99090B10), DriveBoxColors.Background)
                            )
                        )
                )
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp)
                        .clip(CircleShape)
                        .background(Color(0x88090B10))
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White
                    )
                }

                // Poster + Metadata Row
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    Box(
                        modifier = Modifier
                            .width(104.dp)
                            .height(156.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Brush.verticalGradient(fallbackGradient))
                            .border(1.dp, DriveBoxColors.CardBorder, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Movie,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.5f),
                            modifier = Modifier.size(34.dp)
                        )
                        if (!item.posterUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = item.posterUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            color = Color.White,
                            fontSize = 23.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        item.tagline?.takeIf { it.isNotBlank() }?.let { tag ->
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = tag,
                                color = DriveBoxColors.TextSecondary,
                                fontSize = 12.sp,
                                fontStyle = FontStyle.Italic,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item.rating?.takeIf { it > 0.0 }?.let { r ->
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(DriveBoxColors.AccentGold.copy(alpha = 0.16f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Rounded.Star,
                                        contentDescription = null,
                                        tint = DriveBoxColors.AccentGold,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    Text(
                                        text = String.format("%.1f", r),
                                        color = DriveBoxColors.AccentGold,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                            item.year?.let {
                                Text(text = "$it", color = DriveBoxColors.TextSecondary, fontSize = 13.sp)
                            }
                            item.runtimeMinutes?.let {
                                Text(text = "${it}m", color = DriveBoxColors.TextSecondary, fontSize = 13.sp)
                            }
                        }
                        item.genres?.let {
                            Spacer(Modifier.height(5.dp))
                            Text(
                                text = it,
                                color = DriveBoxColors.Primary,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // VidHub-style Technical Spec Badges, Actions & Overview
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Media Tech Spec Badges (4K, HDR, HEVC, DTS, Size)
                if (bestVersion != null) {
                    val techSpecs = listOfNotNull(
                        bestVersion.qualityLabel.takeIf { it.isNotBlank() },
                        bestVersion.hdrTag,
                        bestVersion.videoCodec,
                        bestVersion.audioCodec,
                        formatFileSize(bestVersion.sizeBytes).takeIf { bestVersion.sizeBytes > 0L }
                    )
                    if (techSpecs.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            techSpecs.forEach { badge ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(DriveBoxColors.SurfaceElevated)
                                        .border(1.dp, DriveBoxColors.CardBorder, RoundedCornerShape(6.dp))
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = badge,
                                        color = DriveBoxColors.TextPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }

                statusBanner?.let { msg ->
                    Text(
                        text = msg,
                        color = DriveBoxColors.Success,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                // Primary Play / Resume Button
                Button(
                    onClick = { onPlay(item.id, null, null) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = DriveBoxColors.Primary)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (resumePosMs != null) "Resume (${formatDurationMs(resumePosMs)})"
                        else if (isDownloaded) "Play Offline" else "Play",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Secondary Actions: MPV, Download, Favorite
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onPlay(item.id, null, PlayerEngineType.LIBMPV) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("MPV", fontSize = 12.sp, maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = {
                            if (currentMedia.versions.size > 1) {
                                showDownloadVersionDialog = true
                            } else {
                                bestVersion?.let { v ->
                                    scope.launch {
                                        container.downloadRepository.enqueueDownload(item, v)
                                        statusBanner = "Downloading ${v.qualityLabel}"
                                    }
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = if (isDownloaded) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (isDownloaded) "Offline" else "Download", fontSize = 12.sp, maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                container.mediaRepository.toggleFavorite(item.id, item.isFavorite)
                            }
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = if (item.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = null,
                            tint = if (item.isFavorite) DriveBoxColors.Danger else DriveBoxColors.TextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Favorite", fontSize = 12.sp, maxLines = 1)
                    }
                }

                // Overview & Director
                item.overview?.takeIf { it.isNotBlank() }?.let { overview ->
                    Text(
                        text = overview,
                        color = DriveBoxColors.TextSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                        lineHeight = 21.sp
                    )
                }

                item.director?.takeIf { it.isNotBlank() }?.let { director ->
                    Text(
                        text = if (item.mediaType == MediaType.EPISODE) "Created by $director" else "Directed by $director",
                        color = DriveBoxColors.TextMuted,
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                // Available Versions (shown when multiple Drive files exist)
                if (currentMedia.versions.size > 1) {
                    Text(
                        text = "Versions (${currentMedia.versions.size})",
                        color = DriveBoxColors.TextPrimary,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        currentMedia.versions.sortedByDescending { it.resolutionHeight }.forEach { ver ->
                            VersionPill(
                                version = ver,
                                onClick = { onPlay(item.id, ver.driveFileId, null) }
                            )
                        }
                    }
                }
            }
        }

        // VidHub-style TMDB Cast Carousel
        if (castList.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Cast",
                        color = DriveBoxColors.TextPrimary,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(castList, key = { "${it.name}_${it.character}" }) { member ->
                            CastCard(member = member)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }
        }

        // TV Show Season Tabs & TMDB Episode Stills
        if (item.mediaType == MediaType.EPISODE && showEpisodes.isNotEmpty()) {
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(
                        text = "Episodes",
                        color = DriveBoxColors.TextPrimary,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (seasons.size > 1) {
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(seasons) { s ->
                                FilterChip(
                                    selected = selectedSeason == s,
                                    onClick = { selectedSeason = s },
                                    label = { Text("Season $s") }
                                )
                            }
                        }
                    }
                }
            }
            items(seasonEpisodes, key = { it.item.id }) { ep ->
                EpisodeRow(
                    episode = ep,
                    isCurrent = ep.item.id == item.id,
                    onClick = { onPlay(ep.item.id, null, null) }
                )
            }
        }
    }

    if (showDownloadVersionDialog) {
        AlertDialog(
            onDismissRequest = { showDownloadVersionDialog = false },
            containerColor = DriveBoxColors.Surface,
            title = { Text("Select Quality", color = DriveBoxColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    currentMedia.versions.sortedByDescending { it.resolutionHeight }.forEach { ver ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(DriveBoxColors.SurfaceElevated)
                                .clickable {
                                    showDownloadVersionDialog = false
                                    scope.launch {
                                        container.downloadRepository.enqueueDownload(item, ver)
                                        statusBanner = "Downloading ${ver.qualityLabel}"
                                    }
                                }
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(ver.qualityLabel, color = DriveBoxColors.TextPrimary, fontWeight = FontWeight.Bold)
                            Text(formatFileSize(ver.sizeBytes), color = DriveBoxColors.TextSecondary)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDownloadVersionDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun CastCard(member: CastMember) {
    Column(
        modifier = Modifier.width(86.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(76.dp)
                .clip(CircleShape)
                .background(DriveBoxColors.SurfaceElevated)
                .border(1.dp, DriveBoxColors.CardBorder, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Person,
                contentDescription = null,
                tint = DriveBoxColors.TextMuted,
                modifier = Modifier.size(30.dp)
            )
            if (!member.profileUrl.isNullOrBlank()) {
                AsyncImage(
                    model = member.profileUrl,
                    contentDescription = member.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = member.name,
            color = DriveBoxColors.TextPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (member.character.isNotBlank()) {
            Text(
                text = member.character,
                color = DriveBoxColors.TextMuted,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun VersionPill(
    version: MediaVersionEntity,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(DriveBoxColors.Surface)
            .border(1.dp, DriveBoxColors.CardBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(
            text = listOfNotNull(version.qualityLabel, version.hdrTag, version.videoCodec).joinToString(" • "),
            color = DriveBoxColors.Primary,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp
        )
        Text(
            text = listOfNotNull(
                formatFileSize(version.sizeBytes).takeIf { version.sizeBytes > 0 },
                version.audioCodec
            ).joinToString(" • "),
            color = DriveBoxColors.TextSecondary,
            fontSize = 11.sp
        )
    }
}

@Composable
private fun EpisodeRow(
    episode: MediaWithDetails,
    isCurrent: Boolean,
    onClick: () -> Unit
) {
    val item = episode.item
    val progress = episode.progress

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (isCurrent) DriveBoxColors.Primary.copy(alpha = 0.14f) else DriveBoxColors.Surface)
            .border(
                1.dp,
                if (isCurrent) DriveBoxColors.Primary else DriveBoxColors.CardBorder,
                RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(124.dp)
                .height(70.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Brush.verticalGradient(fallbackPosterGradient(item.title))),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Movie,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.45f),
                modifier = Modifier.size(22.dp)
            )
            val thumb = item.stillUrl ?: item.backdropUrl ?: item.posterUrl
            if (!thumb.isNullOrBlank()) {
                AsyncImage(
                    model = thumb,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            if (progress != null && progress.progressFraction > 0.02f) {
                LinearProgressIndicator(
                    progress = { progress.progressFraction },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp),
                    color = DriveBoxColors.Primary,
                    trackColor = Color(0x55FFFFFF)
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "E${item.episodeNumber ?: 1} • ${item.episodeTitle ?: "Episode"}",
                color = DriveBoxColors.TextPrimary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val epMeta = listOfNotNull(
                item.runtimeMinutes?.let { "${it}m" },
                item.rating?.takeIf { it > 0.0 }?.let { String.format("★ %.1f", it) }
            ).joinToString(" • ")
            if (epMeta.isNotBlank()) {
                Text(text = epMeta, color = DriveBoxColors.AccentGold, fontSize = 11.sp)
            }
            item.overview?.let {
                Text(
                    text = it,
                    color = DriveBoxColors.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            imageVector = Icons.Rounded.PlayArrow,
            contentDescription = "Play episode",
            tint = DriveBoxColors.Primary
        )
    }
}
