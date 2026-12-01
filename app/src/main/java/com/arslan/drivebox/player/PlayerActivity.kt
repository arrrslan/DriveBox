package com.arslan.drivebox.player

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.LayoutInflater
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.arslan.drivebox.DriveBoxApp
import com.arslan.drivebox.R
import com.arslan.drivebox.domain.model.AspectRatioMode
import com.arslan.drivebox.domain.model.MediaType
import com.arslan.drivebox.domain.model.PlayerEngineType
import com.arslan.drivebox.domain.model.QualityPreference
import com.arslan.drivebox.player.ui.PlayerControlsOverlay
import com.arslan.drivebox.player.ui.PlayerSettingsSheet
import com.arslan.drivebox.player.ui.QualityPickerSheet
import com.arslan.drivebox.player.ui.TracksPickerSheet
import com.arslan.drivebox.ui.components.formatDurationMs
import com.arslan.drivebox.ui.theme.DriveBoxTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs

@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_MEDIA_ITEM_ID = "extra_media_item_id"
        private const val EXTRA_DRIVE_FILE_ID = "extra_drive_file_id"
        private const val EXTRA_ENGINE_OVERRIDE = "extra_engine_override"

        fun createIntent(
            context: Context,
            mediaItemId: String,
            driveFileId: String? = null,
            engineOverride: PlayerEngineType? = null
        ): Intent = Intent(context, PlayerActivity::class.java).apply {
            putExtra(EXTRA_MEDIA_ITEM_ID, mediaItemId)
            driveFileId?.let { putExtra(EXTRA_DRIVE_FILE_ID, it) }
            engineOverride?.let { putExtra(EXTRA_ENGINE_OVERRIDE, it.name) }
        }
    }

    private val container by lazy { (application as DriveBoxApp).container }
    private var media3Controller: Media3PlayerController? = null
    private var mpvController: MpvPlayerController? = null
    private var media3PlayerView: PlayerView? = null

    private var uiState by mutableStateOf(PlayerUiState())
    private var isInPip by mutableStateOf(false)
    private var currentTranscoderProxy: String = ""
    private var currentLocalFile: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        hideSystemBars()

        val mediaId = intent.getStringExtra(EXTRA_MEDIA_ITEM_ID).orEmpty()
        val explicitFileId = intent.getStringExtra(EXTRA_DRIVE_FILE_ID)
        val engineOverride = intent.getStringExtra(EXTRA_ENGINE_OVERRIDE)
            ?.let { runCatching { PlayerEngineType.valueOf(it) }.getOrNull() }

        lifecycleScope.launch {
            initializePlayback(mediaId, explicitFileId, engineOverride)
        }

        setContent {
            DriveBoxTheme {
                PlayerScreenContent()
            }
        }
    }

    private suspend fun initializePlayback(
        mediaItemId: String,
        explicitFileId: String?,
        engineOverride: PlayerEngineType?
    ) {
        val prefs = container.preferencesStore.getSnapshot()
        currentTranscoderProxy = prefs.transcoderProxyBaseUrl

        val media = container.mediaRepository.getMediaById(mediaItemId)
        if (media == null) {
            uiState = uiState.copy(isBuffering = false, errorMessage = "Media item not found in library.")
            return
        }

        val versions = media.versions
        val selectedQuality = prefs.preferredQuality
        val chosenVersion = explicitFileId?.let { fid -> versions.firstOrNull { it.driveFileId == fid } }
            ?: QualityManager.selectVersion(versions, selectedQuality, estimatedBitrateBps = 0L)
            ?: media.bestVersion

        if (chosenVersion == null) {
            uiState = uiState.copy(isBuffering = false, errorMessage = "No playable Google Drive file linked.")
            return
        }

        currentLocalFile = container.downloadRepository.getCompletedFileByDriveId(chosenVersion.driveFileId)
            ?: container.downloadRepository.getCompletedFile(media.item.id)

        val sidecars = container.mediaRepository.getSubtitlesForFolder(chosenVersion.parentFolderId)

        // Discover next episode for TV shows
        var nextEpId: String? = null
        var nextEpTitle: String? = null
        if (media.item.mediaType == MediaType.EPISODE) {
            val allEps = container.mediaRepository.observeShowEpisodes(media).first()
            val idx = allEps.indexOfFirst { it.item.id == media.item.id }
            val next = if (idx >= 0) allEps.getOrNull(idx + 1) else null
            if (next != null) {
                nextEpId = next.item.id
                nextEpTitle = "S${next.item.seasonNumber ?: 1}E${next.item.episodeNumber ?: 1}"
            }
        }

        val engine = engineOverride ?: prefs.defaultPlayerEngine
        val resumePos = media.progress?.takeIf { !it.isWatched && it.positionMs > 5_000L }?.positionMs ?: 0L

        val subtitleHeader = when (media.item.mediaType) {
            MediaType.EPISODE -> "S${media.item.seasonNumber ?: 1}E${media.item.episodeNumber ?: 1} • ${media.item.episodeTitle.orEmpty()}"
            MediaType.MOVIE -> listOfNotNull(chosenVersion.qualityLabel, chosenVersion.videoCodec, chosenVersion.audioCodec).joinToString(" • ")
        }

        uiState = uiState.copy(
            mediaItemId = media.item.id,
            title = media.item.title,
            subtitleText = subtitleHeader,
            activeEngine = engine,
            selectedQuality = selectedQuality,
            activeVersion = chosenVersion,
            availableVersions = versions,
            driveSidecarSubtitles = sidecars,
            subtitleFontScale = prefs.subtitleFontScale,
            nextEpisodeId = nextEpId,
            nextEpisodeTitle = nextEpTitle,
            errorMessage = null,
            isBuffering = true
        )

        startEngine(engine, chosenVersion, resumePos, selectedQuality, prefs.preferHardwareDecoding)
    }

    private fun startEngine(
        engine: PlayerEngineType,
        version: com.arslan.drivebox.data.local.MediaVersionEntity,
        startPositionMs: Long,
        quality: QualityPreference,
        preferHardware: Boolean = true
    ) {
        releaseEngines()

        when (engine) {
            PlayerEngineType.MEDIA3_FFMPEG -> {
                val controller = Media3PlayerController(
                    context = this,
                    streamingOkHttpClient = container.streamingOkHttpClient,
                    cacheManager = container.cacheManager,
                    preferHardwareDecoding = preferHardware
                )
                controller.exoPlayer.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        uiState = uiState.copy(isPlaying = isPlaying)
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        val buffering = playbackState == Player.STATE_BUFFERING
                        uiState = uiState.copy(
                            isBuffering = buffering,
                            durationMs = controller.exoPlayer.duration.coerceAtLeast(0L)
                        )
                    }

                    override fun onTracksChanged(tracks: Tracks) {
                        val (audio, subs) = controller.extractTracks(tracks)
                        uiState = uiState.copy(audioTracks = audio, subtitleTracks = subs)
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        uiState = uiState.copy(
                            isBuffering = false,
                            isPlaying = false,
                            errorMessage = Media3PlayerController.formatPlaybackError(error)
                        )
                    }
                })

                media3Controller = controller
                media3PlayerView?.player = controller.exoPlayer

                controller.loadMedia(
                    version = version,
                    localOfflineFile = currentLocalFile,
                    startPositionMs = startPositionMs,
                    qualityPreference = quality,
                    transcoderProxyBaseUrl = currentTranscoderProxy
                )
                refreshQualityMenu()
            }

            PlayerEngineType.LIBMPV -> {
                val mpv = MpvPlayerController(this, container.authManager)
                mpv.setListener(object : MpvPlayerController.Listener {
                    override fun onPositionChanged(positionMs: Long, durationMs: Long) {
                        runOnUiThread {
                            uiState = uiState.copy(
                                positionMs = positionMs,
                                durationMs = durationMs.coerceAtLeast(uiState.durationMs),
                                stats = uiState.stats.copy(engineName = "libmpv (SurfaceView + hwdec)")
                            )
                        }
                    }

                    override fun onPlayingChanged(isPlaying: Boolean) {
                        runOnUiThread { uiState = uiState.copy(isPlaying = isPlaying) }
                    }

                    override fun onBufferingChanged(isBuffering: Boolean) {
                        runOnUiThread { uiState = uiState.copy(isBuffering = isBuffering) }
                    }

                    override fun onError(message: String) {
                        runOnUiThread { uiState = uiState.copy(errorMessage = message, isBuffering = false) }
                    }
                })
                mpvController = mpv
                mpv.loadMedia(version, currentLocalFile, startPositionMs)
                refreshQualityMenu()
            }
        }
    }

    private fun refreshQualityMenu() {
        val bitrate = media3Controller?.bandwidthMeter?.bitrateEstimate?.coerceAtLeast(0L) ?: 0L
        val isAdaptive = media3Controller?.isAdaptiveStream() == true
        val options = QualityManager.buildQualityOptions(
            versions = uiState.availableVersions,
            isAdaptiveStream = isAdaptive,
            hasTranscoderProxy = currentTranscoderProxy.isNotBlank(),
            estimatedBitrateBps = bitrate
        )
        uiState = uiState.copy(qualityOptions = options)
    }

    @Composable
    private fun PlayerScreenContent() {
        var controlsVisible by remember { mutableStateOf(true) }
        var gestureHudText by remember { mutableStateOf<String?>(null) }
        var showQualitySheet by remember { mutableStateOf(false) }
        var showTracksSheet by remember { mutableStateOf(false) }
        var showSettingsSheet by remember { mutableStateOf(false) }

        val subtitlePickerLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
        ) { uri: Uri? ->
            if (uri != null) {
                media3Controller?.attachLocalSubtitle(uri, uri.lastPathSegment ?: "External.srt")
            }
        }

        // Auto-hide controls after 4 seconds while playing
        LaunchedEffect(controlsVisible, uiState.isPlaying, showQualitySheet, showTracksSheet, showSettingsSheet) {
            if (controlsVisible && uiState.isPlaying && !showQualitySheet && !showTracksSheet && !showSettingsSheet) {
                delay(4_000L)
                controlsVisible = false
            }
        }

        // Periodic position, stats, next-episode check & watch progress auto-save
        LaunchedEffect(uiState.activeEngine) {
            var tick = 0
            while (true) {
                delay(500L)
                tick++
                val m3 = media3Controller
                if (m3 != null && uiState.activeEngine == PlayerEngineType.MEDIA3_FFMPEG) {
                    val pos = m3.exoPlayer.currentPosition.coerceAtLeast(0L)
                    val dur = m3.exoPlayer.duration.coerceAtLeast(0L)
                    val buf = m3.exoPlayer.bufferedPosition.coerceAtLeast(0L)
                    val showNext = uiState.nextEpisodeId != null && dur > 60_000L && (dur - pos) in 1..45_000L
                    uiState = uiState.copy(
                        positionMs = pos,
                        durationMs = dur,
                        bufferedPositionMs = buf,
                        stats = m3.buildPlaybackStats(),
                        showNextEpisodePrompt = showNext
                    )
                    if (tick % 10 == 0) {
                        saveProgressNow()
                        refreshQualityMenu()
                    }
                } else if (tick % 10 == 0) {
                    saveProgressNow()
                }
            }
        }

        val audioManager = remember { getSystemService(Context.AUDIO_SERVICE) as AudioManager }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(uiState.isControlsLocked) {
                    detectTapGestures(
                        onTap = { controlsVisible = !controlsVisible },
                        onDoubleTap = { offset ->
                            if (uiState.isControlsLocked) return@detectTapGestures
                            val isRight = offset.x > size.width / 2f
                            val delta = if (isRight) 10_000L else -10_000L
                            seekBy(delta)
                            gestureHudText = if (isRight) "+10s" else "-10s"
                            lifecycleScope.launch {
                                delay(750L)
                                gestureHudText = null
                            }
                        },
                        onLongPress = {
                            if (uiState.isControlsLocked) return@detectTapGestures
                            setPlaybackSpeed(2.0f)
                            gestureHudText = "2.0x Speed"
                        },
                        onPress = {
                            tryAwaitRelease()
                            if (gestureHudText == "2.0x Speed") {
                                setPlaybackSpeed(uiState.playbackSpeed)
                                gestureHudText = null
                            }
                        }
                    )
                }
                .pointerInput(uiState.isControlsLocked) {
                    var dragMode = 0 // 0=none, 1=horizontal seek, 2=brightness, 3=volume
                    var seekStartMs = 0L
                    var accumulatedX = 0f
                    var currentBrightness = window.attributes.screenBrightness.takeIf { it >= 0f } ?: 0.5f

                    detectDragGestures(
                        onDragStart = { startOffset ->
                            if (uiState.isControlsLocked) return@detectDragGestures
                            dragMode = 0
                            seekStartMs = uiState.positionMs
                            accumulatedX = 0f
                            currentBrightness = window.attributes.screenBrightness.takeIf { it >= 0f } ?: 0.5f
                        },
                        onDragEnd = {
                            if (dragMode == 1) {
                                val deltaMs = (accumulatedX / size.width.coerceAtLeast(1) * 90_000L).toLong()
                                seekTo((seekStartMs + deltaMs).coerceIn(0L, uiState.durationMs.coerceAtLeast(1L)))
                            }
                            dragMode = 0
                            gestureHudText = null
                        },
                        onDragCancel = {
                            dragMode = 0
                            gestureHudText = null
                        },
                        onDrag = { change, dragAmount ->
                            if (uiState.isControlsLocked) return@detectDragGestures
                            if (dragMode == 0) {
                                dragMode = if (abs(dragAmount.x) > abs(dragAmount.y)) {
                                    1
                                } else if (change.position.x < size.width / 2f) {
                                    2
                                } else {
                                    3
                                }
                            }
                            when (dragMode) {
                                1 -> {
                                    accumulatedX += dragAmount.x
                                    val deltaMs = (accumulatedX / size.width.coerceAtLeast(1) * 90_000L).toLong()
                                    val targetMs = (seekStartMs + deltaMs).coerceIn(0L, uiState.durationMs.coerceAtLeast(1L))
                                    val sign = if (deltaMs >= 0) "+" else "-"
                                    gestureHudText = "${formatDurationMs(targetMs)} ($sign${abs(deltaMs / 1000L)}s)"
                                }
                                2 -> {
                                    currentBrightness = (currentBrightness - dragAmount.y / size.height.coerceAtLeast(1))
                                        .coerceIn(0.05f, 1.0f)
                                    val lp = window.attributes
                                    lp.screenBrightness = currentBrightness
                                    window.attributes = lp
                                    gestureHudText = "Brightness ${(currentBrightness * 100).toInt()}%"
                                }
                                3 -> {
                                    val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                    val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                    val step = if (dragAmount.y < -12f) 1 else if (dragAmount.y > 12f) -1 else 0
                                    if (step != 0) {
                                        val nextVol = (curVol + step).coerceIn(0, maxVol)
                                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                                        gestureHudText = "Volume ${(nextVol * 100) / maxVol}%"
                                    }
                                }
                            }
                        }
                    )
                }
        ) {
            // Video SurfaceView (Hardware MediaCodec for Media3, or libmpv native SurfaceView)
            if (uiState.activeEngine == PlayerEngineType.MEDIA3_FFMPEG) {
                AndroidView(
                    factory = { ctx ->
                        val view = LayoutInflater.from(ctx)
                            .inflate(R.layout.view_drive_player_surface, null, false) as PlayerView
                        view.player = media3Controller?.exoPlayer
                        media3PlayerView = view
                        view
                    },
                    update = { view ->
                        if (view.player !== media3Controller?.exoPlayer) {
                            view.player = media3Controller?.exoPlayer
                        }
                        view.resizeMode = when (uiState.aspectRatio) {
                            AspectRatioMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                            AspectRatioMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                            AspectRatioMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            AspectRatioMode.RATIO_16_9 -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
                            AspectRatioMode.RATIO_4_3 -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                AndroidView(
                    factory = {
                        mpvController?.createSurfaceView() ?: android.view.SurfaceView(it)
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            if (!isInPip) {
                PlayerControlsOverlay(
                    state = uiState,
                    visible = controlsVisible,
                    gestureHudText = gestureHudText,
                    onBack = { finish() },
                    onPlayPause = { togglePlayPause() },
                    onSeekTo = { seekTo(it) },
                    onSeekBy = { seekBy(it) },
                    onToggleLock = { uiState = uiState.copy(isControlsLocked = !uiState.isControlsLocked) },
                    onEnterPip = { enterPipIfSupported() },
                    onToggleOrientation = {
                        requestedOrientation = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                        } else {
                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        }
                    },
                    onOpenQualitySheet = {
                        refreshQualityMenu()
                        showQualitySheet = true
                    },
                    onOpenTracksSheet = { showTracksSheet = true },
                    onOpenSettingsSheet = { showSettingsSheet = true },
                    onNextEpisode = {
                        uiState.nextEpisodeId?.let { nextId ->
                            saveProgressNow()
                            lifecycleScope.launch { initializePlayback(nextId, null, uiState.activeEngine) }
                        }
                    },
                    onRetry = {
                        val ver = uiState.activeVersion
                        if (ver != null) {
                            uiState = uiState.copy(errorMessage = null, isBuffering = true)
                            startEngine(uiState.activeEngine, ver, uiState.positionMs, uiState.selectedQuality)
                        }
                    }
                )
            }

            if (showQualitySheet) {
                QualityPickerSheet(
                    options = uiState.qualityOptions,
                    selectedPreference = uiState.selectedQuality,
                    onSelect = { opt ->
                        showQualitySheet = false
                        uiState = uiState.copy(
                            selectedQuality = opt.preference,
                            activeVersion = opt.version ?: uiState.activeVersion
                        )
                        lifecycleScope.launch {
                            container.preferencesStore.setPreferredQuality(opt.preference)
                            val targetVer = opt.version ?: uiState.activeVersion
                            val offlineFile = targetVer?.let {
                                container.downloadRepository.getCompletedFileByDriveId(it.driveFileId)
                            }
                            currentLocalFile = offlineFile
                            media3Controller?.switchQuality(
                                qualityPreference = opt.preference,
                                targetVersion = targetVer,
                                localOfflineFile = offlineFile,
                                transcoderProxyBaseUrl = currentTranscoderProxy
                            )
                        }
                    },
                    onDismiss = { showQualitySheet = false }
                )
            }

            if (showTracksSheet) {
                TracksPickerSheet(
                    audioTracks = uiState.audioTracks,
                    subtitleTracks = uiState.subtitleTracks,
                    driveSidecarSubtitles = uiState.driveSidecarSubtitles,
                    onSelectAudio = { track ->
                        media3Controller?.selectAudioTrack(track.groupIndex, track.trackIndex)
                        showTracksSheet = false
                    },
                    onSelectSubtitle = { track ->
                        media3Controller?.selectSubtitleTrack(track.groupIndex, track.trackIndex)
                        showTracksSheet = false
                    },
                    onDisableSubtitles = {
                        media3Controller?.disableSubtitles()
                        showTracksSheet = false
                    },
                    onSelectDriveSubtitle = { sidecar ->
                        media3Controller?.attachDriveSidecarSubtitle(sidecar)
                        showTracksSheet = false
                    },
                    onPickLocalSubtitle = {
                        showTracksSheet = false
                        subtitlePickerLauncher.launch(arrayOf("*/*"))
                    },
                    onDismiss = { showTracksSheet = false }
                )
            }

            if (showSettingsSheet) {
                PlayerSettingsSheet(
                    activeEngine = uiState.activeEngine,
                    playbackSpeed = uiState.playbackSpeed,
                    aspectRatio = uiState.aspectRatio,
                    showStats = uiState.showStatsOverlay,
                    onSwitchEngine = { newEngine ->
                        showSettingsSheet = false
                        if (newEngine != uiState.activeEngine) {
                            val ver = uiState.activeVersion
                            if (ver != null) {
                                val pos = uiState.positionMs
                                uiState = uiState.copy(activeEngine = newEngine, errorMessage = null, isBuffering = true)
                                startEngine(newEngine, ver, pos, uiState.selectedQuality)
                            }
                        }
                    },
                    onSetSpeed = { speed ->
                        uiState = uiState.copy(playbackSpeed = speed)
                        setPlaybackSpeed(speed)
                    },
                    onSetAspectRatio = { ratio ->
                        uiState = uiState.copy(aspectRatio = ratio)
                    },
                    onToggleStats = {
                        uiState = uiState.copy(showStatsOverlay = !uiState.showStatsOverlay)
                        showSettingsSheet = false
                    },
                    onDismiss = { showSettingsSheet = false }
                )
            }
        }

        DisposableEffect(Unit) {
            onDispose { saveProgressNow() }
        }
    }

    private fun togglePlayPause() {
        if (uiState.activeEngine == PlayerEngineType.MEDIA3_FFMPEG) {
            media3Controller?.exoPlayer?.let { p ->
                if (p.isPlaying) p.pause() else p.play()
            }
        } else {
            mpvController?.setPlaying(!uiState.isPlaying)
        }
    }

    private fun seekTo(positionMs: Long) {
        if (uiState.activeEngine == PlayerEngineType.MEDIA3_FFMPEG) {
            media3Controller?.exoPlayer?.seekTo(positionMs)
        } else {
            mpvController?.seekTo(positionMs)
        }
        uiState = uiState.copy(positionMs = positionMs)
    }

    private fun seekBy(deltaMs: Long) {
        val target = (uiState.positionMs + deltaMs).coerceIn(0L, uiState.durationMs.coerceAtLeast(1L))
        seekTo(target)
    }

    private fun setPlaybackSpeed(speed: Float) {
        if (uiState.activeEngine == PlayerEngineType.MEDIA3_FFMPEG) {
            media3Controller?.setPlaybackSpeed(speed)
        } else {
            mpvController?.setSpeed(speed)
        }
    }

    private fun enterPipIfSupported() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (uiState.isPlaying) {
            enterPipIfSupported()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPip = isInPictureInPictureMode
    }

    override fun onStop() {
        super.onStop()
        saveProgressNow(syncCloud = true)
        if (!isInPictureInPictureMode) {
            media3Controller?.exoPlayer?.pause()
            mpvController?.setPlaying(false)
        }
    }

    override fun onDestroy() {
        saveProgressNow(syncCloud = true)
        releaseEngines()
        super.onDestroy()
    }

    private fun saveProgressNow(syncCloud: Boolean = false) {
        val itemId = uiState.mediaItemId
        val fileId = uiState.activeVersion?.driveFileId ?: return
        val pos = uiState.positionMs
        val dur = uiState.durationMs
        if (itemId.isBlank() || dur <= 0L) return

        lifecycleScope.launch {
            container.mediaRepository.saveWatchProgress(itemId, fileId, pos, dur)
            if (syncCloud) {
                val prefs = container.preferencesStore.getSnapshot()
                if (prefs.autoSyncAppData) {
                    container.mediaRepository.syncCloudProgress()
                }
            }
        }
    }

    private fun releaseEngines() {
        media3PlayerView?.player = null
        media3Controller?.release()
        media3Controller = null
        mpvController?.release()
        mpvController = null
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}
