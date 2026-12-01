package com.arslan.drivebox.data.tmdb

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

@Serializable
data class TmdbSearchMovieResponse(
    val results: List<TmdbMovieDto> = emptyList()
)

@Serializable
data class TmdbMovieDto(
    val id: Int,
    val title: String = "",
    @SerialName("original_title") val originalTitle: String? = null,
    val tagline: String? = null,
    val overview: String? = null,
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("backdrop_path") val backdropPath: String? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("vote_average") val voteAverage: Double? = null,
    val runtime: Int? = null,
    val genres: List<TmdbGenreDto> = emptyList(),
    val credits: TmdbCreditsDto? = null
) {
    val year: Int?
        get() = releaseDate?.take(4)?.toIntOrNull()
}

@Serializable
data class TmdbSearchTvResponse(
    val results: List<TmdbTvDto> = emptyList()
)

@Serializable
data class TmdbTvDto(
    val id: Int,
    val name: String = "",
    @SerialName("original_name") val originalName: String? = null,
    val tagline: String? = null,
    val overview: String? = null,
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("backdrop_path") val backdropPath: String? = null,
    @SerialName("first_air_date") val firstAirDate: String? = null,
    @SerialName("vote_average") val voteAverage: Double? = null,
    val genres: List<TmdbGenreDto> = emptyList(),
    @SerialName("created_by") val createdBy: List<TmdbCreatorDto> = emptyList(),
    val credits: TmdbCreditsDto? = null
) {
    val year: Int?
        get() = firstAirDate?.take(4)?.toIntOrNull()
}

@Serializable
data class TmdbCreatorDto(
    val name: String = ""
)

@Serializable
data class TmdbCreditsDto(
    val cast: List<TmdbCastMemberDto> = emptyList(),
    val crew: List<TmdbCrewMemberDto> = emptyList()
)

@Serializable
data class TmdbCastMemberDto(
    val name: String = "",
    val character: String = "",
    @SerialName("profile_path") val profilePath: String? = null
)

@Serializable
data class TmdbCrewMemberDto(
    val name: String = "",
    val job: String = ""
)

@Serializable
data class TmdbEpisodeDto(
    val id: Int,
    val name: String = "",
    val overview: String? = null,
    @SerialName("season_number") val seasonNumber: Int = 1,
    @SerialName("episode_number") val episodeNumber: Int = 1,
    @SerialName("still_path") val stillPath: String? = null,
    val runtime: Int? = null,
    @SerialName("vote_average") val voteAverage: Double? = null
)

@Serializable
data class TmdbGenreDto(
    val id: Int,
    val name: String
)

interface TmdbApiService {

    @GET("search/movie")
    suspend fun searchMovies(
        @Query("api_key") apiKey: String,
        @Query("query") query: String,
        @Query("year") year: Int? = null,
        @Query("include_adult") includeAdult: Boolean = false
    ): TmdbSearchMovieResponse

    @GET("movie/{movieId}")
    suspend fun getMovieDetails(
        @Path("movieId") movieId: Int,
        @Query("api_key") apiKey: String,
        @Query("append_to_response") appendToResponse: String = "credits"
    ): TmdbMovieDto

    @GET("search/tv")
    suspend fun searchTv(
        @Query("api_key") apiKey: String,
        @Query("query") query: String,
        @Query("first_air_date_year") year: Int? = null,
        @Query("include_adult") includeAdult: Boolean = false
    ): TmdbSearchTvResponse

    @GET("tv/{tvId}")
    suspend fun getTvDetails(
        @Path("tvId") tvId: Int,
        @Query("api_key") apiKey: String,
        @Query("append_to_response") appendToResponse: String = "credits"
    ): TmdbTvDto

    @GET("tv/{tvId}/season/{seasonNumber}/episode/{episodeNumber}")
    suspend fun getEpisodeDetails(
        @Path("tvId") tvId: Int,
        @Path("seasonNumber") seasonNumber: Int,
        @Path("episodeNumber") episodeNumber: Int,
        @Query("api_key") apiKey: String
    ): TmdbEpisodeDto

    companion object {
        const val BASE_URL = "https://api.themoviedb.org/3/"

        fun posterUrl(path: String?): String? =
            path?.takeIf { it.isNotBlank() }?.let { "https://image.tmdb.org/t/p/w500$it" }

        fun backdropUrl(path: String?): String? =
            path?.takeIf { it.isNotBlank() }?.let { "https://image.tmdb.org/t/p/w1280$it" }

        fun profileUrl(path: String?): String? =
            path?.takeIf { it.isNotBlank() }?.let { "https://image.tmdb.org/t/p/w185$it" }
    }
}
