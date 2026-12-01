package com.arslan.drivebox.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import com.arslan.drivebox.data.drive.DriveApiService
import com.arslan.drivebox.data.local.MediaVersionEntity
import com.arslan.drivebox.data.local.SubtitleFileEntity
import com.arslan.drivebox.domain.model.QualityPreference
import okhttp3.OkHttpClient
import java.io.File

/**
 * Primary Media3 (ExoPlayer) streaming controller engineered for smooth Google Drive playback:
 * 1. Hardware MediaCodec preferred + Jellyfin FFmpeg extension for AC3/EAC3/DTS/TrueHD/FLAC
 * 2. Continuous drip-feed DefaultLoadControl (60s/60s, 2.5s start, 6s/8s rebuffer, ConnectivityManager-aware)
 * 3. Persistent 512 MB LRU SimpleCache with fileId-based CacheKeyFactory + FLAG_IGNORE_CACHE_ON_ERROR
 * 4. Sequential single-connection OkHttp byte-range requests with seamless mid-stream 401 refresh
 * 5. Exponential backoff DriveLoadErrorHandlingPolicy for timeouts, 429, and 503
 */
@OptIn(UnstableApi::class)
class Media3PlayerController(
    context: Context,
    streamingOkHttpClient: OkHttpClient,
    private val cacheManager: DriveCacheManager,
    preferHardwareDecoding: Boolean = true
) {
    private val appContext = context.applicationContext
    val bandwidthMeter: DefaultBandwidthMeter = DefaultBandwidthMeter.Builder(appContext).build()
    val trackSelector: DefaultTrackSelector = DefaultTrackSelector(appContext).apply {
        setParameters(
            buildUponParameters()
                .setTunnelingEnabled(false)
                .setAllowAudioMixedMimeTypeAdaptiveness(true)
        )
    }

    val bufferProfile: NetworkBufferProfile
    val exoPlayer: ExoPlayer

    private var currentVersion: MediaVersionEntity? = null
    private var currentLocalFile: File? = null
    private var currentTranscoderProxy: String = ""
    private var currentQuality: QualityPreference = QualityPreference.AUTO
    private var currentExternalSubtitle: MediaItem.SubtitleConfiguration? = null

    init {
        val (loadControl, profile) = DriveLoadControlFactory.create(appContext)
        bufferProfile = profile

        // Hardware MediaCodec first; Jellyfin FFmpeg handles unsupported audio/video codecs
        val renderersFactory = DefaultRenderersFactory(appContext)
            .setExtensionRendererMode(
                if (preferHardwareDecoding) {
                    DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                } else {
                    DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                }
            )
            .setEnableDecoderFallback(true)

        val cacheDataSourceFactory = cacheManager.buildCacheDataSourceFactory(streamingOkHttpClient)
        val mediaSourceFactory = DefaultMediaSourceFactory(cacheDataSourceFactory)
            .setLoadErrorHandlingPolicy(DriveLoadErrorHandlingPolicy())

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        exoPlayer = ExoPlayer.Builder(appContext, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setBandwidthMeter(bandwidthMeter)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000L)
            .setSeekForwardIncrementMs(10_000L)
            .build()
    }

    fun loadMedia(
        version: MediaVersionEntity,
        localOfflineFile: File?,
        startPositionMs: Long,
        qualityPreference: QualityPreference,
        transcoderProxyBaseUrl: String,
        externalSubtitle: MediaItem.SubtitleConfiguration? = currentExternalSubtitle
    ) {
        currentVersion = version
        currentLocalFile = localOfflineFile
        currentQuality = qualityPreference
        currentTranscoderProxy = transcoderProxyBaseUrl
        currentExternalSubtitle = externalSubtitle

        applyAdaptiveTrackCap(qualityPreference)

        val mediaItem = buildMediaItem(
            version = version,
            localOfflineFile = localOfflineFile,
            qualityPreference = qualityPreference,
            transcoderProxyBaseUrl = transcoderProxyBaseUrl,
            externalSubtitle = externalSubtitle
        )

        exoPlayer.setMediaItem(mediaItem, startPositionMs.coerceAtLeast(0L))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    fun switchQuality(
        qualityPreference: QualityPreference,
        targetVersion: MediaVersionEntity?,
        localOfflineFile: File?,
        transcoderProxyBaseUrl: String
    ) {
        val currentPos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val wasPlaying = exoPlayer.playWhenReady
        currentQuality = qualityPreference
        applyAdaptiveTrackCap(qualityPreference)

        val needsReload = (targetVersion != null && targetVersion.driveFileId != currentVersion?.driveFileId) ||
            (transcoderProxyBaseUrl.isNotBlank() && localOfflineFile == null)

        if (needsReload && targetVersion != null) {
            loadMedia(
                version = targetVersion,
                localOfflineFile = localOfflineFile,
                startPositionMs = currentPos,
                qualityPreference = qualityPreference,
                transcoderProxyBaseUrl = transcoderProxyBaseUrl,
                externalSubtitle = currentExternalSubtitle
            )
            exoPlayer.playWhenReady = wasPlaying
        }
    }

    fun attachDriveSidecarSubtitle(subtitle: SubtitleFileEntity) {
        val uri = Uri.parse(DriveApiService.mediaStreamUrl(subtitle.driveFileId))
        val config = MediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(subtitle.mimeType)
            .setLanguage(subtitle.languageCode ?: "und")
            .setLabel(subtitle.languageCode ?: subtitle.fileName)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
        reloadWithSubtitle(config)
    }

    fun attachLocalSubtitle(uri: Uri, label: String) {
        val mime = when {
            label.endsWith(".vtt", ignoreCase = true) -> MimeTypes.TEXT_VTT
            label.endsWith(".ass", ignoreCase = true) || label.endsWith(".ssa", ignoreCase = true) -> MimeTypes.TEXT_SSA
            else -> MimeTypes.APPLICATION_SUBRIP
        }
        val config = MediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(mime)
            .setLabel(label)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
        reloadWithSubtitle(config)
    }

    private fun reloadWithSubtitle(config: MediaItem.SubtitleConfiguration) {
        val version = currentVersion ?: return
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val playing = exoPlayer.playWhenReady
        loadMedia(
            version = version,
            localOfflineFile = currentLocalFile,
            startPositionMs = pos,
            qualityPreference = currentQuality,
            transcoderProxyBaseUrl = currentTranscoderProxy,
            externalSubtitle = config
        )
        exoPlayer.playWhenReady = playing
    }

    fun applyAdaptiveTrackCap(qualityPreference: QualityPreference) {
        val builder = trackSelector.buildUponParameters()
        when (qualityPreference) {
            QualityPreference.AUTO -> {
                builder.clearVideoSizeConstraints()
            }
            QualityPreference.ORIGINAL -> {
                builder.clearVideoSizeConstraints()
            }
            else -> {
                builder.setMaxVideoSize(Int.MAX_VALUE, qualityPreference.maxHeight)
            }
        }
        trackSelector.setParameters(builder)
    }

    fun selectAudioTrack(groupIndex: Int, trackIndex: Int) {
        val group = exoPlayer.currentTracks.groups.getOrNull(groupIndex) ?: return
        trackSelector.setParameters(
            trackSelector.buildUponParameters()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, trackIndex))
        )
    }

    fun selectSubtitleTrack(groupIndex: Int, trackIndex: Int) {
        val group = exoPlayer.currentTracks.groups.getOrNull(groupIndex) ?: return
        trackSelector.setParameters(
            trackSelector.buildUponParameters()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, trackIndex))
        )
    }

    fun disableSubtitles() {
        trackSelector.setParameters(
            trackSelector.buildUponParameters()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        )
    }

    fun setPlaybackSpeed(speed: Float) {
        exoPlayer.playbackParameters = PlaybackParameters(speed.coerceIn(0.25f, 3.0f))
    }

    fun extractTracks(tracks: Tracks): Pair<List<TrackOption>, List<TrackOption>> {
        val audio = mutableListOf<TrackOption>()
        val subs = mutableListOf<TrackOption>()

        tracks.groups.forEachIndexed { groupIdx, group ->
            when (group.type) {
                C.TRACK_TYPE_AUDIO -> {
                    for (i in 0 until group.length) {
                        val format = group.getTrackFormat(i)
                        val lang = format.language?.uppercase() ?: "UND"
                        val channels = when (format.channelCount) {
                            6 -> "5.1"
                            8 -> "7.1"
                            2 -> "Stereo"
                            else -> if (format.channelCount > 0) "${format.channelCount}ch" else ""
                        }
                        val codec = format.sampleMimeType?.substringAfter('/')?.uppercase().orEmpty()
                        val label = listOfNotNull(
                            format.label?.takeIf { it.isNotBlank() } ?: lang,
                            codec.takeIf { it.isNotBlank() },
                            channels.takeIf { it.isNotBlank() }
                        ).joinToString(" • ")
                        audio += TrackOption(
                            id = "audio_${groupIdx}_$i",
                            label = label,
                            language = format.language,
                            groupIndex = groupIdx,
                            trackIndex = i,
                            isSelected = group.isTrackSelected(i)
                        )
                    }
                }
                C.TRACK_TYPE_TEXT -> {
                    for (i in 0 until group.length) {
                        val format = group.getTrackFormat(i)
                        val label = format.label?.takeIf { it.isNotBlank() }
                            ?: format.language?.uppercase()
                            ?: "Subtitle ${subs.size + 1}"
                        subs += TrackOption(
                            id = "sub_${groupIdx}_$i",
                            label = label,
                            language = format.language,
                            groupIndex = groupIdx,
                            trackIndex = i,
                            isSelected = group.isTrackSelected(i)
                        )
                    }
                }
            }
        }
        return audio to subs
    }

    fun buildPlaybackStats(): PlaybackStats {
        val vFormat = exoPlayer.videoFormat
        val aFormat = exoPlayer.audioFormat
        val res = if (vFormat != null && vFormat.width > 0 && vFormat.height > 0) {
            "${vFormat.width}×${vFormat.height}"
        } else {
            currentVersion?.qualityLabel ?: "-"
        }
        val bufferedAheadSec = ((exoPlayer.bufferedPosition - exoPlayer.currentPosition)
            .coerceAtLeast(0L)) / 1000L
        val bitrateMbps = bandwidthMeter.bitrateEstimate.coerceAtLeast(0L) / 1_000_000.0
        val cacheKey = currentVersion?.let {
            DriveFileIdCacheKeyFactory.cacheKeyForFileId(it.driveFileId)
        }.orEmpty()

        return PlaybackStats(
            engineName = "Media3 + FFmpeg (SurfaceView)",
            videoCodec = vFormat?.sampleMimeType?.substringAfter('/')?.uppercase()
                ?: currentVersion?.videoCodec ?: "Hardware MediaCodec",
            audioCodec = aFormat?.sampleMimeType?.substringAfter('/')?.uppercase()
                ?: currentVersion?.audioCodec ?: "Auto",
            resolution = res,
            estimatedBitrateMbps = bitrateMbps,
            bufferProfileLabel = bufferProfile.label,
            bufferedAheadSec = bufferedAheadSec,
            isLocalOffline = currentLocalFile != null,
            cacheKey = cacheKey
        )
    }

    fun isAdaptiveStream(): Boolean {
        val uri = currentVersion?.streamUrl ?: return false
        return uri.contains(".m3u8", ignoreCase = true) || uri.contains(".mpd", ignoreCase = true)
    }

    fun release() {
        exoPlayer.release()
    }

    private fun buildMediaItem(
        version: MediaVersionEntity,
        localOfflineFile: File?,
        qualityPreference: QualityPreference,
        transcoderProxyBaseUrl: String,
        externalSubtitle: MediaItem.SubtitleConfiguration?
    ): MediaItem {
        val uri: Uri
        val customCacheKey: String

        if (localOfflineFile != null && localOfflineFile.exists()) {
            uri = Uri.fromFile(localOfflineFile)
            customCacheKey = "local:${version.driveFileId}"
        } else if (!version.streamUrl.isNullOrBlank()) {
            uri = Uri.parse(version.streamUrl)
            customCacheKey = DriveFileIdCacheKeyFactory.cacheKeyForFileId(version.driveFileId)
        } else if (transcoderProxyBaseUrl.isNotBlank() && qualityPreference != QualityPreference.ORIGINAL) {
            val qualityParam = when (qualityPreference) {
                QualityPreference.AUTO -> "auto"
                QualityPreference.P480 -> "480p"
                QualityPreference.P720 -> "720p"
                QualityPreference.P1080 -> "1080p"
                QualityPreference.ORIGINAL -> "original"
            }
            uri = Uri.parse("$transcoderProxyBaseUrl/stream/${version.driveFileId}?quality=$qualityParam")
            customCacheKey = DriveFileIdCacheKeyFactory.cacheKeyForFileId(version.driveFileId, qualityParam)
        } else {
            uri = Uri.parse(DriveApiService.mediaStreamUrl(version.driveFileId))
            customCacheKey = DriveFileIdCacheKeyFactory.cacheKeyForFileId(version.driveFileId)
        }

        val builder = MediaItem.Builder()
            .setMediaId(version.driveFileId)
            .setUri(uri)
            .setCustomCacheKey(customCacheKey)

        if (externalSubtitle != null) {
            builder.setSubtitleConfigurations(listOf(externalSubtitle))
        }

        return builder.build()
    }

    companion object {
        fun formatPlaybackError(error: PlaybackException): String {
            return when (error.errorCode) {
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                    "Network connection unstable. Check your internet and retry."
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                    "Google Drive returned an HTTP error (${error.message ?: "check permissions/quota"})."
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                PlaybackException.ERROR_CODE_DECODING_FAILED ->
                    "Decoder error — tap the Engine button to switch to the libmpv fallback engine."
                else -> error.localizedMessage ?: "Playback error (${error.errorCodeName})"
            }
        }
    }
}
