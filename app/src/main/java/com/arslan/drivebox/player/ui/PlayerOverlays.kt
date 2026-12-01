package com.arslan.drivebox.player.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arslan.drivebox.data.local.SubtitleFileEntity
import com.arslan.drivebox.domain.model.AspectRatioMode
import com.arslan.drivebox.domain.model.PlayerEngineType
import com.arslan.drivebox.domain.model.QualityPreference
import com.arslan.drivebox.player.PlaybackStats
import com.arslan.drivebox.player.PlayerUiState
import com.arslan.drivebox.player.QualityOption
import com.arslan.drivebox.player.TrackOption
import com.arslan.drivebox.ui.components.formatDurationMs
import com.arslan.drivebox.ui.theme.DriveBoxColors

@Composable
fun PlayerControlsOverlay(
    state: PlayerUiState,
    visible: Boolean,
    gestureHudText: String?,
    onBack: () -> Unit,
    onPlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onToggleLock: () -> Unit,
    onEnterPip: () -> Unit,
    onToggleOrientation: () -> Unit,
    onOpenQualitySheet: () -> Unit,
    onOpenTracksSheet: () -> Unit,
    onOpenSettingsSheet: () -> Unit,
    onNextEpisode: () -> Unit,
    onRetry: () -> Unit
) {
    Box(modifier = Modifier.fillMaxSize()) {
        // Buffering spinner
        if (state.isBuffering && state.errorMessage == null) {
            CircularProgressIndicator(
                color = DriveBoxColors.Primary,
                strokeWidth = 3.dp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(48.dp)
            )
        }

        // Gesture feedback HUD pill (Brightness / Volume / Seek / 2x Speed)
        gestureHudText?.let { hud ->
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(bottom = 110.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xCC090B10))
                    .border(1.dp, DriveBoxColors.CardBorder, RoundedCornerShape(14.dp))
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                Text(
                    text = hud,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Stats for Nerds overlay
        if (state.showStatsOverlay) {
            StatsOverlayCard(
                stats = state.stats,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 16.dp, top = 64.dp)
            )
        }

        // Error dialog overlay
        state.errorMessage?.let { err ->
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xEE121621))
                    .border(1.dp, DriveBoxColors.Danger.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Playback Error", color = DriveBoxColors.Danger, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(6.dp))
                Text(err, color = DriveBoxColors.TextPrimary, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = onRetry) { Text("Retry") }
                    OutlinedButton(onClick = onOpenSettingsSheet) { Text("Switch Engine") }
                }
            }
        }

        // Locked Controls minimal button
        if (state.isControlsLocked) {
            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 20.dp)
            ) {
                IconButton(
                    onClick = onToggleLock,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color(0xBB090B10))
                ) {
                    Icon(Icons.Rounded.Lock, contentDescription = "Unlock", tint = Color.White)
                }
            }
            return
        }

        // Full Controls HUD
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent))
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.title,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (state.subtitleText.isNotBlank()) {
                            Text(
                                text = state.subtitleText,
                                color = DriveBoxColors.TextSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Active Quality Pill
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0x991A2030))
                            .border(1.dp, DriveBoxColors.Primary.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                            .clickable(onClick = onOpenQualitySheet)
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = if (state.selectedQuality == QualityPreference.AUTO) {
                                "Auto • ${state.activeVersion?.qualityLabel ?: "HD"}"
                            } else {
                                state.selectedQuality.label
                            },
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    IconButton(onClick = onEnterPip) {
                        Icon(Icons.Rounded.PictureInPictureAlt, contentDescription = "PiP", tint = Color.White)
                    }
                    IconButton(onClick = onToggleOrientation) {
                        Icon(Icons.Rounded.ScreenRotation, contentDescription = "Rotate", tint = Color.White)
                    }
                    IconButton(onClick = onOpenSettingsSheet) {
                        Icon(Icons.Rounded.Tune, contentDescription = "Settings", tint = Color.White)
                    }
                }

                // Center Play / Rewind / Forward Transport Controls
                if (!state.isBuffering && state.errorMessage == null) {
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(32.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { onSeekBy(-10_000L) },
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(Color(0x66000000))
                        ) {
                            Icon(Icons.Rounded.Replay10, contentDescription = "-10s", tint = Color.White, modifier = Modifier.size(30.dp))
                        }

                        IconButton(
                            onClick = onPlayPause,
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(DriveBoxColors.Primary.copy(alpha = 0.9f))
                        ) {
                            Icon(
                                imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (state.isPlaying) "Pause" else "Play",
                                tint = Color.White,
                                modifier = Modifier.size(38.dp)
                            )
                        }

                        IconButton(
                            onClick = { onSeekBy(10_000L) },
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(Color(0x66000000))
                        ) {
                            Icon(Icons.Rounded.Forward10, contentDescription = "+10s", tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                    }
                }

                // Bottom Scrubber & Quick Buttons
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    var isDragging by remember { mutableStateOf(false) }
                    var dragPos by remember { mutableFloatStateOf(0f) }
                    val duration = state.durationMs.coerceAtLeast(1L)
                    val displayPos = if (isDragging) dragPos.toLong() else state.positionMs

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = formatDurationMs(displayPos),
                            color = Color.White,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        Slider(
                            value = if (isDragging) dragPos else state.positionMs.toFloat(),
                            onValueChange = {
                                isDragging = true
                                dragPos = it
                            },
                            onValueChangeFinished = {
                                isDragging = false
                                onSeekTo(dragPos.toLong())
                            },
                            valueRange = 0f..duration.toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = DriveBoxColors.Primary,
                                activeTrackColor = DriveBoxColors.Primary,
                                inactiveTrackColor = Color(0x55FFFFFF)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 8.dp)
                        )
                        Text(
                            text = formatDurationMs(state.durationMs),
                            color = DriveBoxColors.TextSecondary,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            PlayerChipButton(icon = Icons.Rounded.LockOpen, label = "Lock", onClick = onToggleLock)
                            PlayerChipButton(icon = Icons.Rounded.HighQuality, label = "Quality", onClick = onOpenQualitySheet)
                            PlayerChipButton(icon = Icons.Rounded.Subtitles, label = "Audio / Subs", onClick = onOpenTracksSheet)
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            PlayerChipButton(
                                icon = Icons.Rounded.Speed,
                                label = "${state.playbackSpeed}x",
                                onClick = onOpenSettingsSheet
                            )
                            if (state.nextEpisodeId != null) {
                                PlayerChipButton(
                                    icon = Icons.Rounded.SkipNext,
                                    label = "Next",
                                    onClick = onNextEpisode
                                )
                            }
                        }
                    }
                }
            }
        }

        // Next Episode floating prompt
        if (state.showNextEpisodePrompt && state.nextEpisodeId != null) {
            Button(
                onClick = onNextEpisode,
                colors = ButtonDefaults.buttonColors(containerColor = DriveBoxColors.Primary),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = 92.dp)
            ) {
                Icon(Icons.Rounded.SkipNext, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Next: ${state.nextEpisodeTitle ?: "Episode"}", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun PlayerChipButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun StatsOverlayCard(
    stats: PlaybackStats,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xCC090B10))
            .border(1.dp, DriveBoxColors.CardBorder, RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text("Stats for Nerds", color = DriveBoxColors.Primary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text("Engine: ${stats.engineName}", color = Color.White, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        Text("Video: ${stats.videoCodec} • ${stats.resolution}", color = Color.White, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        Text("Audio: ${stats.audioCodec}", color = Color.White, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        Text("Buffer: ${stats.bufferProfileLabel} (${stats.bufferedAheadSec}s ahead)", color = DriveBoxColors.Success, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        Text(
            text = if (stats.isLocalOffline) "Source: Local Offline Download"
            else String.format("Speed: %.1f Mbps • Cache: %s", stats.estimatedBitrateMbps, stats.cacheKey.take(26)),
            color = DriveBoxColors.TextSecondary,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QualityPickerSheet(
    options: List<QualityOption>,
    selectedPreference: QualityPreference,
    onSelect: (QualityOption) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DriveBoxColors.Surface
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(
                text = "Quality",
                color = DriveBoxColors.TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(12.dp))
            options.forEach { opt ->
                val isSelected = opt.preference == selectedPreference
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isSelected) DriveBoxColors.Primary.copy(alpha = 0.16f) else Color.Transparent)
                        .clickable { onSelect(opt) }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = opt.label,
                            color = if (isSelected) DriveBoxColors.Primary else DriveBoxColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = opt.subtitle,
                            color = DriveBoxColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    if (isSelected) {
                        Icon(Icons.Rounded.Check, contentDescription = null, tint = DriveBoxColors.Primary)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TracksPickerSheet(
    audioTracks: List<TrackOption>,
    subtitleTracks: List<TrackOption>,
    driveSidecarSubtitles: List<SubtitleFileEntity>,
    onSelectAudio: (TrackOption) -> Unit,
    onSelectSubtitle: (TrackOption) -> Unit,
    onDisableSubtitles: () -> Unit,
    onSelectDriveSubtitle: (SubtitleFileEntity) -> Unit,
    onPickLocalSubtitle: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DriveBoxColors.Surface
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Audiotrack, contentDescription = null, tint = DriveBoxColors.Primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Audio Tracks", color = DriveBoxColors.TextPrimary, fontWeight = FontWeight.Bold)
                }
            }
            if (audioTracks.isEmpty()) {
                item { Text("Default Audio Track", color = DriveBoxColors.TextSecondary, fontSize = 13.sp) }
            } else {
                items(audioTracks, key = { it.id }) { track ->
                    TrackChoiceRow(track.label, track.isSelected) { onSelectAudio(track) }
                }
            }

            item {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.ClosedCaption, contentDescription = null, tint = DriveBoxColors.Primary)
                        Spacer(Modifier.width(8.dp))
                        Text("Subtitles", color = DriveBoxColors.TextPrimary, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(onClick = onPickLocalSubtitle) {
                        Text("Load Local .srt/.ass", fontSize = 12.sp)
                    }
                }
            }

            item {
                TrackChoiceRow("Off (Disable Subtitles)", subtitleTracks.none { it.isSelected }) {
                    onDisableSubtitles()
                }
            }

            items(subtitleTracks, key = { it.id }) { sub ->
                TrackChoiceRow(sub.label, sub.isSelected) { onSelectSubtitle(sub) }
            }

            if (driveSidecarSubtitles.isNotEmpty()) {
                item {
                    Text(
                        text = "Subtitles Found in Same Drive Folder",
                        color = DriveBoxColors.AccentGold,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                items(driveSidecarSubtitles, key = { it.driveFileId }) { sidecar ->
                    TrackChoiceRow(
                        label = "${sidecar.languageCode ?: "External"} • ${sidecar.fileName}",
                        selected = false
                    ) { onSelectDriveSubtitle(sidecar) }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun TrackChoiceRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) DriveBoxColors.Primary.copy(alpha = 0.16f) else DriveBoxColors.SurfaceElevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = if (selected) DriveBoxColors.Primary else DriveBoxColors.TextPrimary,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (selected) {
            Icon(Icons.Rounded.Check, contentDescription = null, tint = DriveBoxColors.Primary, modifier = Modifier.size(18.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerSettingsSheet(
    activeEngine: PlayerEngineType,
    playbackSpeed: Float,
    aspectRatio: AspectRatioMode,
    showStats: Boolean,
    onSwitchEngine: (PlayerEngineType) -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetAspectRatio: (AspectRatioMode) -> Unit,
    onToggleStats: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DriveBoxColors.Surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Playback Engine", color = DriveBoxColors.TextPrimary, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlayerEngineType.entries.forEach { engine ->
                    FilterChip(
                        selected = activeEngine == engine,
                        onClick = { onSwitchEngine(engine) },
                        label = {
                            Text(
                                if (engine == PlayerEngineType.MEDIA3_FFMPEG) "Media3 + FFmpeg" else "libmpv Fallback",
                                fontSize = 12.sp
                            )
                        }
                    )
                }
            }

            Text("Playback Speed", color = DriveBoxColors.TextPrimary, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { speed ->
                    FilterChip(
                        selected = playbackSpeed == speed,
                        onClick = { onSetSpeed(speed) },
                        label = { Text("${speed}x", fontSize = 11.sp) }
                    )
                }
            }

            Text("Aspect Ratio", color = DriveBoxColors.TextPrimary, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AspectRatioMode.entries.forEach { mode ->
                    FilterChip(
                        selected = aspectRatio == mode,
                        onClick = { onSetAspectRatio(mode) },
                        label = { Text(mode.label, fontSize = 11.sp) }
                    )
                }
            }

            OutlinedButton(
                onClick = onToggleStats,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Info, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (showStats) "Hide Stats for Nerds" else "Show Stats for Nerds (Buffer / Cache / Codec)")
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}
