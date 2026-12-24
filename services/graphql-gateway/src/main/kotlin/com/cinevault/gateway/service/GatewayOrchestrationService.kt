package com.cinevault.gateway.service

import com.cinevault.gateway.auth.AuthService
import com.cinevault.gateway.client.CatalogClientPort
import com.cinevault.gateway.domain.ArchivePersonPayloadDto
import com.cinevault.gateway.domain.ArtworkUploadJobDto
import com.cinevault.gateway.domain.ArtworkUploadUrlPayloadDto
import com.cinevault.gateway.domain.AuthUserDto
import com.cinevault.gateway.domain.CreateArtworkUploadUrlInput
import com.cinevault.gateway.domain.CreateMovieInput
import com.cinevault.gateway.domain.CreatePersonInput
import com.cinevault.gateway.domain.CreditInput
import com.cinevault.gateway.domain.DeleteMoviePayloadDto
import com.cinevault.gateway.domain.FilmographyEntryDto
import com.cinevault.gateway.domain.GatewayException
import com.cinevault.gateway.domain.MovieConnectionDto
import com.cinevault.gateway.domain.MovieCreditDto
import com.cinevault.gateway.domain.MovieDto
import com.cinevault.gateway.domain.MovieSortField
import com.cinevault.gateway.domain.PersonConnectionDto
import com.cinevault.gateway.domain.PersonDiscipline
import com.cinevault.gateway.domain.PersonDto
import com.cinevault.gateway.domain.PersonSortField
import com.cinevault.gateway.domain.Role
import com.cinevault.gateway.domain.SortDirection
import com.cinevault.gateway.domain.UnifiedSearchResultDto
import com.cinevault.gateway.domain.UpdateMovieInput
import com.cinevault.gateway.domain.UpdatePersonInput
import com.cinevault.gateway.domain.WatchlistPayloadDto
import org.springframework.stereotype.Service

@Service
class GatewayOrchestrationService(
    private val catalogClient: CatalogClientPort,
    private val authService: AuthService,
) {
    suspend fun listMovies(
        first: Int,
        after: String?,
        genre: String?,
        minYear: Int?,
        maxYear: Int?,
        sortBy: MovieSortField,
        direction: SortDirection,
    ): MovieConnectionDto = catalogClient.listMovies(first, after, genre, minYear, maxYear, sortBy, direction)

    suspend fun getMovie(id: String): MovieDto? = catalogClient.getMovie(id)

    suspend fun createMovie(
        input: CreateMovieInput,
        user: AuthUserDto?,
    ): MovieDto {
        val actor = authService.requireRole(user, Role.CURATOR, Role.ADMIN)
        return catalogClient.createMovie(input, actor.email)
    }

    suspend fun updateMovie(
        id: String,
        input: UpdateMovieInput,
        user: AuthUserDto?,
    ): MovieDto {
        val actor = authService.requireRole(user, Role.CURATOR, Role.ADMIN)
        return catalogClient.updateMovie(id, input, actor.email)
    }

    suspend fun deleteMovie(
        id: String,
        expectedVersion: Int,
        user: AuthUserDto?,
    ): DeleteMoviePayloadDto {
        val actor = authService.requireRole(user, Role.ADMIN)
        return catalogClient.deleteMovie(id, expectedVersion, actor.email)
    }

    suspend fun addMovieCredit(
        movieId: String,
        input: CreditInput,
        user: AuthUserDto?,
    ): MovieCreditDto {
        val actor = authService.requireRole(user, Role.CURATOR, Role.ADMIN)
        return catalogClient.addMovieCredit(movieId, input, actor.email)
    }

    suspend fun removeMovieCredit(
        movieId: String,
        creditId: String,
        user: AuthUserDto?,
    ): Boolean {
        val actor = authService.requireRole(user, Role.CURATOR, Role.ADMIN)
        return catalogClient.removeMovieCredit(movieId, creditId, actor.email)
    }

    suspend fun batchGetCreditsByMovieIds(movieIds: List<String>): Map<String, List<MovieCreditDto>> =
        if (movieIds.isEmpty()) emptyMap() else catalogClient.batchGetCreditsByMovieIds(movieIds)

    suspend fun batchGetFilmographyByPersonIds(personIds: List<String>): Map<String, List<FilmographyEntryDto>> =
        if (personIds.isEmpty()) emptyMap() else catalogClient.batchGetFilmographyByPersonIds(personIds)

    suspend fun listPeople(
        first: Int,
        after: String?,
        discipline: PersonDiscipline?,
        includeArchived: Boolean,
        sortBy: PersonSortField,
        direction: SortDirection,
    ): PersonConnectionDto = catalogClient.listPeople(first, after, discipline, includeArchived, sortBy, direction)

    suspend fun getPerson(id: String): PersonDto? = catalogClient.getPerson(id)

    suspend fun createPerson(
        input: CreatePersonInput,
        user: AuthUserDto?,
    ): PersonDto {
        val actor = authService.requireRole(user, Role.CURATOR, Role.ADMIN)
        return catalogClient.createPerson(input, actor.email)
    }

    suspend fun updatePerson(
        id: String,
        input: UpdatePersonInput,
        user: AuthUserDto?,
    ): PersonDto {
        val actor = authService.requireRole(user, Role.CURATOR, Role.ADMIN)
        return catalogClient.updatePerson(id, input, actor.email)
    }

    suspend fun deletePerson(
        id: String,
        expectedVersion: Int,
        forceDetach: Boolean,
        user: AuthUserDto?,
    ): ArchivePersonPayloadDto {
        val actor = authService.requireRole(user, Role.ADMIN)
        return catalogClient.deletePerson(id, expectedVersion, forceDetach, actor.email)
    }

    suspend fun searchCatalog(
        query: String,
        limit: Int,
    ): UnifiedSearchResultDto {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return UnifiedSearchResultDto(query = "", movies = emptyList(), people = emptyList())
        }
        if (trimmed.length > MAX_SEARCH_LENGTH) {
            throw GatewayException("VALIDATION_ERROR", "Search query cannot exceed $MAX_SEARCH_LENGTH characters")
        }
        return catalogClient.searchCatalog(trimmed, limit.coerceIn(1, 50))
    }

    suspend fun createArtworkUploadUrl(
        input: CreateArtworkUploadUrlInput,
        user: AuthUserDto?,
    ): ArtworkUploadUrlPayloadDto {
        val actor = authService.requireRole(user, Role.CURATOR, Role.ADMIN)
        return catalogClient.createArtworkUploadUrl(input, actor.email)
    }

    suspend fun confirmArtworkUpload(
        jobId: String,
        user: AuthUserDto?,
    ): ArtworkUploadJobDto {
        val actor = authService.requireRole(user, Role.CURATOR, Role.ADMIN)
        return catalogClient.confirmArtworkUpload(jobId, actor.email)
    }

    suspend fun getArtworkUploadJob(
        jobId: String,
        user: AuthUserDto?,
    ): ArtworkUploadJobDto? {
        authService.requireRole(user, Role.CURATOR, Role.ADMIN)
        return catalogClient.getArtworkUploadJob(jobId)
    }

    suspend fun myWatchlist(
        first: Int,
        user: AuthUserDto?,
    ): List<MovieDto> {
        val current = authService.requireAuthenticated(user)
        return catalogClient.listWatchlist(current.id, first)
    }

    suspend fun batchGetWatchlistStatus(
        movieIds: List<String>,
        user: AuthUserDto?,
    ): Set<String> {
        if (user == null || movieIds.isEmpty()) return emptySet()
        return catalogClient.batchGetWatchlistStatus(user.id, movieIds)
    }

    suspend fun addToWatchlist(
        movieId: String,
        user: AuthUserDto?,
    ): WatchlistPayloadDto {
        val current = authService.requireAuthenticated(user)
        return catalogClient.addToWatchlist(current.id, movieId)
    }

    suspend fun removeFromWatchlist(
        movieId: String,
        user: AuthUserDto?,
    ): WatchlistPayloadDto {
        val current = authService.requireAuthenticated(user)
        return catalogClient.removeFromWatchlist(current.id, movieId)
    }

    companion object {
        private const val MAX_SEARCH_LENGTH = 100
    }
}
