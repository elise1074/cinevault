package com.cinevault.gateway.edge

import com.cinevault.gateway.auth.AuthService
import com.cinevault.gateway.domain.ArchivePersonPayloadDto
import com.cinevault.gateway.domain.ArtworkUploadJobDto
import com.cinevault.gateway.domain.ArtworkUploadUrlPayloadDto
import com.cinevault.gateway.domain.AuthPayloadDto
import com.cinevault.gateway.domain.AuthUserDto
import com.cinevault.gateway.domain.CreateArtworkUploadUrlInput
import com.cinevault.gateway.domain.CreateMovieInput
import com.cinevault.gateway.domain.CreatePersonInput
import com.cinevault.gateway.domain.CreditInput
import com.cinevault.gateway.domain.DeleteMoviePayloadDto
import com.cinevault.gateway.domain.FilmographyEntryDto
import com.cinevault.gateway.domain.GatewayException
import com.cinevault.gateway.domain.LoginInput
import com.cinevault.gateway.domain.MovieConnectionDto
import com.cinevault.gateway.domain.MovieCreditDto
import com.cinevault.gateway.domain.MovieDto
import com.cinevault.gateway.domain.MovieSortField
import com.cinevault.gateway.domain.PersonConnectionDto
import com.cinevault.gateway.domain.PersonDiscipline
import com.cinevault.gateway.domain.PersonDto
import com.cinevault.gateway.domain.PersonSortField
import com.cinevault.gateway.domain.RegisterInput
import com.cinevault.gateway.domain.SortDirection
import com.cinevault.gateway.domain.UnifiedSearchResultDto
import com.cinevault.gateway.domain.UpdateMovieInput
import com.cinevault.gateway.domain.UpdatePersonInput
import com.cinevault.gateway.domain.WatchlistPayloadDto
import com.cinevault.gateway.service.GatewayOrchestrationService
import com.cinevault.gateway.telemetry.RequestTelemetryContext
import com.cinevault.gateway.telemetry.RequestTelemetryHolder
import com.cinevault.gateway.telemetry.TELEMETRY_CONTEXT_KEY
import graphql.GraphQLContext
import kotlinx.coroutines.reactor.mono
import kotlinx.coroutines.withContext
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.BatchMapping
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.stereotype.Controller
import reactor.core.publisher.Mono

@Controller
class CatalogGraphQlController(
    private val orchestration: GatewayOrchestrationService,
    private val authService: AuthService,
) {
    private fun telemetryFrom(graphQlContext: GraphQLContext?): RequestTelemetryContext? =
        graphQlContext?.get<RequestTelemetryContext>(TELEMETRY_CONTEXT_KEY) ?: RequestTelemetryHolder.get()

    private fun currentUser(graphQlContext: GraphQLContext? = null): AuthUserDto? =
        telemetryFrom(graphQlContext)?.authenticatedUser?.get()

    private suspend fun <T> withTelemetry(
        graphQlContext: GraphQLContext?,
        block: suspend () -> T,
    ): T {
        val ctx = telemetryFrom(graphQlContext)
        return withContext(RequestTelemetryHolder.asContextElement(ctx)) {
            block()
        }
    }

    @QueryMapping
    fun me(graphQlContext: GraphQLContext): AuthUserDto? = currentUser(graphQlContext)

    @QueryMapping
    suspend fun movies(
        @Argument first: Int?,
        @Argument after: String?,
        @Argument genre: String?,
        @Argument minYear: Int?,
        @Argument maxYear: Int?,
        @Argument sortBy: MovieSortField?,
        @Argument direction: SortDirection?,
        graphQlContext: GraphQLContext,
    ): MovieConnectionDto =
        withTelemetry(graphQlContext) {
            orchestration.listMovies(
                first = first ?: 20,
                after = after,
                genre = genre,
                minYear = minYear,
                maxYear = maxYear,
                sortBy = sortBy ?: MovieSortField.UPDATED_AT,
                direction = direction ?: SortDirection.DESC,
            )
        }

    @QueryMapping
    suspend fun movie(
        @Argument id: String,
        graphQlContext: GraphQLContext,
    ): MovieDto? = withTelemetry(graphQlContext) { orchestration.getMovie(id) }

    @QueryMapping
    suspend fun people(
        @Argument first: Int?,
        @Argument after: String?,
        @Argument discipline: PersonDiscipline?,
        @Argument includeArchived: Boolean?,
        @Argument sortBy: PersonSortField?,
        @Argument direction: SortDirection?,
        graphQlContext: GraphQLContext,
    ): PersonConnectionDto =
        withTelemetry(graphQlContext) {
            orchestration.listPeople(
                first = first ?: 20,
                after = after,
                discipline = discipline,
                includeArchived = includeArchived ?: false,
                sortBy = sortBy ?: PersonSortField.NAME,
                direction = direction ?: SortDirection.ASC,
            )
        }

    @QueryMapping
    suspend fun person(
        @Argument id: String,
        graphQlContext: GraphQLContext,
    ): PersonDto? = withTelemetry(graphQlContext) { orchestration.getPerson(id) }

    @QueryMapping
    suspend fun searchCatalog(
        @Argument query: String,
        @Argument limit: Int?,
        graphQlContext: GraphQLContext,
    ): UnifiedSearchResultDto = withTelemetry(graphQlContext) { orchestration.searchCatalog(query, limit ?: 12) }

    @QueryMapping
    suspend fun myWatchlist(
        @Argument first: Int?,
        graphQlContext: GraphQLContext,
    ): List<MovieDto> =
        withTelemetry(graphQlContext) {
            orchestration.myWatchlist(first ?: 50, currentUser(graphQlContext))
        }

    @QueryMapping
    suspend fun artworkUploadJob(
        @Argument jobId: String,
        graphQlContext: GraphQLContext,
    ): ArtworkUploadJobDto? =
        withTelemetry(graphQlContext) {
            orchestration.getArtworkUploadJob(jobId, currentUser(graphQlContext))
        }

    @MutationMapping
    fun register(
        @Argument input: RegisterInput,
        graphQlContext: GraphQLContext,
    ): AuthPayloadDto {
        val result = authService.register(input.email, input.displayName, input.password)
        telemetryFrom(graphQlContext)?.pendingRefreshCookie?.set(result.refreshToken)
        return result.payload
    }

    @MutationMapping
    fun login(
        @Argument input: LoginInput,
        graphQlContext: GraphQLContext,
    ): AuthPayloadDto {
        val result = authService.login(input.email, input.password)
        telemetryFrom(graphQlContext)?.pendingRefreshCookie?.set(result.refreshToken)
        return result.payload
    }

    @MutationMapping
    fun refreshSession(graphQlContext: GraphQLContext): AuthPayloadDto {
        val ctx = telemetryFrom(graphQlContext)
        return try {
            val result = authService.refresh(ctx?.incomingRefreshCookie)
            ctx?.pendingRefreshCookie?.set(result.refreshToken)
            result.payload
        } catch (ex: GatewayException) {
            if (ex.code == "UNAUTHENTICATED") {
                ctx?.clearRefreshCookie?.set(true)
            }
            throw ex
        }
    }

    @MutationMapping
    fun logout(graphQlContext: GraphQLContext): Boolean {
        val ctx = telemetryFrom(graphQlContext)
        authService.revokeRefreshToken(ctx?.incomingRefreshCookie)
        ctx?.clearRefreshCookie?.set(true)
        return true
    }

    @MutationMapping
    suspend fun createMovie(
        @Argument input: CreateMovieInput,
        graphQlContext: GraphQLContext,
    ): MovieDto = withTelemetry(graphQlContext) { orchestration.createMovie(input, currentUser(graphQlContext)) }

    @MutationMapping
    suspend fun updateMovie(
        @Argument id: String,
        @Argument input: UpdateMovieInput,
        graphQlContext: GraphQLContext,
    ): MovieDto = withTelemetry(graphQlContext) { orchestration.updateMovie(id, input, currentUser(graphQlContext)) }

    @MutationMapping
    suspend fun deleteMovie(
        @Argument id: String,
        @Argument expectedVersion: Int,
        graphQlContext: GraphQLContext,
    ): DeleteMoviePayloadDto =
        withTelemetry(graphQlContext) {
            orchestration.deleteMovie(id, expectedVersion, currentUser(graphQlContext))
        }

    @MutationMapping
    suspend fun addMovieCredit(
        @Argument movieId: String,
        @Argument input: CreditInput,
        graphQlContext: GraphQLContext,
    ): MovieCreditDto =
        withTelemetry(graphQlContext) {
            orchestration.addMovieCredit(movieId, input, currentUser(graphQlContext))
        }

    @MutationMapping
    suspend fun removeMovieCredit(
        @Argument movieId: String,
        @Argument creditId: String,
        graphQlContext: GraphQLContext,
    ): Boolean =
        withTelemetry(graphQlContext) {
            orchestration.removeMovieCredit(movieId, creditId, currentUser(graphQlContext))
        }

    @MutationMapping
    suspend fun createArtworkUploadUrl(
        @Argument input: CreateArtworkUploadUrlInput,
        graphQlContext: GraphQLContext,
    ): ArtworkUploadUrlPayloadDto =
        withTelemetry(graphQlContext) {
            orchestration.createArtworkUploadUrl(input, currentUser(graphQlContext))
        }

    @MutationMapping
    suspend fun confirmArtworkUpload(
        @Argument jobId: String,
        graphQlContext: GraphQLContext,
    ): ArtworkUploadJobDto =
        withTelemetry(graphQlContext) {
            orchestration.confirmArtworkUpload(jobId, currentUser(graphQlContext))
        }

    @MutationMapping
    suspend fun createPerson(
        @Argument input: CreatePersonInput,
        graphQlContext: GraphQLContext,
    ): PersonDto = withTelemetry(graphQlContext) { orchestration.createPerson(input, currentUser(graphQlContext)) }

    @MutationMapping
    suspend fun updatePerson(
        @Argument id: String,
        @Argument input: UpdatePersonInput,
        graphQlContext: GraphQLContext,
    ): PersonDto = withTelemetry(graphQlContext) { orchestration.updatePerson(id, input, currentUser(graphQlContext)) }

    @MutationMapping
    suspend fun deletePerson(
        @Argument id: String,
        @Argument expectedVersion: Int,
        @Argument forceDetach: Boolean?,
        graphQlContext: GraphQLContext,
    ): ArchivePersonPayloadDto =
        withTelemetry(graphQlContext) {
            orchestration.deletePerson(id, expectedVersion, forceDetach ?: false, currentUser(graphQlContext))
        }

    @MutationMapping
    suspend fun addToWatchlist(
        @Argument movieId: String,
        graphQlContext: GraphQLContext,
    ): WatchlistPayloadDto =
        withTelemetry(graphQlContext) {
            orchestration.addToWatchlist(movieId, currentUser(graphQlContext))
        }

    @MutationMapping
    suspend fun removeFromWatchlist(
        @Argument movieId: String,
        graphQlContext: GraphQLContext,
    ): WatchlistPayloadDto =
        withTelemetry(graphQlContext) {
            orchestration.removeFromWatchlist(movieId, currentUser(graphQlContext))
        }

    @BatchMapping(typeName = "Movie", field = "credits")
    fun movieCredits(
        movies: List<MovieDto>,
        graphQlContext: GraphQLContext,
    ): Mono<Map<MovieDto, List<MovieCreditDto>>> {
        val telemetry = telemetryFrom(graphQlContext)
        return mono(RequestTelemetryHolder.asContextElement(telemetry)) {
            val ids = movies.map { it.id }.distinct()
            val byMovie = orchestration.batchGetCreditsByMovieIds(ids)
            movies.associateWith { byMovie[it.id].orEmpty() }
        }
    }

    @BatchMapping(typeName = "Movie", field = "inWatchlist")
    fun movieInWatchlist(
        movies: List<MovieDto>,
        graphQlContext: GraphQLContext,
    ): Mono<Map<MovieDto, Boolean>> {
        val telemetry = telemetryFrom(graphQlContext)
        val user = currentUser(graphQlContext)
        return mono(RequestTelemetryHolder.asContextElement(telemetry)) {
            if (user == null) {
                movies.associateWith { false }
            } else {
                val ids = movies.map { it.id }.distinct()
                val watchlisted = orchestration.batchGetWatchlistStatus(ids, user)
                movies.associateWith { it.id in watchlisted }
            }
        }
    }

    @BatchMapping(typeName = "Person", field = "filmography")
    fun personFilmography(
        people: List<PersonDto>,
        graphQlContext: GraphQLContext,
    ): Mono<Map<PersonDto, List<FilmographyEntryDto>>> {
        val telemetry = telemetryFrom(graphQlContext)
        return mono(RequestTelemetryHolder.asContextElement(telemetry)) {
            val ids = people.map { it.id }.distinct()
            val byPerson = orchestration.batchGetFilmographyByPersonIds(ids)
            people.associateWith { byPerson[it.id].orEmpty() }
        }
    }
}
