package com.arslan.drivebox.player

import com.arslan.drivebox.data.local.MediaVersionEntity
import com.arslan.drivebox.data.local.SubtitleFileEntity
import com.arslan.drivebox.domain.model.AspectRatioMode
import com.arslan.drivebox.domain.model.PlayerEngineType
import com.arslan.drivebox.domain.model.QualityPreference

data class TrackOption(
    val id: String,
    val label: String,
    val language: String?,
    val groupIndex: Int,
    val trackIndex: Int,
    val isSelected: Boolean,
    val isExternal: Boolean = false
)

data class PlaybackStats(
    val engineName: String = "Media3 + FFmpeg",
    val videoCodec: String = "Hardware MediaCodec",
    val audioCodec: String = "Auto",
    val resolution: String = "-",
    val estimatedBitrateMbps: Double = 0.0,
    val bufferProfileLabel: String = "Continuous Drip-Feed (60s)",
    val bufferedAheadSec: Long = 0L,
    val isLocalOffline: Boolean = false,
    val cacheKey: String = ""
)

data class PlayerUiState(
    val mediaItemId: String = "",
    val title: String = "",
    val subtitleText: String = "",
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = true,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val aspectRatio: AspectRatioMode = AspectRatioMode.FIT,
    val activeEngine: PlayerEngineType = PlayerEngineType.MEDIA3_FFMPEG,
    val selectedQuality: QualityPreference = QualityPreference.AUTO,
    val activeVersion: MediaVersionEntity? = null,
    val availableVersions: List<MediaVersionEntity> = emptyList(),
    val qualityOptions: List<QualityOption> = emptyList(),
    val audioTracks: List<TrackOption> = emptyList(),
    val subtitleTracks: List<TrackOption> = emptyList(),
    val driveSidecarSubtitles: List<SubtitleFileEntity> = emptyList(),
    val subtitleFontScale: Float = 1.0f,
    val isControlsLocked: Boolean = false,
    val showStatsOverlay: Boolean = false,
    val stats: PlaybackStats = PlaybackStats(),
    val errorMessage: String? = null,
    val nextEpisodeId: String? = null,
    val nextEpisodeTitle: String? = null,
    val showNextEpisodePrompt: Boolean = false
)
