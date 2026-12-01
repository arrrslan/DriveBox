package com.arslan.drivebox.player

import android.content.Context
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.arslan.drivebox.data.auth.GoogleAuthManager
import com.arslan.drivebox.data.drive.DriveApiService
import com.arslan.drivebox.data.local.MediaVersionEntity
import dev.jdtech.mpv.MPVLib
import java.io.File

/**
 * Optional libmpv fallback engine rendered on a native SurfaceView.
 * Ideal for complex ASS/SSA anime subtitles, Hi10P, or exotic MKV containers.
 * Passes Google Drive OAuth Bearer header directly to MPV and enables MediaCodec hwdec.
 */
class MpvPlayerController(
    private val context: Context,
    private val authManager: GoogleAuthManager
) : MPVLib.EventObserver {

    interface Listener {
        fun onPositionChanged(positionMs: Long, durationMs: Long)
        fun onPlayingChanged(isPlaying: Boolean)
        fun onBufferingChanged(isBuffering: Boolean)
        fun onError(message: String)
    }

    companion object {
        // Matches libmpv C mpv_format enum (MPVLib.MpvFormat)
        private const val MPV_FORMAT_FLAG = 3
        private const val MPV_FORMAT_INT64 = 4
    }

    private var listener: Listener? = null
    private var isInitialized = false
    private var pendingUrl: String? = null
    private var pendingStartSec: Double = 0.0
    private var lastDurationMs: Long = 0L
    private var lastPositionMs: Long = 0L

    fun setListener(l: Listener?) {
        listener = l
    }

    fun createSurfaceView(): SurfaceView {
        return SurfaceView(context).apply {
            keepScreenOn = true
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    ensureInitialized()
                    if (isInitialized) {
                        MPVLib.attachSurface(holder.surface)
                        MPVLib.setOptionString("force-window", "yes")
                        MPVLib.setOptionString("vo", "gpu")
                        pendingUrl?.let { url ->
                            pendingUrl = null
                            loadUrlInternal(url, pendingStartSec)
                        }
                    }
                }

                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                    if (isInitialized) {
                        MPVLib.setPropertyString("android-surface-size", "${width}x$height")
                    }
                }

                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    if (isInitialized) {
                        MPVLib.setPropertyString("vo", "null")
                        MPVLib.setOptionString("force-window", "no")
                        MPVLib.detachSurface()
                    }
                }
            })
        }
    }

    private fun ensureInitialized() {
        if (isInitialized) return
        runCatching {
            MPVLib.create(context.applicationContext)
            MPVLib.setOptionString("profile", "fast")
            MPVLib.setOptionString("vo", "gpu")
            MPVLib.setOptionString("gpu-context", "android")
            MPVLib.setOptionString("opengl-es", "yes")
            MPVLib.setOptionString("hwdec", "mediacodec-copy")
            MPVLib.setOptionString("hwdec-codecs", "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1")
            MPVLib.setOptionString("ao", "audiotrack,opensles")
            MPVLib.setOptionString("cache", "yes")
            MPVLib.setOptionString("demuxer-max-bytes", "64MiB")
            MPVLib.setOptionString("demuxer-max-back-bytes", "32MiB")
            MPVLib.setOptionString("sub-auto", "fuzzy")
            MPVLib.setOptionString("keep-open", "yes")
            MPVLib.init()
            MPVLib.addObserver(this)
            MPVLib.observeProperty("time-pos", MPV_FORMAT_INT64)
            MPVLib.observeProperty("duration", MPV_FORMAT_INT64)
            MPVLib.observeProperty("pause", MPV_FORMAT_FLAG)
            MPVLib.observeProperty("paused-for-cache", MPV_FORMAT_FLAG)
            isInitialized = true
        }.onFailure { err ->
            listener?.onError("libmpv failed to initialize: ${err.localizedMessage}")
        }
    }

    fun loadMedia(
        version: MediaVersionEntity,
        localOfflineFile: File?,
        startPositionMs: Long
    ) {
        val url = when {
            localOfflineFile != null && localOfflineFile.exists() -> localOfflineFile.absolutePath
            !version.streamUrl.isNullOrBlank() -> version.streamUrl
            else -> DriveApiService.mediaStreamUrl(version.driveFileId)
        }
        val startSec = (startPositionMs.coerceAtLeast(0L)) / 1000.0

        if (!isInitialized) {
            pendingUrl = url
            pendingStartSec = startSec
            return
        }
        loadUrlInternal(url, startSec)
    }

    private fun loadUrlInternal(url: String, startSec: Double) {
        runCatching {
            if (url.contains("googleapis.com", ignoreCase = true)) {
                val token = authManager.getAccessTokenBlocking(forceRefresh = false)
                if (!token.isNullOrBlank()) {
                    MPVLib.setOptionString("http-header-fields", "Authorization: Bearer $token")
                }
            }
            if (startSec > 1.0) {
                MPVLib.setOptionString("start", startSec.toInt().toString())
            } else {
                MPVLib.setOptionString("start", "0")
            }
            MPVLib.command(arrayOf("loadfile", url, "replace"))
            MPVLib.setPropertyBoolean("pause", false)
        }.onFailure { err ->
            listener?.onError("libmpv load error: ${err.localizedMessage}")
        }
    }

    fun setPlaying(play: Boolean) {
        if (!isInitialized) return
        runCatching { MPVLib.setPropertyBoolean("pause", !play) }
    }

    fun seekTo(positionMs: Long) {
        if (!isInitialized) return
        val sec = (positionMs.coerceAtLeast(0L)) / 1000.0
        runCatching { MPVLib.command(arrayOf("seek", sec.toString(), "absolute")) }
    }

    fun setSpeed(speed: Float) {
        if (!isInitialized) return
        runCatching { MPVLib.setPropertyDouble("speed", speed.toDouble()) }
    }

    fun cycleAudioTrack() {
        if (!isInitialized) return
        runCatching { MPVLib.command(arrayOf("cycle", "audio")) }
    }

    fun cycleSubtitleTrack() {
        if (!isInitialized) return
        runCatching { MPVLib.command(arrayOf("cycle", "sub")) }
    }

    fun release() {
        if (!isInitialized) return
        isInitialized = false
        runCatching {
            MPVLib.removeObserver(this)
            MPVLib.destroy()
        }
    }

    override fun eventProperty(property: String) = Unit

    override fun eventProperty(property: String, value: Long) {
        when (property) {
            "time-pos" -> {
                lastPositionMs = value * 1000L
                listener?.onPositionChanged(lastPositionMs, lastDurationMs)
            }
            "duration" -> {
                lastDurationMs = value * 1000L
                listener?.onPositionChanged(lastPositionMs, lastDurationMs)
            }
        }
    }

    override fun eventProperty(property: String, value: Double) = Unit

    override fun eventProperty(property: String, value: Boolean) {
        when (property) {
            "pause" -> listener?.onPlayingChanged(!value)
            "paused-for-cache" -> listener?.onBufferingChanged(value)
        }
    }

    override fun eventProperty(property: String, value: String) = Unit

    override fun event(eventId: Int) = Unit
}
