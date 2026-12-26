package com.cinevault.catalog.service

import com.cinevault.catalog.domain.ArtworkJobStatus
import com.cinevault.catalog.domain.ArtworkRecord
import com.cinevault.catalog.domain.ArtworkUploadJobRecord
import com.cinevault.catalog.domain.CatalogSearchResult
import com.cinevault.catalog.domain.ConflictException
import com.cinevault.catalog.domain.CreditDraft
import com.cinevault.catalog.domain.DeletePersonOutcome
import com.cinevault.catalog.domain.FilmographyEntryRecord
import com.cinevault.catalog.domain.MovieCreditRecord
import com.cinevault.catalog.domain.MovieCursorCodec
import com.cinevault.catalog.domain.MovieEdge
import com.cinevault.catalog.domain.MoviePage
import com.cinevault.catalog.domain.MovieRecord
import com.cinevault.catalog.domain.MovieSortField
import com.cinevault.catalog.domain.PersonCursorCodec
import com.cinevault.catalog.domain.PersonDiscipline
import com.cinevault.catalog.domain.PersonEdge
import com.cinevault.catalog.domain.PersonPage
import com.cinevault.catalog.domain.PersonRecord
import com.cinevault.catalog.domain.PersonReferencedException
import com.cinevault.catalog.domain.PersonSortField
import com.cinevault.catalog.domain.PresignedUploadResult
import com.cinevault.catalog.domain.ResourceNotFoundException
import com.cinevault.catalog.domain.SortDirection
import com.cinevault.catalog.domain.ValidationException
import com.cinevault.catalog.domain.VersionConflictException
import com.cinevault.catalog.media.AllowedImageFormat
import com.cinevault.catalog.media.ArtworkJobPublisher
import com.cinevault.catalog.media.ArtworkStoragePort
import com.cinevault.catalog.media.ImageSanitizer
import com.cinevault.catalog.repository.CatalogRepository
import org.springframework.beans.factory.annotation.Value
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.time.Clock
import java.util.UUID

@Service
class CatalogDomainService(
    private val repository: CatalogRepository,
    private val artworkStorage: ArtworkStoragePort,
    private val jobPublisher: ArtworkJobPublisher,
    @Value("\${cinevault.s3.presign-ttl-seconds:300}")
    private val presignTtlSeconds: Int = 300,
    private val clock: Clock = Clock.systemUTC(),
) {
    // ---- Movies ----

    fun listMovies(
        first: Int,
        after: String?,
        genre: String?,
        minYear: Int?,
        maxYear: Int?,
        sortField: MovieSortField,
        direction: SortDirection,
    ): MoviePage {
        if (minYear != null && maxYear != null && minYear > maxYear) {
            throw ValidationException("minYear ($minYear) cannot be greater than maxYear ($maxYear)")
        }
        val pageSize = first.coerceIn(1, MAX_PAGE_SIZE)
        val cursor =
            after?.takeIf { it.isNotBlank() }?.let {
                MovieCursorCodec.decode(it, sortField, direction)
            }
        val rows = repository.listMovies(pageSize + 1, cursor, genre, minYear, maxYear, sortField, direction)
        val hasNextPage = rows.size > pageSize
        val pageItems = if (hasNextPage) rows.take(pageSize) else rows
        val edges =
            pageItems.map { movie ->
                MovieEdge(
                    node = movie,
                    cursor = MovieCursorCodec.encode(movie, sortField, direction),
                )
            }
        val total = repository.countMovies(genre, minYear, maxYear)
        return MoviePage(
            edges = edges,
            hasNextPage = hasNextPage,
            endCursor = edges.lastOrNull()?.cursor,
            totalCount = total,
        )
    }

    fun getMovie(id: UUID): MovieRecord =
        repository.findMovieById(id) ?: throw ResourceNotFoundException("Movie $id not found")

    @Transactional
    fun createMovie(
        title: String,
        synopsis: String,
        releaseYear: Int,
        runtimeMinutes: Int,
        genres: List<String>,
        rating: Double?,
        credits: List<CreditDraft>,
        actor: String,
    ): MovieRecord {
        val validTitle = validateTitle(title)
        val validSynopsis = validateSynopsis(synopsis)
        validateYear(releaseYear)
        validateRuntime(runtimeMinutes)
        val validGenres = validateGenres(genres)
        validateRating(rating)
        val sanitizedActor = actor.trim().ifEmpty { "system" }

        val movieId = UUID.randomUUID()
        val movie =
            repository.insertMovie(
                id = movieId,
                title = validTitle,
                synopsis = validSynopsis,
                releaseYear = releaseYear,
                runtimeMinutes = runtimeMinutes,
                genres = validGenres,
                rating = rating,
                actor = sanitizedActor,
                now = clock.instant(),
            )

        if (credits.isNotEmpty()) {
            val requestedPersonIds = credits.map { it.personId }.distinct().sorted()
            val activePeople = repository.lockActivePeopleForShare(requestedPersonIds).associateBy { it.id }
            val missing = requestedPersonIds.firstOrNull { it !in activePeople }
            if (missing != null) {
                throw ValidationException("Referenced person $missing does not exist or is archived")
            }
            credits.forEachIndexed { idx, draft ->
                val person = requireNotNull(activePeople[draft.personId])
                try {
                    repository.insertCredit(
                        id = UUID.randomUUID(),
                        movieId = movieId,
                        person = person,
                        role = draft.role,
                        characterName = draft.characterName.trim().take(MAX_CHARACTER_LENGTH),
                        billingOrder = if (draft.billingOrder > 0) draft.billingOrder else idx,
                    )
                } catch (_: DataIntegrityViolationException) {
                    throw ConflictException("Duplicate credit for person ${draft.personId} with role ${draft.role}")
                }
            }
        }
        return movie
    }

    @Transactional
    fun updateMovie(
        id: UUID,
        title: String,
        synopsis: String,
        releaseYear: Int,
        runtimeMinutes: Int,
        genres: List<String>,
        rating: Double?,
        expectedVersion: Int,
        actor: String,
    ): MovieRecord {
        if (expectedVersion <= 0) throw ValidationException("expectedVersion must be a positive integer")
        val validTitle = validateTitle(title)
        val validSynopsis = validateSynopsis(synopsis)
        validateYear(releaseYear)
        validateRuntime(runtimeMinutes)
        val validGenres = validateGenres(genres)
        validateRating(rating)
        val sanitizedActor = actor.trim().ifEmpty { "system" }

        val updated =
            repository.updateMovie(
                id = id,
                title = validTitle,
                synopsis = validSynopsis,
                releaseYear = releaseYear,
                runtimeMinutes = runtimeMinutes,
                genres = validGenres,
                rating = rating,
                expectedVersion = expectedVersion,
                actor = sanitizedActor,
                now = clock.instant(),
            )
        if (updated != null) return updated

        val existing =
            repository.findMovieById(id)
                ?: throw ResourceNotFoundException("Movie $id not found")
        throw VersionConflictException(
            "Version conflict updating movie $id: expected $expectedVersion, current ${existing.version}",
        )
    }

    @Transactional
    fun deleteMovie(
        id: UUID,
        expectedVersion: Int,
    ): Boolean {
        if (expectedVersion <= 0) throw ValidationException("expectedVersion must be a positive integer")
        val existing =
            repository.findMovieById(id)
                ?: throw ResourceNotFoundException("Movie $id not found")
        if (existing.version != expectedVersion) {
            throw VersionConflictException(
                "Version conflict deleting movie $id: expected $expectedVersion, current ${existing.version}",
            )
        }
        val oldArtwork = existing.artwork
        val deleted = repository.deleteMovie(id, expectedVersion)
        if (deleted != 1) {
            throw VersionConflictException("Movie $id was modified concurrently during delete")
        }
        if (oldArtwork != null && repository.countMoviesUsingArtwork(oldArtwork.id) == 0L) {
            repository.deleteArtwork(oldArtwork.id)
            runAfterCommit {
                artworkStorage.deleteIfExists(oldArtwork.storageKey)
                artworkStorage.deleteIfExists(oldArtwork.thumbnailKey)
            }
        }
        return true
    }

    // ---- People ----

    fun listPeople(
        first: Int,
        after: String?,
        discipline: PersonDiscipline?,
        includeArchived: Boolean,
        sortField: PersonSortField,
        direction: SortDirection,
    ): PersonPage {
        val pageSize = first.coerceIn(1, MAX_PAGE_SIZE)
        val cursor =
            after?.takeIf { it.isNotBlank() }?.let {
                PersonCursorCodec.decode(it, sortField, direction)
            }
        val rows = repository.listPeople(pageSize + 1, cursor, discipline, includeArchived, sortField, direction)
        val hasNextPage = rows.size > pageSize
        val pageItems = if (hasNextPage) rows.take(pageSize) else rows
        val edges =
            pageItems.map { person ->
                PersonEdge(
                    node = person,
                    cursor = PersonCursorCodec.encode(person, sortField, direction),
                )
            }
        val totalCount = repository.countPeople(discipline, includeArchived)
        return PersonPage(
            edges = edges,
            hasNextPage = hasNextPage,
            endCursor = edges.lastOrNull()?.cursor,
            totalCount = totalCount,
        )
    }

    fun getPerson(id: UUID): PersonRecord =
        repository.findPersonById(id) ?: throw ResourceNotFoundException("Person $id not found")

    @Transactional
    fun createPerson(
        name: String,
        biography: String,
        birthYear: Int?,
        disciplines: List<PersonDiscipline>,
        actor: String,
    ): PersonRecord {
        val validatedName = validateName(name)
        val validatedBio = validateBiography(biography)
        validateBirthYear(birthYear)
        val validatedDisciplines = validateDisciplines(disciplines)
        val sanitizedActor = actor.trim().ifEmpty { "system" }
        return repository.insertPerson(
            id = UUID.randomUUID(),
            name = validatedName,
            biography = validatedBio,
            birthYear = birthYear,
            disciplines = validatedDisciplines,
            actor = sanitizedActor,
            now = clock.instant(),
        )
    }

    @Transactional
    fun updatePerson(
        id: UUID,
        name: String,
        biography: String,
        birthYear: Int?,
        disciplines: List<PersonDiscipline>,
        expectedVersion: Int,
        actor: String,
    ): PersonRecord {
        if (expectedVersion <= 0) {
            throw ValidationException("expectedVersion must be a positive integer")
        }
        val validatedName = validateName(name)
        val validatedBio = validateBiography(biography)
        validateBirthYear(birthYear)
        val validatedDisciplines = validateDisciplines(disciplines)
        val sanitizedActor = actor.trim().ifEmpty { "system" }

        val updated =
            repository.updatePerson(
                id = id,
                name = validatedName,
                biography = validatedBio,
                birthYear = birthYear,
                disciplines = validatedDisciplines,
                expectedVersion = expectedVersion,
                actor = sanitizedActor,
                now = clock.instant(),
            )
        if (updated != null) return updated

        val existing =
            repository.findPersonById(id)
                ?: throw ResourceNotFoundException("Person $id not found")
        if (existing.archived) {
            throw VersionConflictException("Person $id has already been archived")
        }
        throw VersionConflictException(
            "Version conflict updating person $id: expected $expectedVersion, current ${existing.version}",
        )
    }

    @Transactional
    fun deletePerson(
        id: UUID,
        expectedVersion: Int,
        forceDetach: Boolean,
        actor: String,
    ): DeletePersonOutcome {
        if (expectedVersion <= 0) {
            throw ValidationException("expectedVersion must be a positive integer")
        }
        val sanitizedActor = actor.trim().ifEmpty { "system" }
        // Lock person row FOR UPDATE so concurrent addCredit (FOR SHARE) cannot race with archival
        val existing =
            repository.findPersonByIdForUpdate(id)
                ?: throw ResourceNotFoundException("Person $id not found")
        if (existing.archived) {
            return DeletePersonOutcome(id = id, archived = true, deleted = false)
        }
        if (existing.version != expectedVersion) {
            throw VersionConflictException(
                "Version conflict archiving person $id: expected $expectedVersion, current ${existing.version}",
            )
        }
        val referencingTitles = repository.findReferencingMovieTitles(id)
        if (referencingTitles.isNotEmpty() && !forceDetach) {
            throw PersonReferencedException(referencingTitles)
        }
        if (referencingTitles.isNotEmpty()) {
            repository.detachCreditsForPerson(id)
        }
        val updatedRows = repository.archivePerson(id, expectedVersion, sanitizedActor, clock.instant())
        if (updatedRows != 1) {
            throw VersionConflictException("Person $id was modified concurrently during archival")
        }
        return DeletePersonOutcome(id = id, archived = true, deleted = false)
    }

    // ---- Unified Search ----

    fun searchCatalog(
        query: String,
        limit: Int,
    ): CatalogSearchResult {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return CatalogSearchResult(emptyList(), emptyList())
        if (trimmed.length > MAX_SEARCH_LENGTH) {
            throw ValidationException("Search query cannot exceed $MAX_SEARCH_LENGTH characters")
        }
        val clampedLimit = limit.coerceIn(1, MAX_PAGE_SIZE)
        return CatalogSearchResult(
            movies = repository.searchMovies(trimmed, clampedLimit),
            people = repository.searchPeople(trimmed, clampedLimit),
        )
    }

    // ---- Credits & Filmography ----

    @Transactional
    fun addCredit(
        movieId: UUID,
        draft: CreditDraft,
    ): MovieCreditRecord {
        // Lock movie first (FOR NO KEY UPDATE), then active person (FOR SHARE) to prevent deadlocks and archival races
        if (!repository.lockMovieForNoKeyUpdate(movieId)) {
            throw ResourceNotFoundException("Movie $movieId not found")
        }
        val activePerson =
            repository.lockActivePeopleForShare(listOf(draft.personId)).firstOrNull()
                ?: throw ValidationException("Person ${draft.personId} does not exist or has been archived")
        try {
            return repository.insertCredit(
                id = UUID.randomUUID(),
                movieId = movieId,
                person = activePerson,
                role = draft.role,
                characterName = draft.characterName.trim().take(MAX_CHARACTER_LENGTH),
                billingOrder = draft.billingOrder.coerceAtLeast(0),
            )
        } catch (_: DataIntegrityViolationException) {
            throw ConflictException("Credit already exists for this person and role on movie $movieId")
        }
    }

    @Transactional
    fun removeCredit(
        movieId: UUID,
        creditId: UUID,
    ): Boolean = repository.deleteCredit(movieId, creditId) > 0

    fun batchGetCreditsByMovieIds(movieIds: List<UUID>): Map<UUID, List<MovieCreditRecord>> {
        val distinct = movieIds.distinct()
        if (distinct.isEmpty()) return emptyMap()
        return repository.findCreditsByMovieIds(distinct).groupBy { it.movieId }
    }

    fun batchGetFilmographyByPersonIds(personIds: List<UUID>): Map<UUID, List<FilmographyEntryRecord>> {
        val distinct = personIds.distinct()
        if (distinct.isEmpty()) return emptyMap()
        return repository.findFilmographyByPersonIds(distinct)
    }

    // ---- Artwork ----

    @Transactional
    fun seedMovieArtwork(
        movieId: UUID,
        rawBytes: ByteArray,
        actor: String,
    ): ArtworkRecord {
        val movie =
            repository.findMovieById(movieId)
                ?: throw ResourceNotFoundException("Movie $movieId not found")
        val processed = ImageSanitizer.process(rawBytes)
        val existingByHash = repository.findArtworkBySha256(processed.sha256)
        val artwork =
            if (existingByHash != null) {
                existingByHash
            } else {
                val artId = UUID.randomUUID()
                val storageKey = "originals/$artId.${processed.extension}"
                val thumbKey = "thumbs/$artId.jpg"
                artworkStorage.putObject(storageKey, processed.originalBytes, processed.contentType)
                artworkStorage.putObject(thumbKey, processed.thumbnailBytes, "image/jpeg")
                repository.insertArtwork(
                    ArtworkRecord(
                        id = artId,
                        storageKey = storageKey,
                        thumbnailKey = thumbKey,
                        contentType = processed.contentType,
                        width = processed.width,
                        height = processed.height,
                        sizeBytes = processed.originalBytes.size.toLong(),
                        sha256 = processed.sha256,
                        createdAt = clock.instant(),
                    ),
                )
            }
        attachAndCleanPreviousArtwork(movie, artwork, actor.trim().ifEmpty { "system" })
        return artwork
    }

    @Transactional
    fun createArtworkUploadUrl(
        movieId: UUID,
        contentType: String,
        sizeBytes: Long,
        actor: String,
    ): PresignedUploadResult {
        if (!repository.existsMovieById(movieId)) {
            throw ResourceNotFoundException("Movie $movieId not found")
        }
        val format = AllowedImageFormat.fromMimeType(contentType)
        if (sizeBytes <= 0 || sizeBytes > ImageSanitizer.MAX_FILE_BYTES) {
            throw ValidationException("Artwork file size must be between 1 byte and 10 MB")
        }
        val jobId = UUID.randomUUID()
        val stagingKey = "staging/$jobId.${format.outputExtension}"
        val uploadUrl = artworkStorage.presignStagingUpload(stagingKey, format.mimeType, sizeBytes, presignTtlSeconds)
        repository.insertArtworkJob(
            id = jobId,
            movieId = movieId,
            stagingKey = stagingKey,
            contentType = format.mimeType,
            sizeBytes = sizeBytes,
            status = ArtworkJobStatus.PENDING_UPLOAD,
            actor = actor.trim().ifEmpty { "system" },
            now = clock.instant(),
        )
        return PresignedUploadResult(
            jobId = jobId,
            uploadUrl = uploadUrl,
            storageKey = stagingKey,
            contentType = format.mimeType,
            sizeBytes = sizeBytes,
            expiresInSeconds = presignTtlSeconds,
        )
    }

    @Transactional
    fun confirmArtworkUpload(jobId: UUID): ArtworkUploadJobRecord {
        val job =
            repository.findArtworkJobByIdForUpdate(jobId)
                ?: throw ResourceNotFoundException("Artwork upload job $jobId not found")
        if (job.status == ArtworkJobStatus.COMPLETED) {
            return job
        }
        if (job.status == ArtworkJobStatus.QUEUED) {
            runAfterCommit {
                jobPublisher.publish(job.id, job.movieId, job.stagingKey)
            }
            return job
        }
        if (job.status == ArtworkJobStatus.FAILED) {
            throw ValidationException("Artwork upload job $jobId has already failed: ${job.errorMessage}")
        }
        if (!artworkStorage.exists(job.stagingKey)) {
            throw ValidationException("Uploaded artwork file was not found in staging storage")
        }
        val queued =
            repository.updateArtworkJobStatus(
                jobId = jobId,
                status = ArtworkJobStatus.QUEUED,
                errorMessage = null,
                artworkId = null,
                now = clock.instant(),
            ) ?: throw ResourceNotFoundException("Artwork upload job $jobId not found")
        runAfterCommit {
            jobPublisher.publish(queued.id, queued.movieId, queued.stagingKey)
        }
        return queued
    }

    fun getArtworkUploadJob(jobId: UUID): ArtworkUploadJobRecord =
        repository.findArtworkJobById(jobId)
            ?: throw ResourceNotFoundException("Artwork upload job $jobId not found")

    @Transactional
    fun finalizeProcessedArtwork(
        jobId: UUID,
        movieId: UUID,
        storageKey: String,
        thumbnailKey: String,
        contentType: String,
        width: Int,
        height: Int,
        sizeBytes: Long,
        sha256: String,
    ): ArtworkUploadJobRecord {
        val job =
            repository.findArtworkJobByIdForUpdate(jobId)
                ?: throw ResourceNotFoundException("Artwork upload job $jobId not found")
        if (job.movieId != movieId) {
            throw ValidationException("Artwork upload job $jobId does not belong to movie $movieId")
        }
        if (job.status == ArtworkJobStatus.COMPLETED || job.status == ArtworkJobStatus.FAILED) {
            val existingArtwork = job.artwork
            runAfterCommit {
                if (existingArtwork == null || storageKey != existingArtwork.storageKey) {
                    artworkStorage.deleteIfExists(storageKey)
                }
                if (existingArtwork == null || thumbnailKey != existingArtwork.thumbnailKey) {
                    artworkStorage.deleteIfExists(thumbnailKey)
                }
            }
            return job
        }
        val movie =
            repository.findMovieById(movieId)
                ?: throw ResourceNotFoundException("Movie $movieId not found")

        val existingByHash = repository.findArtworkBySha256(sha256)
        val artwork =
            if (existingByHash != null) {
                existingByHash
            } else {
                repository.insertArtwork(
                    ArtworkRecord(
                        id = UUID.randomUUID(),
                        storageKey = storageKey,
                        thumbnailKey = thumbnailKey,
                        contentType = contentType,
                        width = width,
                        height = height,
                        sizeBytes = sizeBytes,
                        sha256 = sha256,
                        createdAt = clock.instant(),
                    ),
                )
            }
        deleteUnusedUploadedObjectsAfterCommit(storageKey, thumbnailKey, artwork)

        attachAndCleanPreviousArtwork(movie, artwork, job.createdBy)
        return repository.updateArtworkJobStatus(
            jobId = jobId,
            status = ArtworkJobStatus.COMPLETED,
            errorMessage = null,
            artworkId = artwork.id,
            now = clock.instant(),
        ) ?: throw ResourceNotFoundException("Artwork upload job $jobId not found")
    }

    private fun deleteUnusedUploadedObjectsAfterCommit(
        storageKey: String,
        thumbnailKey: String,
        kept: ArtworkRecord,
    ) {
        if (storageKey == kept.storageKey && thumbnailKey == kept.thumbnailKey) return
        runAfterCommit {
            if (storageKey != kept.storageKey) {
                artworkStorage.deleteIfExists(storageKey)
            }
            if (thumbnailKey != kept.thumbnailKey) {
                artworkStorage.deleteIfExists(thumbnailKey)
            }
        }
    }

    @Transactional
    fun failArtworkUploadJob(
        jobId: UUID,
        errorMessage: String,
    ): ArtworkUploadJobRecord {
        val existing =
            repository.findArtworkJobByIdForUpdate(jobId)
                ?: throw ResourceNotFoundException("Artwork upload job $jobId not found")
        if (existing.status == ArtworkJobStatus.COMPLETED) {
            return existing
        }
        return repository.updateArtworkJobStatus(
            jobId = jobId,
            status = ArtworkJobStatus.FAILED,
            errorMessage = errorMessage.take(500),
            artworkId = null,
            now = clock.instant(),
        ) ?: throw ResourceNotFoundException("Artwork upload job $jobId not found")
    }

    // ---- Watchlist ----

    fun listWatchlist(
        userId: String,
        first: Int,
    ): List<MovieRecord> {
        val cleanUser = userId.trim()
        if (cleanUser.isEmpty()) throw ValidationException("userId is required")
        return repository.listWatchlistMovies(cleanUser, first.coerceIn(1, MAX_PAGE_SIZE))
    }

    fun batchGetWatchlistStatus(
        userId: String,
        movieIds: List<UUID>,
    ): Set<UUID> {
        val cleanUser = userId.trim()
        if (cleanUser.isEmpty() || movieIds.isEmpty()) return emptySet()
        return repository.findWatchlistedMovieIds(cleanUser, movieIds.distinct())
    }

    @Transactional
    fun addToWatchlist(
        userId: String,
        movieId: UUID,
    ): Boolean {
        val cleanUser = userId.trim()
        if (cleanUser.isEmpty()) throw ValidationException("userId is required")
        if (!repository.existsMovieById(movieId)) {
            throw ResourceNotFoundException("Movie $movieId not found")
        }
        repository.addToWatchlist(cleanUser, movieId, clock.instant())
        return true
    }

    @Transactional
    fun removeFromWatchlist(
        userId: String,
        movieId: UUID,
    ): Boolean {
        val cleanUser = userId.trim()
        if (cleanUser.isEmpty()) throw ValidationException("userId is required")
        repository.removeFromWatchlist(cleanUser, movieId)
        return false
    }

    fun toPublicUrl(storageKey: String): String = artworkStorage.toPublicUrl(storageKey)

    private fun attachAndCleanPreviousArtwork(
        movie: MovieRecord,
        newArtwork: ArtworkRecord,
        actor: String,
    ) {
        val previous = movie.artwork
        repository.attachArtworkToMovie(movie.id, newArtwork.id, actor, clock.instant())
        if (previous != null && previous.id != newArtwork.id) {
            if (repository.countMoviesUsingArtwork(previous.id) == 0L) {
                repository.deleteArtwork(previous.id)
                runAfterCommit {
                    artworkStorage.deleteIfExists(previous.storageKey)
                    artworkStorage.deleteIfExists(previous.thumbnailKey)
                }
            }
        }
    }

    private fun runAfterCommit(action: () -> Unit) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                object : TransactionSynchronization {
                    override fun afterCommit() {
                        action()
                    }
                },
            )
        } else {
            action()
        }
    }

    private fun validateTitle(title: String): String {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) throw ValidationException("Movie title is required")
        if (trimmed.length > MAX_TITLE_LENGTH) {
            throw ValidationException("Movie title cannot exceed $MAX_TITLE_LENGTH characters")
        }
        return trimmed
    }

    private fun validateSynopsis(synopsis: String): String {
        val trimmed = synopsis.trim()
        if (trimmed.length > MAX_SYNOPSIS_LENGTH) {
            throw ValidationException("Synopsis cannot exceed $MAX_SYNOPSIS_LENGTH characters")
        }
        return trimmed
    }

    private fun validateYear(releaseYear: Int) {
        if (releaseYear < MIN_RELEASE_YEAR || releaseYear > MAX_RELEASE_YEAR) {
            throw ValidationException("Release year must be between $MIN_RELEASE_YEAR and $MAX_RELEASE_YEAR")
        }
    }

    private fun validateRuntime(runtimeMinutes: Int) {
        if (runtimeMinutes < 1 || runtimeMinutes > MAX_RUNTIME_MINUTES) {
            throw ValidationException("Runtime must be between 1 and $MAX_RUNTIME_MINUTES minutes")
        }
    }

    private fun validateGenres(genres: List<String>): List<String> {
        val cleaned = genres.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleaned.isEmpty()) throw ValidationException("At least one genre is required")
        if (cleaned.size > MAX_GENRES) throw ValidationException("A movie can have at most $MAX_GENRES genres")
        return cleaned
    }

    private fun validateRating(rating: Double?) {
        if (rating != null && (rating.isNaN() || rating < 0.0 || rating > 10.0)) {
            throw ValidationException("Rating must be between 0.0 and 10.0")
        }
    }

    private fun validateName(name: String): String {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) throw ValidationException("Person name is required")
        if (trimmed.length > MAX_NAME_LENGTH) {
            throw ValidationException("Person name cannot exceed $MAX_NAME_LENGTH characters")
        }
        return trimmed
    }

    private fun validateBiography(biography: String): String {
        val trimmed = biography.trim()
        if (trimmed.length > MAX_BIO_LENGTH) {
            throw ValidationException("Biography cannot exceed $MAX_BIO_LENGTH characters")
        }
        return trimmed
    }

    private fun validateBirthYear(birthYear: Int?) {
        if (birthYear != null && (birthYear < MIN_BIRTH_YEAR || birthYear > MAX_BIRTH_YEAR)) {
            throw ValidationException("Birth year must be between $MIN_BIRTH_YEAR and $MAX_BIRTH_YEAR")
        }
    }

    private fun validateDisciplines(disciplines: List<PersonDiscipline>): List<PersonDiscipline> {
        val distinct = disciplines.distinct()
        if (distinct.isEmpty()) {
            throw ValidationException("At least one discipline (CAST or CREATOR) is required")
        }
        return distinct
    }

    companion object {
        const val MAX_PAGE_SIZE = 50
        const val MAX_SEARCH_LENGTH = 100
        const val MAX_TITLE_LENGTH = 200
        const val MAX_SYNOPSIS_LENGTH = 4000
        const val MAX_CHARACTER_LENGTH = 120
        const val MIN_RELEASE_YEAR = 1888
        const val MAX_RELEASE_YEAR = 2035
        const val MAX_RUNTIME_MINUTES = 1440
        const val MAX_GENRES = 8
        const val MAX_NAME_LENGTH = 160
        const val MAX_BIO_LENGTH = 4000
        const val MIN_BIRTH_YEAR = 1850
        const val MAX_BIRTH_YEAR = 2030
    }
}
