package com.cinevault.catalog.domain

import java.time.Instant
import java.util.UUID

enum class SortDirection {
    ASC,
    DESC,
}

enum class CreditRole {
    ACTOR,
    DIRECTOR,
    WRITER,
    PRODUCER,
    CINEMATOGRAPHER,
}

enum class MovieSortField {
    RELEASE_YEAR,
    TITLE,
    RATING,
    UPDATED_AT,
}

enum class PersonDiscipline {
    CAST,
    CREATOR,
}

enum class PersonSortField {
    NAME,
    UPDATED_AT,
}

enum class ArtworkJobStatus {
    PENDING_UPLOAD,
    QUEUED,
    PROCESSING,
    COMPLETED,
    FAILED,
}

data class ArtworkRecord(
    val id: UUID,
    val storageKey: String,
    val thumbnailKey: String,
    val contentType: String,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val sha256: String,
    val createdAt: Instant,
)

data class PersonRecord(
    val id: UUID,
    val name: String,
    val nameNormalized: String,
    val biography: String,
    val birthYear: Int?,
    val disciplines: List<PersonDiscipline>,
    val archived: Boolean,
    val version: Int,
    val createdBy: String,
    val updatedBy: String,
    val createdAt: Instant,
    val updatedAt: Instant,
)

data class PersonEdge(
    val node: PersonRecord,
    val cursor: String,
)

data class PersonPage(
    val edges: List<PersonEdge>,
    val hasNextPage: Boolean,
    val endCursor: String?,
    val totalCount: Long,
)

data class DeletePersonOutcome(
    val id: UUID,
    val archived: Boolean,
    val deleted: Boolean,
)

data class MovieRecord(
    val id: UUID,
    val title: String,
    val titleNormalized: String,
    val synopsis: String,
    val releaseYear: Int,
    val runtimeMinutes: Int,
    val genres: List<String>,
    val rating: Double?,
    val artwork: ArtworkRecord?,
    val version: Int,
    val createdBy: String,
    val updatedBy: String,
    val createdAt: Instant,
    val updatedAt: Instant,
)

data class MovieCreditRecord(
    val id: UUID,
    val movieId: UUID,
    val personId: UUID,
    val role: CreditRole,
    val characterName: String,
    val billingOrder: Int,
    val person: PersonRecord,
)

data class FilmographyEntryRecord(
    val movieId: UUID,
    val movieTitle: String,
    val releaseYear: Int,
    val artworkThumbnailKey: String?,
    val role: CreditRole,
    val characterName: String,
)

data class CreditDraft(
    val personId: UUID,
    val role: CreditRole,
    val characterName: String,
    val billingOrder: Int,
)

data class MovieEdge(
    val node: MovieRecord,
    val cursor: String,
)

data class MoviePage(
    val edges: List<MovieEdge>,
    val hasNextPage: Boolean,
    val endCursor: String?,
    val totalCount: Long,
)

data class CatalogSearchResult(
    val movies: List<MovieRecord>,
    val people: List<PersonRecord>,
)

data class ArtworkUploadJobRecord(
    val id: UUID,
    val movieId: UUID,
    val stagingKey: String,
    val contentType: String,
    val status: ArtworkJobStatus,
    val errorMessage: String?,
    val artwork: ArtworkRecord?,
    val createdBy: String,
    val createdAt: Instant,
    val updatedAt: Instant,
)

data class PresignedUploadResult(
    val jobId: UUID,
    val uploadUrl: String,
    val storageKey: String,
    val contentType: String,
    val sizeBytes: Long,
    val expiresInSeconds: Int,
)

class ValidationException(
    message: String,
) : RuntimeException(message)

class ResourceNotFoundException(
    message: String,
) : RuntimeException(message)

class VersionConflictException(
    message: String,
) : RuntimeException(message)

class ConflictException(
    message: String,
) : RuntimeException(message)

class PersonReferencedException(
    val referencedMovieTitles: List<String>,
) : RuntimeException(
        "Person is credited in ${referencedMovieTitles.size} film(s): " +
            "${referencedMovieTitles.joinToString(", ")}. " +
            "Pass forceDetach=true to unlink credits and archive.",
    )
