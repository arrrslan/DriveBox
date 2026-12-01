package com.arslan.drivebox.data.tmdb

import com.arslan.drivebox.domain.model.MediaType

data class ParsedMediaInfo(
    val cleanTitle: String,
    val year: Int?,
    val mediaType: MediaType,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val resolutionHeight: Int = 0,
    val qualityLabel: String = "Original",
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val hdrTag: String? = null
) {
    /**
     * Canonical grouping key so multiple quality files of the same Movie/Episode
     * (e.g. "Inception.2010.720p.mkv" & "Inception.2010.1080p.mkv") merge into ONE item
     * with selectable quality versions!
     */
    fun canonicalKey(tmdbId: Int? = null, showTmdbId: Int? = null): String {
        return when (mediaType) {
            MediaType.MOVIE -> {
                if (tmdbId != null) {
                    "movie:tmdb:$tmdbId"
                } else {
                    val norm = normalizeKey(cleanTitle)
                    "movie:title:$norm:${year ?: 0}"
                }
            }
            MediaType.EPISODE -> {
                val s = seasonNumber ?: 1
                val e = episodeNumber ?: 1
                if (showTmdbId != null) {
                    "tv:tmdb:$showTmdbId:s${s}e${e}"
                } else {
                    "tv:title:${normalizeKey(cleanTitle)}:s${s}e${e}"
                }
            }
        }
    }

    private fun normalizeKey(input: String): String =
        input.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
}

object MediaFilenameParser {

    private val VIDEO_EXTENSIONS = setOf(
        "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v", "ts", "m2ts", "mpg", "mpeg", "3gp"
    )

    private val SUBTITLE_EXTENSIONS = setOf("srt", "ass", "ssa", "vtt", "sub")

    private val SEASON_EPISODE_PATTERNS = listOf(
        // S01E02, s1e02, S01.E02, S01_E02, S01 E02
        Regex("""(?i)[.\s_\-\[]?S(\d{1,2})[.\s_\-]?E(\d{1,3})\b"""),
        // 1x02, 01x12
        Regex("""(?i)[.\s_\-\[](\d{1,2})x(\d{1,3})\b"""),
        // Season 1 Episode 2
        Regex("""(?i)Season\s*(\d{1,2})\s*Episode\s*(\d{1,3})\b""")
    )

    private val EPISODE_ONLY_PATTERN = Regex("""(?i)\b(?:Ep?|Episode)[.\s_\-]?(\d{1,3})\b""")
    private val SEASON_FOLDER_PATTERN = Regex("""(?i)^(?:Season|S)[.\s_\-]?(\d{1,2})$""")
    private val YEAR_PATTERN = Regex("""(?:^|[.\s_\-(\[])((?:19|20)\d{2})(?:$|[.\s_\-)\]])""")

    private val RESOLUTION_PATTERNS = listOf(
        Regex("""(?i)\b(2160p|4K|UHD)\b""") to (2160 to "4K"),
        Regex("""(?i)\b(1440p|2K|QHD)\b""") to (1440 to "1440p"),
        Regex("""(?i)\b(1080p|FHD)\b""") to (1080 to "1080p"),
        Regex("""(?i)\b(720p|HD)\b""") to (720 to "720p"),
        Regex("""(?i)\b(480p|SD)\b""") to (480 to "480p"),
        Regex("""(?i)\b(360p)\b""") to (360 to "360p")
    )

    private val VIDEO_CODEC_PATTERNS = listOf(
        Regex("""(?i)\b(AV1)\b""") to "AV1",
        Regex("""(?i)\b(HEVC|x265|H\.?265)\b""") to "HEVC",
        Regex("""(?i)\b(AVC|x264|H\.?264)\b""") to "H.264",
        Regex("""(?i)\b(VP9)\b""") to "VP9"
    )

    private val AUDIO_CODEC_PATTERNS = listOf(
        Regex("""(?i)\b(TrueHD|Atmos)\b""") to "TrueHD",
        Regex("""(?i)\b(DTS[\-.]?HD[\-.]?MA|DTS[\-.]?X|DTS)\b""") to "DTS",
        Regex("""(?i)\b(EAC3|DDP5\.1|DDP|DD\+|E-AC-3)\b""") to "EAC3",
        Regex("""(?i)\b(AC3|DD5\.1|DD)\b""") to "AC3",
        Regex("""(?i)\b(FLAC)\b""") to "FLAC",
        Regex("""(?i)\b(Opus)\b""") to "Opus",
        Regex("""(?i)\b(AAC)\b""") to "AAC"
    )

    private val HDR_PATTERNS = listOf(
        Regex("""(?i)\b(DoVi|Dolby[\s.\-]?Vision|DV)\b""") to "Dolby Vision",
        Regex("""(?i)\b(HDR10\+)\b""") to "HDR10+",
        Regex("""(?i)\b(HDR10|HDR)\b""") to "HDR"
    )

    private val JUNK_TOKENS = Regex(
        """(?i)\b(2160p|1440p|1080p|720p|480p|360p|4K|UHD|FHD|BluRay|Blu-Ray|BRRip|BDRip|WEBRip|WEB-DL|WEB|HDRip|DVDRip|HDTV|REMUX|x264|x265|H\.?264|H\.?265|HEVC|AVC|AV1|10bit|8bit|HDR10\+?|HDR|DV|DoVi|AAC\d*\.?\d*|AC3|EAC3|DDP?\d*\.?\d*|DTS[\-.]?HD|DTS|TrueHD|Atmos|FLAC|Opus|5\.1|7\.1|2\.0|PROPER|REPACK|EXTENDED|UNRATED|DIRECTORS\.CUT|YTS|YIFY|RARBG|NF|AMZN|DSNP|HMAX|ATVP)\b.*"""
    )

    fun isVideoFile(fileName: String, mimeType: String? = null): Boolean {
        if (mimeType != null && mimeType.startsWith("video/", ignoreCase = true)) return true
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return ext in VIDEO_EXTENSIONS
    }

    fun isSubtitleFile(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return ext in SUBTITLE_EXTENSIONS
    }

    fun parseSubtitleLanguage(fileName: String): String? {
        val base = fileName.substringBeforeLast('.')
        val parts = base.split('.', '_', '-', ' ')
        val candidate = parts.lastOrNull()?.lowercase() ?: return null
        return when (candidate) {
            "en", "eng", "english" -> "English"
            "es", "spa", "spanish" -> "Spanish"
            "fr", "fre", "fra", "french" -> "French"
            "de", "ger", "deu", "german" -> "German"
            "ar", "ara", "arabic" -> "Arabic"
            "ur", "urd", "urdu" -> "Urdu"
            "hi", "hin", "hindi" -> "Hindi"
            "ja", "jpn", "japanese" -> "Japanese"
            "ko", "kor", "korean" -> "Korean"
            "zh", "chi", "zho", "chinese" -> "Chinese"
            "pt", "por", "portuguese" -> "Portuguese"
            else -> if (candidate.length in 2..3 && candidate.all { it.isLetter() }) candidate.uppercase() else null
        }
    }

    fun parse(
        fileName: String,
        parentFolderName: String? = null,
        grandParentFolderName: String? = null,
        metadataHeight: Int? = null
    ): ParsedMediaInfo {
        val withoutExt = fileName.substringBeforeLast('.')

        // Extract technical tags first
        val (parsedHeight, parsedQuality) = detectResolution(withoutExt, metadataHeight)
        val videoCodec = VIDEO_CODEC_PATTERNS.firstOrNull { it.first.containsMatchIn(withoutExt) }?.second
        val audioCodec = AUDIO_CODEC_PATTERNS.firstOrNull { it.first.containsMatchIn(withoutExt) }?.second
        val hdrTag = HDR_PATTERNS.firstOrNull { it.first.containsMatchIn(withoutExt) }?.second

        // Check for explicit TV SxxExx or NxNN pattern
        for (pattern in SEASON_EPISODE_PATTERNS) {
            val match = pattern.find(withoutExt)
            if (match != null) {
                val season = match.groupValues[1].toIntOrNull() ?: 1
                val episode = match.groupValues[2].toIntOrNull() ?: 1
                val rawShowTitle = withoutExt.substring(0, match.range.first)
                val showTitle = cleanTitleString(rawShowTitle)
                    .ifBlank { inferShowTitleFromFolders(parentFolderName, grandParentFolderName) }
                val year = extractYear(rawShowTitle) ?: extractYear(grandParentFolderName ?: "")
                return ParsedMediaInfo(
                    cleanTitle = showTitle.ifBlank { cleanTitleString(withoutExt) },
                    year = year,
                    mediaType = MediaType.EPISODE,
                    seasonNumber = season,
                    episodeNumber = episode,
                    resolutionHeight = parsedHeight,
                    qualityLabel = parsedQuality,
                    videoCodec = videoCodec,
                    audioCodec = audioCodec,
                    hdrTag = hdrTag
                )
            }
        }

        // Check folder-based season (e.g., "Breaking Bad/Season 02/Episode 05.mkv")
        val folderSeasonMatch = parentFolderName?.let { SEASON_FOLDER_PATTERN.find(it.trim()) }
        if (folderSeasonMatch != null) {
            val season = folderSeasonMatch.groupValues[1].toIntOrNull() ?: 1
            val epMatch = EPISODE_ONLY_PATTERN.find(withoutExt)
                ?: Regex("""^(\d{1,3})\b""").find(withoutExt.trim())
            val episode = epMatch?.groupValues?.get(1)?.toIntOrNull() ?: 1
            val showTitle = cleanTitleString(grandParentFolderName ?: withoutExt)
            return ParsedMediaInfo(
                cleanTitle = showTitle.ifBlank { cleanTitleString(withoutExt) },
                year = extractYear(grandParentFolderName ?: ""),
                mediaType = MediaType.EPISODE,
                seasonNumber = season,
                episodeNumber = episode,
                resolutionHeight = parsedHeight,
                qualityLabel = parsedQuality,
                videoCodec = videoCodec,
                audioCodec = audioCodec,
                hdrTag = hdrTag
            )
        }

        // Otherwise treat as Movie
        val yearMatch = YEAR_PATTERN.find(withoutExt)
        val year = yearMatch?.groupValues?.get(1)?.toIntOrNull()
        val rawTitle = if (yearMatch != null && yearMatch.range.first > 1) {
            withoutExt.substring(0, yearMatch.range.first)
        } else {
            withoutExt
        }

        return ParsedMediaInfo(
            cleanTitle = cleanTitleString(rawTitle).ifBlank { cleanTitleString(withoutExt) },
            year = year,
            mediaType = MediaType.MOVIE,
            resolutionHeight = parsedHeight,
            qualityLabel = parsedQuality,
            videoCodec = videoCodec,
            audioCodec = audioCodec,
            hdrTag = hdrTag
        )
    }

    private fun detectResolution(text: String, metadataHeight: Int?): Pair<Int, String> {
        for ((regex, pair) in RESOLUTION_PATTERNS) {
            if (regex.containsMatchIn(text)) return pair
        }
        val h = metadataHeight ?: 0
        return when {
            h >= 2000 -> 2160 to "4K"
            h >= 1400 -> 1440 to "1440p"
            h >= 1000 -> 1080 to "1080p"
            h >= 680 -> 720 to "720p"
            h >= 400 -> 480 to "480p"
            h > 0 -> h to "${h}p"
            else -> 0 to "Original"
        }
    }

    private fun inferShowTitleFromFolders(parent: String?, grandParent: String?): String {
        if (parent != null && SEASON_FOLDER_PATTERN.matches(parent.trim())) {
            return cleanTitleString(grandParent.orEmpty())
        }
        return cleanTitleString(parent.orEmpty())
    }

    private fun extractYear(text: String): Int? =
        YEAR_PATTERN.find(text)?.groupValues?.get(1)?.toIntOrNull()

    private fun cleanTitleString(raw: String): String {
        val stripped = raw
            .replace(Regex("""\[[^\]]*]"""), " ")
            .replace(Regex("""\((?:19|20)\d{2}\)"""), " ")
            .replace('.', ' ')
            .replace('_', ' ')
            .replace(JUNK_TOKENS, " ")
            .replace(Regex("""\s+-\s*$"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '-', '.', '_')
        return stripped
    }
}
