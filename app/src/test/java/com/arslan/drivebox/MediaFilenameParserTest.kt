package com.arslan.drivebox

import com.arslan.drivebox.data.tmdb.MediaFilenameParser
import com.arslan.drivebox.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaFilenameParserTest {

    @Test
    fun parsesMovieWithResolutionCodecsAndHdr() {
        val parsed = MediaFilenameParser.parse(
            "Inception.2010.2160p.UHD.BluRay.x265.HDR10.DTS-HD.MA.mkv"
        )
        assertEquals(MediaType.MOVIE, parsed.mediaType)
        assertEquals("Inception", parsed.cleanTitle)
        assertEquals(2010, parsed.year)
        assertEquals(2160, parsed.resolutionHeight)
        assertEquals("4K", parsed.qualityLabel)
        assertEquals("HEVC", parsed.videoCodec)
        assertEquals("DTS", parsed.audioCodec)
        assertEquals("HDR", parsed.hdrTag)
    }

    @Test
    fun groupsMultiResolutionVersionsUnderSameCanonicalKey() {
        val v480 = MediaFilenameParser.parse("Interstellar.2014.480p.WEBRip.x264.mp4")
        val v720 = MediaFilenameParser.parse("Interstellar.2014.720p.BluRay.x264.mkv")
        val v1080 = MediaFilenameParser.parse("Interstellar.2014.1080p.BluRay.x265.EAC3.mkv")

        assertEquals(v480.canonicalKey(), v720.canonicalKey())
        assertEquals(v720.canonicalKey(), v1080.canonicalKey())
        assertEquals(480, v480.resolutionHeight)
        assertEquals(720, v720.resolutionHeight)
        assertEquals(1080, v1080.resolutionHeight)
    }

    @Test
    fun parsesTvShowEpisodeStandardFormat() {
        val parsed = MediaFilenameParser.parse("Breaking.Bad.S02E05.720p.BluRay.x264.mkv")
        assertEquals(MediaType.EPISODE, parsed.mediaType)
        assertEquals("Breaking Bad", parsed.cleanTitle)
        assertEquals(2, parsed.seasonNumber)
        assertEquals(5, parsed.episodeNumber)
        assertEquals(720, parsed.resolutionHeight)
    }

    @Test
    fun parsesTvShowFromSeasonFolderContext() {
        val parsed = MediaFilenameParser.parse(
            fileName = "Episode 03.1080p.mkv",
            parentFolderName = "Season 01",
            grandParentFolderName = "Dark (2017)"
        )
        assertEquals(MediaType.EPISODE, parsed.mediaType)
        assertEquals("Dark", parsed.cleanTitle)
        assertEquals(2017, parsed.year)
        assertEquals(1, parsed.seasonNumber)
        assertEquals(3, parsed.episodeNumber)
        assertEquals(1080, parsed.resolutionHeight)
    }

    @Test
    fun detectsSubtitleFilesAndLanguages() {
        assertTrue(MediaFilenameParser.isSubtitleFile("Dune.2021.en.srt"))
        assertTrue(MediaFilenameParser.isSubtitleFile("Anime.S01E01.ass"))
        assertEquals("English", MediaFilenameParser.parseSubtitleLanguage("Dune.2021.eng.srt"))
        assertEquals("Urdu", MediaFilenameParser.parseSubtitleLanguage("Movie.ur.vtt"))
    }
}
