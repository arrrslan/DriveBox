package com.arslan.drivebox.domain.model

enum class MediaType {
    MOVIE,
    EPISODE
}

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED
}

enum class PlayerEngineType(val label: String, val subtitle: String) {
    MEDIA3_FFMPEG(
        label = "Media3 + FFmpeg (Recommended)",
        subtitle = "Hardware MediaCodec + SurfaceView, 512 MB disk cache, FFmpeg audio (AC3/DTS/TrueHD/FLAC)"
    ),
    LIBMPV(
        label = "libmpv Fallback Engine",
        subtitle = "Best for complex ASS/SSA anime subtitles, Hi10P, and exotic MKV containers"
    )
}

enum class QualityPreference(
    val label: String,
    val maxHeight: Int,
    val minBitrateMbps: Double
) {
    AUTO("Auto", Int.MAX_VALUE, 0.0),
    P480("480p", 480, 1.5),
    P720("720p", 720, 3.5),
    P1080("1080p", 1080, 7.5),
    ORIGINAL("Original (Max)", Int.MAX_VALUE, 15.0);

    companion object {
        fun fromName(name: String?): QualityPreference =
            entries.firstOrNull { it.name == name } ?: AUTO
    }
}

enum class AspectRatioMode(val label: String) {
    FIT("Fit"),
    FILL("Fill"),
    ZOOM("Zoom"),
    RATIO_16_9("16:9"),
    RATIO_4_3("4:3")
}
