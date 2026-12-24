package com.cinevault.gateway.client

import com.cinevault.gateway.domain.ArchivePersonPayloadDto
import com.cinevault.gateway.domain.ArtworkDto
import com.cinevault.gateway.domain.ArtworkUploadJobDto
import com.cinevault.gateway.domain.ArtworkUploadJobStatus
import com.cinevault.gateway.domain.ArtworkUploadUrlPayloadDto
import com.cinevault.gateway.domain.CreateArtworkUploadUrlInput
import com.cinevault.gateway.domain.CreateMovieInput
import com.cinevault.gateway.domain.CreatePersonInput
import com.cinevault.gateway.domain.CreditInput
import com.cinevault.gateway.domain.CreditRole
import com.cinevault.gateway.domain.DeleteMoviePayloadDto
import com.cinevault.gateway.domain.FilmographyEntryDto
import com.cinevault.gateway.domain.GatewayException
import com.cinevault.gateway.domain.MovieConnectionDto
import com.cinevault.gateway.domain.MovieCreditDto
import com.cinevault.gateway.domain.MovieDto
import com.cinevault.gateway.domain.MovieEdgeDto
import com.cinevault.gateway.domain.MovieSortField
import com.cinevault.gateway.domain.PageInfoDto
import com.cinevault.gateway.domain.PersonConnectionDto
import com.cinevault.gateway.domain.PersonDiscipline
import com.cinevault.gateway.domain.PersonDto
import com.cinevault.gateway.domain.PersonEdgeDto
import com.cinevault.gateway.domain.PersonSortField
import com.cinevault.gateway.domain.SortDirection
import com.cinevault.gateway.domain.UnifiedSearchResultDto
import com.cinevault.gateway.domain.UpdateMovieInput
import com.cinevault.gateway.domain.UpdatePersonInput
import com.cinevault.gateway.domain.WatchlistPayloadDto
import com.cinevault.gateway.telemetry.RequestTelemetryHolder
import com.cinevault.proto.catalog.v1.AddMovieCreditRequest
import com.cinevault.proto.catalog.v1.ArtworkJobStatusProto
import com.cinevault.proto.catalog.v1.ArtworkProto
import com.cinevault.proto.catalog.v1.ArtworkUploadJobProto
import com.cinevault.proto.catalog.v1.BatchGetCreditsByMovieIdsRequest
import com.cinevault.proto.catalog.v1.BatchGetFilmographyByPersonIdsRequest
import com.cinevault.proto.catalog.v1.BatchGetWatchlistStatusRequest
import com.cinevault.proto.catalog.v1.CatalogServiceGrpcKt
import com.cinevault.proto.catalog.v1.ConfirmArtworkUploadRequest
import com.cinevault.proto.catalog.v1.CreateArtworkUploadUrlRequest
import com.cinevault.proto.catalog.v1.CreateMovieRequest
import com.cinevault.proto.catalog.v1.CreatePersonRequest
import com.cinevault.proto.catalog.v1.CreditInputProto
import com.cinevault.proto.catalog.v1.CreditRoleProto
import com.cinevault.proto.catalog.v1.DeleteMovieRequest
import com.cinevault.proto.catalog.v1.DeletePersonRequest
import com.cinevault.proto.catalog.v1.GetArtworkUploadJobRequest
import com.cinevault.proto.catalog.v1.GetMovieRequest
import com.cinevault.proto.catalog.v1.GetPersonRequest
import com.cinevault.proto.catalog.v1.ListMoviesRequest
import com.cinevault.proto.catalog.v1.ListPeopleRequest
import com.cinevault.proto.catalog.v1.ListWatchlistRequest
import com.cinevault.proto.catalog.v1.MovieCreditProto
import com.cinevault.proto.catalog.v1.MovieProto
import com.cinevault.proto.catalog.v1.MovieSortFieldProto
import com.cinevault.proto.catalog.v1.PersonDisciplineProto
import com.cinevault.proto.catalog.v1.PersonProto
import com.cinevault.proto.catalog.v1.PersonSortFieldProto
import com.cinevault.proto.catalog.v1.RemoveMovieCreditRequest
import com.cinevault.proto.catalog.v1.SearchCatalogRequest
import com.cinevault.proto.catalog.v1.SortDirectionProto
import com.cinevault.proto.catalog.v1.UpdateMovieRequest
import com.cinevault.proto.catalog.v1.UpdatePersonRequest
import com.cinevault.proto.catalog.v1.WatchlistMutationRequest
import io.grpc.Metadata
import io.grpc.Status
import io.grpc.StatusException
import io.grpc.stub.MetadataUtils
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.grpc.client.GrpcChannelFactory
import org.springframework.stereotype.Component
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.TimeUnit

interface CatalogClientPort {
    suspend fun listMovies(
        first: Int,
        after: String?,
        genre: String?,
        minYear: Int?,
        maxYear: Int?,
        sortBy: MovieSortField,
        direction: SortDirection,
    ): MovieConnectionDto

    suspend fun getMovie(id: String): MovieDto?

    suspend fun createMovie(
        input: CreateMovieInput,
        actor: String,
    ): MovieDto

    suspend fun updateMovie(
        id: String,
        input: UpdateMovieInput,
        actor: String,
    ): MovieDto

    suspend fun deleteMovie(
        id: String,
        expectedVersion: Int,
        actor: String,
    ): DeleteMoviePayloadDto

    suspend fun addMovieCredit(
        movieId: String,
        input: CreditInput,
        actor: String,
    ): MovieCreditDto

    suspend fun removeMovieCredit(
        movieId: String,
        creditId: String,
        actor: String,
    ): Boolean

    suspend fun batchGetCreditsByMovieIds(movieIds: List<String>): Map<String, List<MovieCreditDto>>

    suspend fun batchGetFilmographyByPersonIds(personIds: List<String>): Map<String, List<FilmographyEntryDto>>

    suspend fun listPeople(
        first: Int,
        after: String?,
        discipline: PersonDiscipline?,
        includeArchived: Boolean,
        sortBy: PersonSortField,
        direction: SortDirection,
    ): PersonConnectionDto

    suspend fun getPerson(id: String): PersonDto?

    suspend fun createPerson(
        input: CreatePersonInput,
        actor: String,
    ): PersonDto

    suspend fun updatePerson(
        id: String,
        input: UpdatePersonInput,
        actor: String,
    ): PersonDto

    suspend fun deletePerson(
        id: String,
        expectedVersion: Int,
        forceDetach: Boolean,
        actor: String,
    ): ArchivePersonPayloadDto

    suspend fun searchCatalog(
        query: String,
        limit: Int,
    ): UnifiedSearchResultDto

    suspend fun createArtworkUploadUrl(
        input: CreateArtworkUploadUrlInput,
        actor: String,
    ): ArtworkUploadUrlPayloadDto

    suspend fun confirmArtworkUpload(
        jobId: String,
        actor: String,
    ): ArtworkUploadJobDto

    suspend fun getArtworkUploadJob(jobId: String): ArtworkUploadJobDto?

    suspend fun listWatchlist(
        userId: String,
        first: Int,
    ): List<MovieDto>

    suspend fun batchGetWatchlistStatus(
        userId: String,
        movieIds: List<String>,
    ): Set<String>

    suspend fun addToWatchlist(
        userId: String,
        movieId: String,
    ): WatchlistPayloadDto

    suspend fun removeFromWatchlist(
        userId: String,
        movieId: String,
    ): WatchlistPayloadDto
}

@Configuration
class GatewayGrpcClientsConfig {
    @Bean
    fun catalogGrpcStub(channels: GrpcChannelFactory): CatalogServiceGrpcKt.CatalogServiceCoroutineStub =
        CatalogServiceGrpcKt.CatalogServiceCoroutineStub(channels.createChannel("catalog-service"))
}

private val grpcClientLogger = LoggerFactory.getLogger("com.cinevault.gateway.client.GrpcClient")
private val REQUEST_ID_METADATA_KEY: Metadata.Key<String> =
    Metadata.Key.of("x-request-id", Metadata.ASCII_STRING_MARSHALLER)
private val ERROR_CODE_METADATA_KEY: Metadata.Key<String> =
    Metadata.Key.of("x-error-code", Metadata.ASCII_STRING_MARSHALLER)
private val REFERENCED_MOVIES_METADATA_KEY: Metadata.Key<String> =
    Metadata.Key.of("x-referenced-movies-b64", Metadata.ASCII_STRING_MARSHALLER)
private const val TITLE_DELIMITER = "\u001F"

private fun correlationMetadata(): Metadata {
    val metadata = Metadata()
    RequestTelemetryHolder.get()?.requestId?.takeIf { it.isNotBlank() }?.let { id ->
        metadata.put(REQUEST_ID_METADATA_KEY, id)
    }
    return metadata
}

internal fun mapGrpcException(ex: StatusException): GatewayException {
    val desc = ex.status.description ?: ex.status.code.name
    return when (ex.status.code) {
        Status.Code.INVALID_ARGUMENT -> GatewayException("VALIDATION_ERROR", desc)
        Status.Code.NOT_FOUND -> GatewayException("NOT_FOUND", desc)
        Status.Code.ALREADY_EXISTS -> GatewayException("CONFLICT", desc)
        Status.Code.ABORTED -> GatewayException("CONFLICT", desc)
        Status.Code.FAILED_PRECONDITION -> {
            val errorCode = ex.trailers?.get(ERROR_CODE_METADATA_KEY)
            if (errorCode == "PERSON_REFERENCED") {
                val encoded = ex.trailers?.get(REFERENCED_MOVIES_METADATA_KEY)
                val titles =
                    encoded
                        ?.takeIf { it.isNotBlank() }
                        ?.let { raw ->
                            runCatching {
                                String(Base64.getUrlDecoder().decode(raw), StandardCharsets.UTF_8)
                                    .split(TITLE_DELIMITER)
                                    .filter { it.isNotEmpty() }
                            }.getOrDefault(emptyList())
                        }.orEmpty()
                GatewayException(
                    code = "PERSON_REFERENCED",
                    message = desc,
                    extensions =
                        mapOf(
                            "referencedMovieCount" to titles.size,
                            "referencedMovieTitles" to titles,
                        ),
                )
            } else {
                GatewayException("PRECONDITION_FAILED", desc)
            }
        }
        Status.Code.UNAUTHENTICATED -> GatewayException("UNAUTHENTICATED", desc)
        Status.Code.PERMISSION_DENIED -> GatewayException("FORBIDDEN", desc)
        Status.Code.RESOURCE_EXHAUSTED -> GatewayException("RESOURCE_EXHAUSTED", desc)
        Status.Code.DEADLINE_EXCEEDED -> {
            grpcClientLogger.warn("gRPC deadline exceeded: {}", ex.status)
            GatewayException("TIMEOUT", "Downstream service timed out")
        }
        Status.Code.UNAVAILABLE -> {
            grpcClientLogger.warn("gRPC downstream unavailable: {}", ex.status, ex.cause)
            GatewayException("SERVICE_UNAVAILABLE", "Downstream service is temporarily unavailable")
        }
        else -> {
            grpcClientLogger.error("Unexpected gRPC error: {}", ex.status, ex)
            GatewayException("INTERNAL_ERROR", "An unexpected backend error occurred")
        }
    }
}

@Component
class GrpcCatalogClient(
    private val stub: CatalogServiceGrpcKt.CatalogServiceCoroutineStub,
    @Value("\${cinevault.graphql.grpc-deadline-ms:2500}")
    private val defaultDeadlineMs: Long,
) : CatalogClientPort {
    private fun timedStub(deadlineMs: Long = defaultDeadlineMs) =
        stub
            .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(correlationMetadata()))
            .withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS)

    private inline fun <T> call(block: () -> T): T {
        RequestTelemetryHolder.get()?.recordGrpcCall()
        return try {
            block()
        } catch (ex: StatusException) {
            throw mapGrpcException(ex)
        }
    }

    override suspend fun listMovies(
        first: Int,
        after: String?,
        genre: String?,
        minYear: Int?,
        maxYear: Int?,
        sortBy: MovieSortField,
        direction: SortDirection,
    ): MovieConnectionDto =
        call {
            val req =
                ListMoviesRequest
                    .newBuilder()
                    .setFirst(first)
                    .setAfter(after ?: "")
                    .setGenre(genre ?: "")
                    .apply {
                        minYear?.let { setMinYear(it) }
                        maxYear?.let { setMaxYear(it) }
                    }.setSortBy(sortBy.toProto())
                    .setDirection(direction.toProto())
                    .build()
            val res = timedStub().listMovies(req)
            MovieConnectionDto(
                edges = res.edgesList.map { MovieEdgeDto(it.node.toDto(), it.cursor) },
                pageInfo = PageInfoDto(res.hasNextPage, res.endCursor.takeIf { it.isNotBlank() }),
                totalCount = res.totalCount.toInt(),
            )
        }

    override suspend fun getMovie(id: String): MovieDto? {
        RequestTelemetryHolder.get()?.recordGrpcCall()
        return try {
            timedStub().getMovie(GetMovieRequest.newBuilder().setId(id).build()).toDto()
        } catch (ex: StatusException) {
            if (ex.status.code == Status.Code.NOT_FOUND) null else throw mapGrpcException(ex)
        }
    }

    override suspend fun createMovie(
        input: CreateMovieInput,
        actor: String,
    ): MovieDto =
        call {
            val req =
                CreateMovieRequest
                    .newBuilder()
                    .setTitle(input.title)
                    .setSynopsis(input.synopsis)
                    .setReleaseYear(input.releaseYear)
                    .setRuntimeMinutes(input.runtimeMinutes)
                    .addAllGenres(input.genres)
                    .apply {
                        input.rating?.let { setRating(it) }
                        input.credits?.forEach { c ->
                            addCredits(
                                CreditInputProto
                                    .newBuilder()
                                    .setPersonId(c.personId)
                                    .setRole(c.role.toProto())
                                    .setCharacterName(c.characterName ?: "")
                                    .setBillingOrder(c.billingOrder ?: 0)
                                    .build(),
                            )
                        }
                    }.setActor(actor)
                    .build()
            timedStub().createMovie(req).toDto()
        }

    override suspend fun updateMovie(
        id: String,
        input: UpdateMovieInput,
        actor: String,
    ): MovieDto =
        call {
            val req =
                UpdateMovieRequest
                    .newBuilder()
                    .setId(id)
                    .setTitle(input.title)
                    .setSynopsis(input.synopsis)
                    .setReleaseYear(input.releaseYear)
                    .setRuntimeMinutes(input.runtimeMinutes)
                    .addAllGenres(input.genres)
                    .apply { input.rating?.let { setRating(it) } }
                    .setExpectedVersion(input.expectedVersion)
                    .setActor(actor)
                    .build()
            timedStub().updateMovie(req).toDto()
        }

    override suspend fun deleteMovie(
        id: String,
        expectedVersion: Int,
        actor: String,
    ): DeleteMoviePayloadDto =
        call {
            val res =
                timedStub().deleteMovie(
                    DeleteMovieRequest
                        .newBuilder()
                        .setId(id)
                        .setExpectedVersion(expectedVersion)
                        .setActor(actor)
                        .build(),
                )
            DeleteMoviePayloadDto(res.id, res.deleted)
        }

    override suspend fun addMovieCredit(
        movieId: String,
        input: CreditInput,
        actor: String,
    ): MovieCreditDto =
        call {
            val req =
                AddMovieCreditRequest
                    .newBuilder()
                    .setMovieId(movieId)
                    .setCredit(
                        CreditInputProto
                            .newBuilder()
                            .setPersonId(input.personId)
                            .setRole(input.role.toProto())
                            .setCharacterName(input.characterName ?: "")
                            .setBillingOrder(input.billingOrder ?: 0)
                            .build(),
                    ).setActor(actor)
                    .build()
            timedStub().addMovieCredit(req).toDto()
        }

    override suspend fun removeMovieCredit(
        movieId: String,
        creditId: String,
        actor: String,
    ): Boolean =
        call {
            timedStub()
                .removeMovieCredit(
                    RemoveMovieCreditRequest
                        .newBuilder()
                        .setMovieId(movieId)
                        .setCreditId(creditId)
                        .setActor(actor)
                        .build(),
                ).removed
        }

    override suspend fun batchGetCreditsByMovieIds(movieIds: List<String>): Map<String, List<MovieCreditDto>> =
        call {
            val res =
                timedStub().batchGetCreditsByMovieIds(
                    BatchGetCreditsByMovieIdsRequest.newBuilder().addAllMovieIds(movieIds).build(),
                )
            res.groupsList.associate { group -> group.movieId to group.creditsList.map { it.toDto() } }
        }

    override suspend fun batchGetFilmographyByPersonIds(
        personIds: List<String>,
    ): Map<String, List<FilmographyEntryDto>> =
        call {
            val res =
                timedStub().batchGetFilmographyByPersonIds(
                    BatchGetFilmographyByPersonIdsRequest.newBuilder().addAllPersonIds(personIds).build(),
                )
            res.groupsList.associate { group ->
                group.personId to
                    group.entriesList.map { e ->
                        FilmographyEntryDto(
                            movieId = e.movieId,
                            movieTitle = e.movieTitle,
                            releaseYear = e.releaseYear,
                            artworkThumbnailUrl = e.artworkThumbnailUrl.takeIf { it.isNotBlank() },
                            role = e.role.toDto(),
                            characterName = e.characterName.takeIf { it.isNotBlank() },
                        )
                    }
            }
        }

    override suspend fun listPeople(
        first: Int,
        after: String?,
        discipline: PersonDiscipline?,
        includeArchived: Boolean,
        sortBy: PersonSortField,
        direction: SortDirection,
    ): PersonConnectionDto =
        call {
            val req =
                ListPeopleRequest
                    .newBuilder()
                    .setFirst(first)
                    .setAfter(after ?: "")
                    .setDiscipline(discipline?.toProto() ?: PersonDisciplineProto.PERSON_DISCIPLINE_UNSPECIFIED)
                    .setIncludeArchived(includeArchived)
                    .setSortBy(sortBy.toProto())
                    .setDirection(direction.toProto())
                    .build()
            val res = timedStub().listPeople(req)
            PersonConnectionDto(
                edges = res.edgesList.map { PersonEdgeDto(it.node.toDto(), it.cursor) },
                pageInfo = PageInfoDto(res.hasNextPage, res.endCursor.takeIf { it.isNotBlank() }),
                totalCount = res.totalCount.toInt(),
            )
        }

    override suspend fun getPerson(id: String): PersonDto? {
        RequestTelemetryHolder.get()?.recordGrpcCall()
        return try {
            timedStub().getPerson(GetPersonRequest.newBuilder().setId(id).build()).toDto()
        } catch (ex: StatusException) {
            if (ex.status.code == Status.Code.NOT_FOUND) null else throw mapGrpcException(ex)
        }
    }

    override suspend fun createPerson(
        input: CreatePersonInput,
        actor: String,
    ): PersonDto =
        call {
            val req =
                CreatePersonRequest
                    .newBuilder()
                    .setName(input.name)
                    .setBiography(input.biography)
                    .apply { input.birthYear?.let { setBirthYear(it) } }
                    .addAllDisciplines(input.disciplines.map { it.toProto() })
                    .setActor(actor)
                    .build()
            timedStub().createPerson(req).toDto()
        }

    override suspend fun updatePerson(
        id: String,
        input: UpdatePersonInput,
        actor: String,
    ): PersonDto =
        call {
            val req =
                UpdatePersonRequest
                    .newBuilder()
                    .setId(id)
                    .setName(input.name)
                    .setBiography(input.biography)
                    .apply { input.birthYear?.let { setBirthYear(it) } }
                    .addAllDisciplines(input.disciplines.map { it.toProto() })
                    .setExpectedVersion(input.expectedVersion)
                    .setActor(actor)
                    .build()
            timedStub().updatePerson(req).toDto()
        }

    override suspend fun deletePerson(
        id: String,
        expectedVersion: Int,
        forceDetach: Boolean,
        actor: String,
    ): ArchivePersonPayloadDto =
        call {
            val res =
                timedStub().deletePerson(
                    DeletePersonRequest
                        .newBuilder()
                        .setId(id)
                        .setExpectedVersion(expectedVersion)
                        .setForceDetach(forceDetach)
                        .setActor(actor)
                        .build(),
                )
            ArchivePersonPayloadDto(res.id, res.archived, res.deleted)
        }

    override suspend fun searchCatalog(
        query: String,
        limit: Int,
    ): UnifiedSearchResultDto =
        call {
            val res =
                timedStub().searchCatalog(
                    SearchCatalogRequest
                        .newBuilder()
                        .setQuery(query)
                        .setLimit(limit)
                        .build(),
                )
            UnifiedSearchResultDto(
                query = query,
                movies = res.moviesList.map { it.toDto() },
                people = res.peopleList.map { it.toDto() },
            )
        }

    override suspend fun createArtworkUploadUrl(
        input: CreateArtworkUploadUrlInput,
        actor: String,
    ): ArtworkUploadUrlPayloadDto =
        call {
            val res =
                timedStub().createArtworkUploadUrl(
                    CreateArtworkUploadUrlRequest
                        .newBuilder()
                        .setMovieId(input.movieId)
                        .setFileName(input.fileName)
                        .setContentType(input.contentType)
                        .setSizeBytes(input.sizeBytes.toLong())
                        .setActor(actor)
                        .build(),
                )
            ArtworkUploadUrlPayloadDto(
                jobId = res.jobId,
                uploadUrl = res.uploadUrl,
                storageKey = res.storageKey,
                contentType = res.contentType,
                sizeBytes = res.sizeBytes.toInt(),
                expiresInSeconds = res.expiresInSeconds,
            )
        }

    override suspend fun confirmArtworkUpload(
        jobId: String,
        actor: String,
    ): ArtworkUploadJobDto =
        call {
            timedStub()
                .confirmArtworkUpload(
                    ConfirmArtworkUploadRequest
                        .newBuilder()
                        .setJobId(jobId)
                        .setActor(actor)
                        .build(),
                ).toDto()
        }

    override suspend fun getArtworkUploadJob(jobId: String): ArtworkUploadJobDto? {
        RequestTelemetryHolder.get()?.recordGrpcCall()
        return try {
            timedStub().getArtworkUploadJob(GetArtworkUploadJobRequest.newBuilder().setJobId(jobId).build()).toDto()
        } catch (ex: StatusException) {
            if (ex.status.code == Status.Code.NOT_FOUND) null else throw mapGrpcException(ex)
        }
    }

    override suspend fun listWatchlist(
        userId: String,
        first: Int,
    ): List<MovieDto> =
        call {
            timedStub()
                .listWatchlist(
                    ListWatchlistRequest
                        .newBuilder()
                        .setUserId(userId)
                        .setFirst(first)
                        .build(),
                ).moviesList
                .map { it.toDto() }
        }

    override suspend fun batchGetWatchlistStatus(
        userId: String,
        movieIds: List<String>,
    ): Set<String> =
        call {
            timedStub()
                .batchGetWatchlistStatus(
                    BatchGetWatchlistStatusRequest
                        .newBuilder()
                        .setUserId(userId)
                        .addAllMovieIds(movieIds)
                        .build(),
                ).watchlistedMovieIdsList
                .toSet()
        }

    override suspend fun addToWatchlist(
        userId: String,
        movieId: String,
    ): WatchlistPayloadDto =
        call {
            val res =
                timedStub().addToWatchlist(
                    WatchlistMutationRequest
                        .newBuilder()
                        .setUserId(userId)
                        .setMovieId(movieId)
                        .build(),
                )
            WatchlistPayloadDto(res.movieId, res.inWatchlist)
        }

    override suspend fun removeFromWatchlist(
        userId: String,
        movieId: String,
    ): WatchlistPayloadDto =
        call {
            val res =
                timedStub().removeFromWatchlist(
                    WatchlistMutationRequest
                        .newBuilder()
                        .setUserId(userId)
                        .setMovieId(movieId)
                        .build(),
                )
            WatchlistPayloadDto(res.movieId, res.inWatchlist)
        }

    private fun MovieProto.toDto() =
        MovieDto(
            id = id,
            title = title,
            synopsis = synopsis,
            releaseYear = releaseYear,
            runtimeMinutes = runtimeMinutes,
            genres = genresList,
            rating = if (hasRating()) rating else null,
            artwork = if (hasArtwork()) artwork.toDto() else null,
            version = version,
            createdBy = createdBy,
            updatedBy = updatedBy,
            createdAt = createdAt,
            updatedAt = updatedAt,
        )

    private fun PersonProto.toDto() =
        PersonDto(
            id = id,
            name = name,
            biography = biography,
            birthYear = if (hasBirthYear()) birthYear else null,
            disciplines = disciplinesList.mapNotNull { it.toDtoOrNull() },
            archived = archived,
            version = version,
            createdBy = createdBy,
            updatedBy = updatedBy,
            createdAt = createdAt,
            updatedAt = updatedAt,
        )

    private fun ArtworkProto.toDto() =
        ArtworkDto(
            id = id,
            originalUrl = originalUrl,
            thumbnailUrl = thumbnailUrl,
            contentType = contentType,
            width = width,
            height = height,
            sizeBytes = sizeBytes.toInt(),
            sha256 = sha256,
            createdAt = createdAt,
        )

    private fun ArtworkUploadJobProto.toDto() =
        ArtworkUploadJobDto(
            id = id,
            movieId = movieId,
            status = status.toDto(),
            errorMessage = errorMessage.takeIf { it.isNotBlank() },
            artwork = if (hasArtwork()) artwork.toDto() else null,
            createdAt = createdAt,
            updatedAt = updatedAt,
        )

    private fun MovieCreditProto.toDto() =
        MovieCreditDto(
            id = id,
            movieId = movieId,
            personId = personId,
            role = role.toDto(),
            characterName = characterName.takeIf { it.isNotBlank() },
            billingOrder = billingOrder,
            person = person.toDto(),
        )

    private fun CreditRole.toProto() =
        when (this) {
            CreditRole.ACTOR -> CreditRoleProto.CREDIT_ROLE_ACTOR
            CreditRole.DIRECTOR -> CreditRoleProto.CREDIT_ROLE_DIRECTOR
            CreditRole.WRITER -> CreditRoleProto.CREDIT_ROLE_WRITER
            CreditRole.PRODUCER -> CreditRoleProto.CREDIT_ROLE_PRODUCER
            CreditRole.CINEMATOGRAPHER -> CreditRoleProto.CREDIT_ROLE_CINEMATOGRAPHER
        }

    private fun CreditRoleProto.toDto() =
        when (this) {
            CreditRoleProto.CREDIT_ROLE_ACTOR -> CreditRole.ACTOR
            CreditRoleProto.CREDIT_ROLE_DIRECTOR -> CreditRole.DIRECTOR
            CreditRoleProto.CREDIT_ROLE_WRITER -> CreditRole.WRITER
            CreditRoleProto.CREDIT_ROLE_PRODUCER -> CreditRole.PRODUCER
            CreditRoleProto.CREDIT_ROLE_CINEMATOGRAPHER -> CreditRole.CINEMATOGRAPHER
            else -> CreditRole.ACTOR
        }

    private fun MovieSortField.toProto() =
        when (this) {
            MovieSortField.RELEASE_YEAR -> MovieSortFieldProto.MOVIE_SORT_FIELD_RELEASE_YEAR
            MovieSortField.TITLE -> MovieSortFieldProto.MOVIE_SORT_FIELD_TITLE
            MovieSortField.RATING -> MovieSortFieldProto.MOVIE_SORT_FIELD_RATING
            MovieSortField.UPDATED_AT -> MovieSortFieldProto.MOVIE_SORT_FIELD_UPDATED_AT
        }

    private fun PersonSortField.toProto() =
        when (this) {
            PersonSortField.NAME -> PersonSortFieldProto.PERSON_SORT_FIELD_NAME
            PersonSortField.UPDATED_AT -> PersonSortFieldProto.PERSON_SORT_FIELD_UPDATED_AT
        }

    private fun SortDirection.toProto() =
        when (this) {
            SortDirection.ASC -> SortDirectionProto.SORT_DIRECTION_ASC
            SortDirection.DESC -> SortDirectionProto.SORT_DIRECTION_DESC
        }

    private fun PersonDiscipline.toProto() =
        when (this) {
            PersonDiscipline.CAST -> PersonDisciplineProto.PERSON_DISCIPLINE_CAST
            PersonDiscipline.CREATOR -> PersonDisciplineProto.PERSON_DISCIPLINE_CREATOR
        }

    private fun PersonDisciplineProto.toDtoOrNull(): PersonDiscipline? =
        when (this) {
            PersonDisciplineProto.PERSON_DISCIPLINE_CAST -> PersonDiscipline.CAST
            PersonDisciplineProto.PERSON_DISCIPLINE_CREATOR -> PersonDiscipline.CREATOR
            else -> null
        }

    private fun ArtworkJobStatusProto.toDto() =
        when (this) {
            ArtworkJobStatusProto.ARTWORK_JOB_STATUS_PENDING_UPLOAD -> ArtworkUploadJobStatus.PENDING_UPLOAD
            ArtworkJobStatusProto.ARTWORK_JOB_STATUS_QUEUED -> ArtworkUploadJobStatus.QUEUED
            ArtworkJobStatusProto.ARTWORK_JOB_STATUS_PROCESSING -> ArtworkUploadJobStatus.PROCESSING
            ArtworkJobStatusProto.ARTWORK_JOB_STATUS_COMPLETED -> ArtworkUploadJobStatus.COMPLETED
            ArtworkJobStatusProto.ARTWORK_JOB_STATUS_FAILED -> ArtworkUploadJobStatus.FAILED
            else -> ArtworkUploadJobStatus.FAILED
        }
}
