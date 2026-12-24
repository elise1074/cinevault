package com.cinevault.catalog.grpc

import com.cinevault.catalog.domain.ArtworkJobStatus
import com.cinevault.catalog.domain.ArtworkRecord
import com.cinevault.catalog.domain.ArtworkUploadJobRecord
import com.cinevault.catalog.domain.ConflictException
import com.cinevault.catalog.domain.CreditDraft
import com.cinevault.catalog.domain.CreditRole
import com.cinevault.catalog.domain.MovieCreditRecord
import com.cinevault.catalog.domain.MovieRecord
import com.cinevault.catalog.domain.MovieSortField
import com.cinevault.catalog.domain.PersonDiscipline
import com.cinevault.catalog.domain.PersonRecord
import com.cinevault.catalog.domain.PersonReferencedException
import com.cinevault.catalog.domain.PersonSortField
import com.cinevault.catalog.domain.ResourceNotFoundException
import com.cinevault.catalog.domain.SortDirection
import com.cinevault.catalog.domain.ValidationException
import com.cinevault.catalog.domain.VersionConflictException
import com.cinevault.catalog.service.CatalogDomainService
import com.cinevault.proto.catalog.v1.AddMovieCreditRequest
import com.cinevault.proto.catalog.v1.ArtworkJobStatusProto
import com.cinevault.proto.catalog.v1.ArtworkProto
import com.cinevault.proto.catalog.v1.ArtworkUploadJobProto
import com.cinevault.proto.catalog.v1.BatchGetCreditsByMovieIdsRequest
import com.cinevault.proto.catalog.v1.BatchGetCreditsByMovieIdsResponse
import com.cinevault.proto.catalog.v1.BatchGetFilmographyByPersonIdsRequest
import com.cinevault.proto.catalog.v1.BatchGetFilmographyByPersonIdsResponse
import com.cinevault.proto.catalog.v1.BatchGetWatchlistStatusRequest
import com.cinevault.proto.catalog.v1.BatchGetWatchlistStatusResponse
import com.cinevault.proto.catalog.v1.CatalogServiceGrpcKt
import com.cinevault.proto.catalog.v1.ConfirmArtworkUploadRequest
import com.cinevault.proto.catalog.v1.CreateArtworkUploadUrlRequest
import com.cinevault.proto.catalog.v1.CreateArtworkUploadUrlResponse
import com.cinevault.proto.catalog.v1.CreateMovieRequest
import com.cinevault.proto.catalog.v1.CreatePersonRequest
import com.cinevault.proto.catalog.v1.CreditRoleProto
import com.cinevault.proto.catalog.v1.DeleteMovieRequest
import com.cinevault.proto.catalog.v1.DeleteMovieResponse
import com.cinevault.proto.catalog.v1.DeletePersonRequest
import com.cinevault.proto.catalog.v1.DeletePersonResponse
import com.cinevault.proto.catalog.v1.FailArtworkUploadJobRequest
import com.cinevault.proto.catalog.v1.FilmographyEntryProto
import com.cinevault.proto.catalog.v1.FinalizeProcessedArtworkRequest
import com.cinevault.proto.catalog.v1.GetArtworkUploadJobRequest
import com.cinevault.proto.catalog.v1.GetMovieRequest
import com.cinevault.proto.catalog.v1.GetPersonRequest
import com.cinevault.proto.catalog.v1.ListMoviesRequest
import com.cinevault.proto.catalog.v1.ListMoviesResponse
import com.cinevault.proto.catalog.v1.ListPeopleRequest
import com.cinevault.proto.catalog.v1.ListPeopleResponse
import com.cinevault.proto.catalog.v1.ListWatchlistRequest
import com.cinevault.proto.catalog.v1.ListWatchlistResponse
import com.cinevault.proto.catalog.v1.MovieCreditProto
import com.cinevault.proto.catalog.v1.MovieCreditsGroupProto
import com.cinevault.proto.catalog.v1.MovieEdgeProto
import com.cinevault.proto.catalog.v1.MovieProto
import com.cinevault.proto.catalog.v1.MovieSortFieldProto
import com.cinevault.proto.catalog.v1.PersonDisciplineProto
import com.cinevault.proto.catalog.v1.PersonEdgeProto
import com.cinevault.proto.catalog.v1.PersonFilmographyGroupProto
import com.cinevault.proto.catalog.v1.PersonProto
import com.cinevault.proto.catalog.v1.PersonSortFieldProto
import com.cinevault.proto.catalog.v1.RemoveMovieCreditRequest
import com.cinevault.proto.catalog.v1.RemoveMovieCreditResponse
import com.cinevault.proto.catalog.v1.SearchCatalogRequest
import com.cinevault.proto.catalog.v1.SearchCatalogResponse
import com.cinevault.proto.catalog.v1.SortDirectionProto
import com.cinevault.proto.catalog.v1.UpdateMovieRequest
import com.cinevault.proto.catalog.v1.UpdatePersonRequest
import com.cinevault.proto.catalog.v1.WatchlistMutationRequest
import com.cinevault.proto.catalog.v1.WatchlistMutationResponse
import io.grpc.Metadata
import io.grpc.Status
import io.grpc.StatusException
import org.springframework.grpc.server.service.GrpcService
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.UUID

@GrpcService
class CatalogGrpcService(
    private val domainService: CatalogDomainService,
) : CatalogServiceGrpcKt.CatalogServiceCoroutineImplBase() {
    override suspend fun listMovies(request: ListMoviesRequest): ListMoviesResponse =
        handleErrors {
            val page =
                domainService.listMovies(
                    first = if (request.first > 0) request.first else 20,
                    after = request.after.takeIf { it.isNotBlank() },
                    genre = request.genre.takeIf { it.isNotBlank() },
                    minYear = if (request.hasMinYear()) request.minYear else null,
                    maxYear = if (request.hasMaxYear()) request.maxYear else null,
                    sortField = request.sortBy.toDomain(),
                    direction = request.direction.toMovieDirection(),
                )
            ListMoviesResponse
                .newBuilder()
                .addAllEdges(
                    page.edges.map { edge ->
                        MovieEdgeProto
                            .newBuilder()
                            .setNode(edge.node.toProto())
                            .setCursor(edge.cursor)
                            .build()
                    },
                ).setHasNextPage(page.hasNextPage)
                .setEndCursor(page.endCursor ?: "")
                .setTotalCount(page.totalCount)
                .build()
        }

    override suspend fun getMovie(request: GetMovieRequest): MovieProto =
        handleErrors {
            domainService.getMovie(parseUuid(request.id, "id")).toProto()
        }

    override suspend fun createMovie(request: CreateMovieRequest): MovieProto =
        handleErrors {
            val credits =
                request.creditsList.map { c ->
                    CreditDraft(
                        personId = parseUuid(c.personId, "personId"),
                        role = c.role.toDomain(),
                        characterName = c.characterName,
                        billingOrder = c.billingOrder,
                    )
                }
            domainService
                .createMovie(
                    title = request.title,
                    synopsis = request.synopsis,
                    releaseYear = request.releaseYear,
                    runtimeMinutes = request.runtimeMinutes,
                    genres = request.genresList,
                    rating = if (request.hasRating()) request.rating else null,
                    credits = credits,
                    actor = request.actor,
                ).toProto()
        }

    override suspend fun updateMovie(request: UpdateMovieRequest): MovieProto =
        handleErrors {
            domainService
                .updateMovie(
                    id = parseUuid(request.id, "id"),
                    title = request.title,
                    synopsis = request.synopsis,
                    releaseYear = request.releaseYear,
                    runtimeMinutes = request.runtimeMinutes,
                    genres = request.genresList,
                    rating = if (request.hasRating()) request.rating else null,
                    expectedVersion = request.expectedVersion,
                    actor = request.actor,
                ).toProto()
        }

    override suspend fun deleteMovie(request: DeleteMovieRequest): DeleteMovieResponse =
        handleErrors {
            val id = parseUuid(request.id, "id")
            val deleted = domainService.deleteMovie(id, request.expectedVersion)
            DeleteMovieResponse
                .newBuilder()
                .setId(id.toString())
                .setDeleted(deleted)
                .build()
        }

    override suspend fun addMovieCredit(request: AddMovieCreditRequest): MovieCreditProto =
        handleErrors {
            val movieId = parseUuid(request.movieId, "movieId")
            val c = request.credit
            domainService
                .addCredit(
                    movieId = movieId,
                    draft =
                        CreditDraft(
                            personId = parseUuid(c.personId, "personId"),
                            role = c.role.toDomain(),
                            characterName = c.characterName,
                            billingOrder = c.billingOrder,
                        ),
                ).toProto()
        }

    override suspend fun removeMovieCredit(request: RemoveMovieCreditRequest): RemoveMovieCreditResponse =
        handleErrors {
            val removed =
                domainService.removeCredit(
                    movieId = parseUuid(request.movieId, "movieId"),
                    creditId = parseUuid(request.creditId, "creditId"),
                )
            RemoveMovieCreditResponse.newBuilder().setRemoved(removed).build()
        }

    override suspend fun batchGetCreditsByMovieIds(
        request: BatchGetCreditsByMovieIdsRequest,
    ): BatchGetCreditsByMovieIdsResponse =
        handleErrors {
            val ids = request.movieIdsList.map { parseUuid(it, "movieIds") }
            val grouped = domainService.batchGetCreditsByMovieIds(ids)
            BatchGetCreditsByMovieIdsResponse
                .newBuilder()
                .addAllGroups(
                    grouped.map { (movieId, credits) ->
                        MovieCreditsGroupProto
                            .newBuilder()
                            .setMovieId(movieId.toString())
                            .addAllCredits(credits.map { it.toProto() })
                            .build()
                    },
                ).build()
        }

    override suspend fun batchGetFilmographyByPersonIds(
        request: BatchGetFilmographyByPersonIdsRequest,
    ): BatchGetFilmographyByPersonIdsResponse =
        handleErrors {
            val ids = request.personIdsList.map { parseUuid(it, "personIds") }
            val grouped = domainService.batchGetFilmographyByPersonIds(ids)
            BatchGetFilmographyByPersonIdsResponse
                .newBuilder()
                .addAllGroups(
                    grouped.map { (personId, entries) ->
                        PersonFilmographyGroupProto
                            .newBuilder()
                            .setPersonId(personId.toString())
                            .addAllEntries(
                                entries.map { e ->
                                    FilmographyEntryProto
                                        .newBuilder()
                                        .setMovieId(e.movieId.toString())
                                        .setMovieTitle(e.movieTitle)
                                        .setReleaseYear(e.releaseYear)
                                        .setArtworkThumbnailUrl(
                                            e.artworkThumbnailKey?.let { domainService.toPublicUrl(it) } ?: "",
                                        ).setRole(e.role.toProto())
                                        .setCharacterName(e.characterName)
                                        .build()
                                },
                            ).build()
                    },
                ).build()
        }

    override suspend fun listPeople(request: ListPeopleRequest): ListPeopleResponse =
        handleErrors {
            val page =
                domainService.listPeople(
                    first = if (request.first > 0) request.first else 20,
                    after = request.after.takeIf { it.isNotBlank() },
                    discipline = request.discipline.toDomainOrNull(),
                    includeArchived = request.includeArchived,
                    sortField = request.sortBy.toDomain(),
                    direction = request.direction.toPersonDirection(),
                )
            ListPeopleResponse
                .newBuilder()
                .addAllEdges(
                    page.edges.map { edge ->
                        PersonEdgeProto
                            .newBuilder()
                            .setNode(edge.node.toProto())
                            .setCursor(edge.cursor)
                            .build()
                    },
                ).setHasNextPage(page.hasNextPage)
                .setEndCursor(page.endCursor ?: "")
                .setTotalCount(page.totalCount)
                .build()
        }

    override suspend fun getPerson(request: GetPersonRequest): PersonProto =
        handleErrors {
            domainService.getPerson(parseUuid(request.id, "id")).toProto()
        }

    override suspend fun createPerson(request: CreatePersonRequest): PersonProto =
        handleErrors {
            domainService
                .createPerson(
                    name = request.name,
                    biography = request.biography,
                    birthYear = if (request.hasBirthYear()) request.birthYear else null,
                    disciplines = request.disciplinesList.mapNotNull { it.toDomainOrNull() },
                    actor = request.actor,
                ).toProto()
        }

    override suspend fun updatePerson(request: UpdatePersonRequest): PersonProto =
        handleErrors {
            domainService
                .updatePerson(
                    id = parseUuid(request.id, "id"),
                    name = request.name,
                    biography = request.biography,
                    birthYear = if (request.hasBirthYear()) request.birthYear else null,
                    disciplines = request.disciplinesList.mapNotNull { it.toDomainOrNull() },
                    expectedVersion = request.expectedVersion,
                    actor = request.actor,
                ).toProto()
        }

    override suspend fun deletePerson(request: DeletePersonRequest): DeletePersonResponse =
        handleErrors {
            val id = parseUuid(request.id, "id")
            val outcome =
                domainService.deletePerson(
                    id = id,
                    expectedVersion = request.expectedVersion,
                    forceDetach = request.forceDetach,
                    actor = request.actor,
                )
            DeletePersonResponse
                .newBuilder()
                .setId(outcome.id.toString())
                .setArchived(outcome.archived)
                .setDeleted(outcome.deleted)
                .build()
        }

    override suspend fun searchCatalog(request: SearchCatalogRequest): SearchCatalogResponse =
        handleErrors {
            val limit = if (request.limit > 0) request.limit else 12
            val result = domainService.searchCatalog(request.query, limit)
            SearchCatalogResponse
                .newBuilder()
                .addAllMovies(result.movies.map { it.toProto() })
                .addAllPeople(result.people.map { it.toProto() })
                .build()
        }

    override suspend fun createArtworkUploadUrl(
        request: CreateArtworkUploadUrlRequest,
    ): CreateArtworkUploadUrlResponse =
        handleErrors {
            val result =
                domainService.createArtworkUploadUrl(
                    movieId = parseUuid(request.movieId, "movieId"),
                    contentType = request.contentType,
                    sizeBytes = request.sizeBytes,
                    actor = request.actor,
                )
            CreateArtworkUploadUrlResponse
                .newBuilder()
                .setJobId(result.jobId.toString())
                .setUploadUrl(result.uploadUrl)
                .setStorageKey(result.storageKey)
                .setContentType(result.contentType)
                .setSizeBytes(result.sizeBytes)
                .setExpiresInSeconds(result.expiresInSeconds)
                .build()
        }

    override suspend fun confirmArtworkUpload(request: ConfirmArtworkUploadRequest): ArtworkUploadJobProto =
        handleErrors {
            domainService.confirmArtworkUpload(parseUuid(request.jobId, "jobId")).toProto()
        }

    override suspend fun getArtworkUploadJob(request: GetArtworkUploadJobRequest): ArtworkUploadJobProto =
        handleErrors {
            domainService.getArtworkUploadJob(parseUuid(request.jobId, "jobId")).toProto()
        }

    override suspend fun finalizeProcessedArtwork(request: FinalizeProcessedArtworkRequest): ArtworkUploadJobProto =
        handleErrors {
            domainService
                .finalizeProcessedArtwork(
                    jobId = parseUuid(request.jobId, "jobId"),
                    movieId = parseUuid(request.movieId, "movieId"),
                    storageKey = request.storageKey,
                    thumbnailKey = request.thumbnailKey,
                    contentType = request.contentType,
                    width = request.width,
                    height = request.height,
                    sizeBytes = request.sizeBytes,
                    sha256 = request.sha256,
                ).toProto()
        }

    override suspend fun failArtworkUploadJob(request: FailArtworkUploadJobRequest): ArtworkUploadJobProto =
        handleErrors {
            domainService
                .failArtworkUploadJob(parseUuid(request.jobId, "jobId"), request.errorMessage)
                .toProto()
        }

    override suspend fun listWatchlist(request: ListWatchlistRequest): ListWatchlistResponse =
        handleErrors {
            val movies = domainService.listWatchlist(request.userId, if (request.first > 0) request.first else 50)
            ListWatchlistResponse.newBuilder().addAllMovies(movies.map { it.toProto() }).build()
        }

    override suspend fun batchGetWatchlistStatus(
        request: BatchGetWatchlistStatusRequest,
    ): BatchGetWatchlistStatusResponse =
        handleErrors {
            val ids = request.movieIdsList.map { parseUuid(it, "movieIds") }
            val watchlisted = domainService.batchGetWatchlistStatus(request.userId, ids)
            BatchGetWatchlistStatusResponse
                .newBuilder()
                .addAllWatchlistedMovieIds(watchlisted.map { it.toString() })
                .build()
        }

    override suspend fun addToWatchlist(request: WatchlistMutationRequest): WatchlistMutationResponse =
        handleErrors {
            val movieId = parseUuid(request.movieId, "movieId")
            val status = domainService.addToWatchlist(request.userId, movieId)
            WatchlistMutationResponse
                .newBuilder()
                .setMovieId(movieId.toString())
                .setInWatchlist(status)
                .build()
        }

    override suspend fun removeFromWatchlist(request: WatchlistMutationRequest): WatchlistMutationResponse =
        handleErrors {
            val movieId = parseUuid(request.movieId, "movieId")
            val status = domainService.removeFromWatchlist(request.userId, movieId)
            WatchlistMutationResponse
                .newBuilder()
                .setMovieId(movieId.toString())
                .setInWatchlist(status)
                .build()
        }

    private fun parseUuid(
        value: String,
        field: String,
    ): UUID =
        runCatching { UUID.fromString(value.trim()) }
            .getOrElse { throw ValidationException("Invalid UUID for $field: $value") }

    private inline fun <T> handleErrors(block: () -> T): T =
        try {
            block()
        } catch (ex: ValidationException) {
            throw StatusException(Status.INVALID_ARGUMENT.withDescription(ex.message))
        } catch (ex: ResourceNotFoundException) {
            throw StatusException(Status.NOT_FOUND.withDescription(ex.message))
        } catch (ex: VersionConflictException) {
            throw StatusException(Status.ABORTED.withDescription(ex.message))
        } catch (ex: ConflictException) {
            throw StatusException(Status.ALREADY_EXISTS.withDescription(ex.message))
        } catch (ex: PersonReferencedException) {
            val trailers = Metadata()
            trailers.put(ERROR_CODE_KEY, "PERSON_REFERENCED")
            val encodedTitles =
                Base64
                    .getUrlEncoder()
                    .withoutPadding()
                    .encodeToString(
                        ex.referencedMovieTitles
                            .joinToString(TITLE_DELIMITER)
                            .toByteArray(StandardCharsets.UTF_8),
                    )
            trailers.put(REFERENCED_MOVIES_KEY, encodedTitles)
            throw StatusException(Status.FAILED_PRECONDITION.withDescription(ex.message), trailers)
        }

    private fun MovieRecord.toProto(): MovieProto =
        MovieProto
            .newBuilder()
            .setId(id.toString())
            .setTitle(title)
            .setSynopsis(synopsis)
            .setReleaseYear(releaseYear)
            .setRuntimeMinutes(runtimeMinutes)
            .addAllGenres(genres)
            .apply {
                this@toProto.rating?.let { setRating(it) }
                this@toProto.artwork?.let { setArtwork(it.toProto()) }
            }.setVersion(version)
            .setCreatedBy(createdBy)
            .setUpdatedBy(updatedBy)
            .setCreatedAt(createdAt.toString())
            .setUpdatedAt(updatedAt.toString())
            .build()

    private fun PersonRecord.toProto(): PersonProto =
        PersonProto
            .newBuilder()
            .setId(id.toString())
            .setName(name)
            .setBiography(biography)
            .apply {
                this@toProto.birthYear?.let { setBirthYear(it) }
            }.addAllDisciplines(disciplines.map { it.toProto() })
            .setArchived(archived)
            .setVersion(version)
            .setCreatedBy(createdBy)
            .setUpdatedBy(updatedBy)
            .setCreatedAt(createdAt.toString())
            .setUpdatedAt(updatedAt.toString())
            .build()

    private fun ArtworkRecord.toProto(): ArtworkProto =
        ArtworkProto
            .newBuilder()
            .setId(id.toString())
            .setOriginalUrl(domainService.toPublicUrl(storageKey))
            .setThumbnailUrl(domainService.toPublicUrl(thumbnailKey))
            .setContentType(contentType)
            .setWidth(width)
            .setHeight(height)
            .setSizeBytes(sizeBytes)
            .setSha256(sha256)
            .setCreatedAt(createdAt.toString())
            .build()

    private fun ArtworkUploadJobRecord.toProto(): ArtworkUploadJobProto =
        ArtworkUploadJobProto
            .newBuilder()
            .setId(id.toString())
            .setMovieId(movieId.toString())
            .setStatus(status.toProto())
            .setErrorMessage(errorMessage ?: "")
            .apply { this@toProto.artwork?.let { setArtwork(it.toProto()) } }
            .setCreatedAt(createdAt.toString())
            .setUpdatedAt(updatedAt.toString())
            .build()

    private fun MovieCreditRecord.toProto(): MovieCreditProto =
        MovieCreditProto
            .newBuilder()
            .setId(id.toString())
            .setMovieId(movieId.toString())
            .setPersonId(personId.toString())
            .setRole(role.toProto())
            .setCharacterName(characterName)
            .setBillingOrder(billingOrder)
            .setPerson(person.toProto())
            .build()

    private fun CreditRole.toProto(): CreditRoleProto =
        when (this) {
            CreditRole.ACTOR -> CreditRoleProto.CREDIT_ROLE_ACTOR
            CreditRole.DIRECTOR -> CreditRoleProto.CREDIT_ROLE_DIRECTOR
            CreditRole.WRITER -> CreditRoleProto.CREDIT_ROLE_WRITER
            CreditRole.PRODUCER -> CreditRoleProto.CREDIT_ROLE_PRODUCER
            CreditRole.CINEMATOGRAPHER -> CreditRoleProto.CREDIT_ROLE_CINEMATOGRAPHER
        }

    private fun CreditRoleProto.toDomain(): CreditRole =
        when (this) {
            CreditRoleProto.CREDIT_ROLE_ACTOR -> CreditRole.ACTOR
            CreditRoleProto.CREDIT_ROLE_DIRECTOR -> CreditRole.DIRECTOR
            CreditRoleProto.CREDIT_ROLE_WRITER -> CreditRole.WRITER
            CreditRoleProto.CREDIT_ROLE_PRODUCER -> CreditRole.PRODUCER
            CreditRoleProto.CREDIT_ROLE_CINEMATOGRAPHER -> CreditRole.CINEMATOGRAPHER
            CreditRoleProto.CREDIT_ROLE_UNSPECIFIED,
            CreditRoleProto.UNRECOGNIZED,
            -> throw ValidationException("Credit role is required")
        }

    private fun MovieSortFieldProto.toDomain(): MovieSortField =
        when (this) {
            MovieSortFieldProto.MOVIE_SORT_FIELD_RELEASE_YEAR -> MovieSortField.RELEASE_YEAR
            MovieSortFieldProto.MOVIE_SORT_FIELD_TITLE -> MovieSortField.TITLE
            MovieSortFieldProto.MOVIE_SORT_FIELD_RATING -> MovieSortField.RATING
            MovieSortFieldProto.MOVIE_SORT_FIELD_UPDATED_AT,
            MovieSortFieldProto.MOVIE_SORT_FIELD_UNSPECIFIED,
            MovieSortFieldProto.UNRECOGNIZED,
            -> MovieSortField.UPDATED_AT
        }

    private fun SortDirectionProto.toMovieDirection(): SortDirection =
        when (this) {
            SortDirectionProto.SORT_DIRECTION_ASC -> SortDirection.ASC
            SortDirectionProto.SORT_DIRECTION_DESC,
            SortDirectionProto.SORT_DIRECTION_UNSPECIFIED,
            SortDirectionProto.UNRECOGNIZED,
            -> SortDirection.DESC
        }

    private fun SortDirectionProto.toPersonDirection(): SortDirection =
        when (this) {
            SortDirectionProto.SORT_DIRECTION_DESC -> SortDirection.DESC
            SortDirectionProto.SORT_DIRECTION_ASC,
            SortDirectionProto.SORT_DIRECTION_UNSPECIFIED,
            SortDirectionProto.UNRECOGNIZED,
            -> SortDirection.ASC
        }

    private fun PersonDiscipline.toProto(): PersonDisciplineProto =
        when (this) {
            PersonDiscipline.CAST -> PersonDisciplineProto.PERSON_DISCIPLINE_CAST
            PersonDiscipline.CREATOR -> PersonDisciplineProto.PERSON_DISCIPLINE_CREATOR
        }

    private fun PersonDisciplineProto.toDomainOrNull(): PersonDiscipline? =
        when (this) {
            PersonDisciplineProto.PERSON_DISCIPLINE_CAST -> PersonDiscipline.CAST
            PersonDisciplineProto.PERSON_DISCIPLINE_CREATOR -> PersonDiscipline.CREATOR
            PersonDisciplineProto.PERSON_DISCIPLINE_UNSPECIFIED,
            PersonDisciplineProto.UNRECOGNIZED,
            -> null
        }

    private fun PersonSortFieldProto.toDomain(): PersonSortField =
        when (this) {
            PersonSortFieldProto.PERSON_SORT_FIELD_UPDATED_AT -> PersonSortField.UPDATED_AT
            PersonSortFieldProto.PERSON_SORT_FIELD_NAME,
            PersonSortFieldProto.PERSON_SORT_FIELD_UNSPECIFIED,
            PersonSortFieldProto.UNRECOGNIZED,
            -> PersonSortField.NAME
        }

    private fun ArtworkJobStatus.toProto(): ArtworkJobStatusProto =
        when (this) {
            ArtworkJobStatus.PENDING_UPLOAD -> ArtworkJobStatusProto.ARTWORK_JOB_STATUS_PENDING_UPLOAD
            ArtworkJobStatus.QUEUED -> ArtworkJobStatusProto.ARTWORK_JOB_STATUS_QUEUED
            ArtworkJobStatus.PROCESSING -> ArtworkJobStatusProto.ARTWORK_JOB_STATUS_PROCESSING
            ArtworkJobStatus.COMPLETED -> ArtworkJobStatusProto.ARTWORK_JOB_STATUS_COMPLETED
            ArtworkJobStatus.FAILED -> ArtworkJobStatusProto.ARTWORK_JOB_STATUS_FAILED
        }

    companion object {
        val ERROR_CODE_KEY: Metadata.Key<String> =
            Metadata.Key.of("x-error-code", Metadata.ASCII_STRING_MARSHALLER)
        val REFERENCED_MOVIES_KEY: Metadata.Key<String> =
            Metadata.Key.of("x-referenced-movies-b64", Metadata.ASCII_STRING_MARSHALLER)
        const val TITLE_DELIMITER = "\u001F"
    }
}
