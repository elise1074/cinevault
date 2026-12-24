package com.cinevault.gateway.domain

enum class Role {
    VIEWER,
    CURATOR,
    ADMIN,
}

enum class CreditRole {
    ACTOR,
    DIRECTOR,
    WRITER,
    PRODUCER,
    CINEMATOGRAPHER,
}

enum class PersonDiscipline {
    CAST,
    CREATOR,
}

enum class MovieSortField {
    RELEASE_YEAR,
    TITLE,
    RATING,
    UPDATED_AT,
}

enum class PersonSortField {
    NAME,
    UPDATED_AT,
}

enum class SortDirection {
    ASC,
    DESC,
}

enum class ArtworkUploadJobStatus {
    PENDING_UPLOAD,
    QUEUED,
    PROCESSING,
    COMPLETED,
    FAILED,
}

data class AuthUserDto(
    val id: String,
    val email: String,
    val displayName: String,
    val role: Role,
    val createdAt: String,
)

data class AuthPayloadDto(
    val accessToken: String,
    val expiresInSeconds: Int,
    val user: AuthUserDto,
)

data class ArtworkDto(
    val id: String,
    val originalUrl: String,
    val thumbnailUrl: String,
    val contentType: String,
    val width: Int,
    val height: Int,
    val sizeBytes: Int,
    val sha256: String,
    val createdAt: String,
)

data class ArtworkUploadUrlPayloadDto(
    val jobId: String,
    val uploadUrl: String,
    val storageKey: String,
    val contentType: String,
    val sizeBytes: Int,
    val expiresInSeconds: Int,
)

data class ArtworkUploadJobDto(
    val id: String,
    val movieId: String,
    val status: ArtworkUploadJobStatus,
    val errorMessage: String?,
    val artwork: ArtworkDto?,
    val createdAt: String,
    val updatedAt: String,
)

data class MovieCreditDto(
    val id: String,
    val movieId: String,
    val personId: String,
    val role: CreditRole,
    val characterName: String?,
    val billingOrder: Int,
    val person: PersonDto,
)

data class MovieDto(
    val id: String,
    val title: String,
    val synopsis: String,
    val releaseYear: Int,
    val runtimeMinutes: Int,
    val genres: List<String>,
    val rating: Double?,
    val artwork: ArtworkDto?,
    val version: Int,
    val createdBy: String,
    val updatedBy: String,
    val createdAt: String,
    val updatedAt: String,
)

data class FilmographyEntryDto(
    val movieId: String,
    val movieTitle: String,
    val releaseYear: Int,
    val artworkThumbnailUrl: String?,
    val role: CreditRole,
    val characterName: String?,
)

data class PersonDto(
    val id: String,
    val name: String,
    val biography: String,
    val birthYear: Int?,
    val disciplines: List<PersonDiscipline>,
    val archived: Boolean,
    val version: Int,
    val createdBy: String,
    val updatedBy: String,
    val createdAt: String,
    val updatedAt: String,
)

data class PageInfoDto(
    val hasNextPage: Boolean,
    val endCursor: String?,
)

data class MovieEdgeDto(
    val node: MovieDto,
    val cursor: String,
)

data class MovieConnectionDto(
    val edges: List<MovieEdgeDto>,
    val pageInfo: PageInfoDto,
    val totalCount: Int,
)

data class PersonEdgeDto(
    val node: PersonDto,
    val cursor: String,
)

data class PersonConnectionDto(
    val edges: List<PersonEdgeDto>,
    val pageInfo: PageInfoDto,
    val totalCount: Int,
)

data class UnifiedSearchResultDto(
    val query: String,
    val movies: List<MovieDto>,
    val people: List<PersonDto>,
)

data class DeleteMoviePayloadDto(
    val id: String,
    val deleted: Boolean,
)

data class ArchivePersonPayloadDto(
    val id: String,
    val archived: Boolean,
    val deleted: Boolean,
)

data class WatchlistPayloadDto(
    val movieId: String,
    val inWatchlist: Boolean,
)

data class RegisterInput(
    val email: String,
    val displayName: String,
    val password: String,
)

data class LoginInput(
    val email: String,
    val password: String,
)

data class CreditInput(
    val personId: String,
    val role: CreditRole,
    val characterName: String? = null,
    val billingOrder: Int? = 0,
)

data class CreateMovieInput(
    val title: String,
    val synopsis: String,
    val releaseYear: Int,
    val runtimeMinutes: Int,
    val genres: List<String>,
    val rating: Double? = null,
    val credits: List<CreditInput>? = null,
)

data class UpdateMovieInput(
    val title: String,
    val synopsis: String,
    val releaseYear: Int,
    val runtimeMinutes: Int,
    val genres: List<String>,
    val rating: Double? = null,
    val expectedVersion: Int,
)

data class CreatePersonInput(
    val name: String,
    val biography: String,
    val birthYear: Int? = null,
    val disciplines: List<PersonDiscipline>,
)

data class UpdatePersonInput(
    val name: String,
    val biography: String,
    val birthYear: Int? = null,
    val disciplines: List<PersonDiscipline>,
    val expectedVersion: Int,
)

data class CreateArtworkUploadUrlInput(
    val movieId: String,
    val fileName: String,
    val contentType: String,
    val sizeBytes: Int,
)

class GatewayException(
    val code: String,
    override val message: String,
    val extensions: Map<String, Any> = emptyMap(),
) : RuntimeException(message)
