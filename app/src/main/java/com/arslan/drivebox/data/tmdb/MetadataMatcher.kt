package com.arslan.drivebox.data.tmdb

import com.arslan.drivebox.data.local.CastMember
import com.arslan.drivebox.data.local.MediaDao
import com.arslan.drivebox.data.local.MediaItemEntity
import com.arslan.drivebox.data.local.PreferencesStore
import com.arslan.drivebox.domain.model.MediaType
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

data class TmdbSearchCandidate(
    val tmdbId: Int,
    val title: String,
    val year: Int?,
    val overview: String?,
    val posterUrl: String?,
    val backdropUrl: String?,
    val rating: Double?,
    val mediaType: MediaType
)

/**
 * Matches parsed Google Drive video filenames to TMDB metadata with in-memory memoization
 * to avoid duplicate API requests across multi-version files or multi-episode TV seasons.
 * Also powers one-tap "Fix Match" overrides.
 */
class MetadataMatcher(
    private val tmdbApi: TmdbApiService,
    private val mediaDao: MediaDao,
    private val preferencesStore: PreferencesStore
) {
    private val movieCache = ConcurrentHashMap<String, TmdbMovieDto>()
    private val tvCache = ConcurrentHashMap<String, TmdbTvDto>()
    private val castJsonCodec = Json { ignoreUnknownKeys = true }

    /**
     * Re-enriches any previously scanned Drive items once a TMDB Key is added or updated,
     * upgrading fallback titles/thumbnails into full TMDB posters, backdrops, ratings & cast.
     */
    suspend fun enrichExistingLibrary(): Int {
        val apiKey = preferencesStore.getSnapshot().tmdbKey
        if (apiKey.isBlank()) return 0

        var updatedCount = 0
        val existingItems = mediaDao.getAllItemsSnapshot()
        for (item in existingItems) {
            if (item.tmdbId != null && !item.castJson.isNullOrBlank()) continue
            val parsed = ParsedMediaInfo(
                cleanTitle = item.showTitle ?: item.title,
                year = item.year,
                mediaType = item.mediaType,
                seasonNumber = item.seasonNumber,
                episodeNumber = item.episodeNumber
            )
            val enriched = enrichParsedMedia(parsed, item.posterUrl)
            if (enriched.tmdbId != null) {
                val merged = enriched.copy(
                    id = item.id,
                    isFavorite = item.isFavorite,
                    addedAt = item.addedAt,
                    updatedAt = System.currentTimeMillis()
                )
                mediaDao.upsertMedia(merged)
                updatedCount++
            }
        }
        return updatedCount
    }

    private fun serializeCast(credits: TmdbCreditsDto?): String? {
        val list = credits?.cast?.take(12)?.map {
            CastMember(
                name = it.name,
                character = it.character,
                profileUrl = TmdbApiService.profileUrl(it.profilePath)
            )
        }.orEmpty()
        return if (list.isEmpty()) null else castJsonCodec.encodeToString(list)
    }

    suspend fun enrichParsedMedia(
        parsed: ParsedMediaInfo,
        fallbackThumbnail: String? = null
    ): MediaItemEntity {
        val apiKey = preferencesStore.getSnapshot().tmdbKey
        if (apiKey.isBlank()) {
            return buildFallbackEntity(parsed, fallbackThumbnail)
        }

        return when (parsed.mediaType) {
            MediaType.MOVIE -> matchMovie(parsed, apiKey, fallbackThumbnail)
            MediaType.EPISODE -> matchEpisode(parsed, apiKey, fallbackThumbnail)
        }
    }

    suspend fun searchCandidates(
        query: String,
        mediaType: MediaType,
        year: Int? = null
    ): Result<List<TmdbSearchCandidate>> = runCatching {
        val apiKey = preferencesStore.getSnapshot().tmdbKey
        if (apiKey.isBlank()) {
            error("Add your TMDB Key in Settings to use Fix Match search.")
        }

        // Support direct numeric TMDB ID paste!
        val numericId = query.trim().toIntOrNull()
        if (numericId != null) {
            return@runCatching when (mediaType) {
                MediaType.MOVIE -> {
                    val m = tmdbApi.getMovieDetails(numericId, apiKey)
                    listOf(
                        TmdbSearchCandidate(
                            tmdbId = m.id,
                            title = m.title,
                            year = m.year,
                            overview = m.overview,
                            posterUrl = TmdbApiService.posterUrl(m.posterPath),
                            backdropUrl = TmdbApiService.backdropUrl(m.backdropPath),
                            rating = m.voteAverage,
                            mediaType = MediaType.MOVIE
                        )
                    )
                }
                MediaType.EPISODE -> {
                    val tv = tmdbApi.getTvDetails(numericId, apiKey)
                    listOf(
                        TmdbSearchCandidate(
                            tmdbId = tv.id,
                            title = tv.name,
                            year = tv.year,
                            overview = tv.overview,
                            posterUrl = TmdbApiService.posterUrl(tv.posterPath),
                            backdropUrl = TmdbApiService.backdropUrl(tv.backdropPath),
                            rating = tv.voteAverage,
                            mediaType = MediaType.EPISODE
                        )
                    )
                }
            }
        }

        when (mediaType) {
            MediaType.MOVIE -> tmdbApi.searchMovies(apiKey, query, year).results.map { m ->
                TmdbSearchCandidate(
                    tmdbId = m.id,
                    title = m.title,
                    year = m.year,
                    overview = m.overview,
                    posterUrl = TmdbApiService.posterUrl(m.posterPath),
                    backdropUrl = TmdbApiService.backdropUrl(m.backdropPath),
                    rating = m.voteAverage,
                    mediaType = MediaType.MOVIE
                )
            }
            MediaType.EPISODE -> tmdbApi.searchTv(apiKey, query, year).results.map { tv ->
                TmdbSearchCandidate(
                    tmdbId = tv.id,
                    title = tv.name,
                    year = tv.year,
                    overview = tv.overview,
                    posterUrl = TmdbApiService.posterUrl(tv.posterPath),
                    backdropUrl = TmdbApiService.backdropUrl(tv.backdropPath),
                    rating = tv.voteAverage,
                    mediaType = MediaType.EPISODE
                )
            }
        }
    }

    /**
     * One-tap Fix Match: applies user-selected TMDB match and locks isManualMatch = true
     * so future incremental scans never revert the correction.
     */
    suspend fun applyManualMatch(
        mediaItemId: String,
        candidate: TmdbSearchCandidate
    ): Result<MediaItemEntity> = runCatching {
        val current = mediaDao.getById(mediaItemId)?.item
            ?: error("Media item not found")
        val apiKey = preferencesStore.getSnapshot().tmdbKey

        val updated = when (candidate.mediaType) {
            MediaType.MOVIE -> {
                val details = runCatching { tmdbApi.getMovieDetails(candidate.tmdbId, apiKey) }.getOrNull()
                current.copy(
                    mediaType = MediaType.MOVIE,
                    title = details?.title ?: candidate.title,
                    originalTitle = details?.originalTitle,
                    overview = details?.overview ?: candidate.overview,
                    year = details?.year ?: candidate.year,
                    tmdbId = candidate.tmdbId,
                    posterUrl = TmdbApiService.posterUrl(details?.posterPath) ?: candidate.posterUrl,
                    backdropUrl = TmdbApiService.backdropUrl(details?.backdropPath) ?: candidate.backdropUrl,
                    rating = details?.voteAverage ?: candidate.rating,
                    genres = details?.genres?.joinToString(" • ") { it.name }?.ifBlank { current.genres },
                    runtimeMinutes = details?.runtime ?: current.runtimeMinutes,
                    isManualMatch = true,
                    updatedAt = System.currentTimeMillis()
                )
            }
            MediaType.EPISODE -> {
                val tvDetails = runCatching { tmdbApi.getTvDetails(candidate.tmdbId, apiKey) }.getOrNull()
                val s = current.seasonNumber ?: 1
                val e = current.episodeNumber ?: 1
                val epDetails = runCatching {
                    tmdbApi.getEpisodeDetails(candidate.tmdbId, s, e, apiKey)
                }.getOrNull()
                current.copy(
                    mediaType = MediaType.EPISODE,
                    title = tvDetails?.name ?: candidate.title,
                    showTitle = tvDetails?.name ?: candidate.title,
                    showTmdbId = candidate.tmdbId,
                    tmdbId = epDetails?.id ?: candidate.tmdbId,
                    episodeTitle = epDetails?.name ?: current.episodeTitle,
                    overview = epDetails?.overview?.ifBlank { tvDetails?.overview } ?: candidate.overview,
                    year = tvDetails?.year ?: candidate.year,
                    posterUrl = TmdbApiService.posterUrl(tvDetails?.posterPath) ?: candidate.posterUrl,
                    backdropUrl = TmdbApiService.backdropUrl(tvDetails?.backdropPath) ?: candidate.backdropUrl,
                    stillUrl = TmdbApiService.backdropUrl(epDetails?.stillPath) ?: current.stillUrl,
                    rating = epDetails?.voteAverage ?: tvDetails?.voteAverage ?: candidate.rating,
                    genres = tvDetails?.genres?.joinToString(" • ") { it.name }?.ifBlank { current.genres },
                    runtimeMinutes = epDetails?.runtime ?: current.runtimeMinutes,
                    isManualMatch = true,
                    updatedAt = System.currentTimeMillis()
                )
            }
        }

        mediaDao.upsertMedia(updated)
        updated
    }

    private suspend fun matchMovie(
        parsed: ParsedMediaInfo,
        apiKey: String,
        fallbackThumbnail: String?
    ): MediaItemEntity {
        val cacheKey = "${parsed.cleanTitle.lowercase()}_${parsed.year ?: 0}"
        val matched = movieCache[cacheKey] ?: runCatching {
            val search = tmdbApi.searchMovies(apiKey, parsed.cleanTitle, parsed.year)
            val top = search.results.firstOrNull()
                ?: if (parsed.year != null) tmdbApi.searchMovies(apiKey, parsed.cleanTitle, null).results.firstOrNull()
                else null
            top?.let {
                val detailed = runCatching { tmdbApi.getMovieDetails(it.id, apiKey) }.getOrDefault(it)
                movieCache[cacheKey] = detailed
                detailed
            }
        }.getOrNull()

        if (matched == null) return buildFallbackEntity(parsed, fallbackThumbnail)

        val canonicalId = parsed.canonicalKey(tmdbId = matched.id)
        val existing = mediaDao.getById(canonicalId)?.item
        if (existing?.isManualMatch == true) return existing

        val director = matched.credits?.crew
            ?.firstOrNull { it.job.equals("Director", ignoreCase = true) }?.name

        return MediaItemEntity(
            id = canonicalId,
            mediaType = MediaType.MOVIE,
            title = matched.title.ifBlank { parsed.cleanTitle },
            originalTitle = matched.originalTitle,
            tagline = matched.tagline?.takeIf { it.isNotBlank() },
            overview = matched.overview,
            director = director,
            castJson = serializeCast(matched.credits),
            year = matched.year ?: parsed.year,
            tmdbId = matched.id,
            posterUrl = TmdbApiService.posterUrl(matched.posterPath) ?: fallbackThumbnail,
            backdropUrl = TmdbApiService.backdropUrl(matched.backdropPath) ?: fallbackThumbnail,
            rating = matched.voteAverage,
            genres = matched.genres.joinToString(" • ") { it.name }.ifBlank { null },
            runtimeMinutes = matched.runtime,
            isFavorite = existing?.isFavorite ?: false,
            addedAt = existing?.addedAt ?: System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
    }

    private suspend fun matchEpisode(
        parsed: ParsedMediaInfo,
        apiKey: String,
        fallbackThumbnail: String?
    ): MediaItemEntity {
        val cacheKey = parsed.cleanTitle.lowercase()
        val matchedShow = tvCache[cacheKey] ?: runCatching {
            val top = tmdbApi.searchTv(apiKey, parsed.cleanTitle, parsed.year).results.firstOrNull()
                ?: tmdbApi.searchTv(apiKey, parsed.cleanTitle, null).results.firstOrNull()
            top?.let {
                val detailed = runCatching { tmdbApi.getTvDetails(it.id, apiKey) }.getOrDefault(it)
                tvCache[cacheKey] = detailed
                detailed
            }
        }.getOrNull()

        if (matchedShow == null) return buildFallbackEntity(parsed, fallbackThumbnail)

        val s = parsed.seasonNumber ?: 1
        val e = parsed.episodeNumber ?: 1
        val canonicalId = parsed.canonicalKey(showTmdbId = matchedShow.id)
        val existing = mediaDao.getById(canonicalId)?.item
        if (existing?.isManualMatch == true) return existing

        val epDetails = runCatching {
            tmdbApi.getEpisodeDetails(matchedShow.id, s, e, apiKey)
        }.getOrNull()

        val creator = matchedShow.createdBy.firstOrNull()?.name
        return MediaItemEntity(
            id = canonicalId,
            mediaType = MediaType.EPISODE,
            title = matchedShow.name.ifBlank { parsed.cleanTitle },
            originalTitle = matchedShow.originalName,
            tagline = matchedShow.tagline?.takeIf { it.isNotBlank() },
            overview = epDetails?.overview?.ifBlank { matchedShow.overview } ?: matchedShow.overview,
            director = creator,
            castJson = serializeCast(matchedShow.credits),
            year = matchedShow.year ?: parsed.year,
            tmdbId = epDetails?.id ?: matchedShow.id,
            showTmdbId = matchedShow.id,
            showTitle = matchedShow.name.ifBlank { parsed.cleanTitle },
            seasonNumber = s,
            episodeNumber = e,
            episodeTitle = epDetails?.name ?: "Episode $e",
            posterUrl = TmdbApiService.posterUrl(matchedShow.posterPath) ?: fallbackThumbnail,
            backdropUrl = TmdbApiService.backdropUrl(matchedShow.backdropPath) ?: fallbackThumbnail,
            stillUrl = TmdbApiService.backdropUrl(epDetails?.stillPath) ?: fallbackThumbnail,
            rating = epDetails?.voteAverage ?: matchedShow.voteAverage,
            genres = matchedShow.genres.joinToString(" • ") { it.name }.ifBlank { null },
            runtimeMinutes = epDetails?.runtime,
            isFavorite = existing?.isFavorite ?: false,
            addedAt = existing?.addedAt ?: System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
    }

    private fun buildFallbackEntity(
        parsed: ParsedMediaInfo,
        fallbackThumbnail: String?
    ): MediaItemEntity {
        val id = parsed.canonicalKey()
        return MediaItemEntity(
            id = id,
            mediaType = parsed.mediaType,
            title = parsed.cleanTitle,
            year = parsed.year,
            showTitle = if (parsed.mediaType == MediaType.EPISODE) parsed.cleanTitle else null,
            seasonNumber = parsed.seasonNumber,
            episodeNumber = parsed.episodeNumber,
            episodeTitle = parsed.episodeNumber?.let { "Episode $it" },
            posterUrl = fallbackThumbnail,
            backdropUrl = fallbackThumbnail,
            stillUrl = fallbackThumbnail
        )
    }
}
