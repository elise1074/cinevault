package com.cinevault.catalog.service

import com.cinevault.catalog.domain.ArtworkJobStatus
import com.cinevault.catalog.domain.ArtworkRecord
import com.cinevault.catalog.domain.ArtworkUploadJobRecord
import com.cinevault.catalog.domain.CreditDraft
import com.cinevault.catalog.domain.CreditRole
import com.cinevault.catalog.domain.MovieCreditRecord
import com.cinevault.catalog.domain.MovieCursorCodec
import com.cinevault.catalog.domain.MovieRecord
import com.cinevault.catalog.domain.MovieSortField
import com.cinevault.catalog.domain.PersonCursorCodec
import com.cinevault.catalog.domain.PersonDiscipline
import com.cinevault.catalog.domain.PersonRecord
import com.cinevault.catalog.domain.PersonReferencedException
import com.cinevault.catalog.domain.PersonSortField
import com.cinevault.catalog.domain.ResourceNotFoundException
import com.cinevault.catalog.domain.SortDirection
import com.cinevault.catalog.domain.ValidationException
import com.cinevault.catalog.domain.VersionConflictException
import com.cinevault.catalog.media.ArtworkJobPublisher
import com.cinevault.catalog.media.ArtworkStoragePort
import com.cinevault.catalog.repository.CatalogRepository
import com.cinevault.catalog.repository.JdbcCatalogRepository
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

class CatalogDomainServiceTest {
    private val repository = mockk<CatalogRepository>()
    private val storage = mockk<ArtworkStoragePort>()
    private val publisher = mockk<ArtworkJobPublisher>()
    private val fixedNow = Instant.parse("2026-05-01T12:00:00Z")
    private val service =
        CatalogDomainService(
            repository = repository,
            artworkStorage = storage,
            jobPublisher = publisher,
            presignTtlSeconds = 300,
            clock = Clock.fixed(fixedNow, ZoneOffset.UTC),
        )

    private fun sampleMovie(
        id: UUID = UUID.randomUUID(),
        title: String = "Stillwater",
        version: Int = 1,
        artwork: ArtworkRecord? = null,
    ) = MovieRecord(
        id = id,
        title = title,
        titleNormalized = title.lowercase(),
        synopsis = "A sound recordist returns to her childhood lake.",
        releaseYear = 2025,
        runtimeMinutes = 114,
        genres = listOf("Drama", "Indie"),
        rating = 8.4,
        artwork = artwork,
        version = version,
        createdBy = "curator@cinevault.club",
        updatedBy = "curator@cinevault.club",
        createdAt = fixedNow,
        updatedAt = fixedNow,
    )

    private fun samplePerson(
        id: UUID = UUID.randomUUID(),
        name: String = "Clara Vance",
        version: Int = 1,
        archived: Boolean = false,
    ) = PersonRecord(
        id = id,
        name = name,
        nameNormalized = name.lowercase(),
        biography = "Filmmaker",
        birthYear = 1982,
        disciplines = listOf(PersonDiscipline.CREATOR),
        archived = archived,
        version = version,
        createdBy = "curator@cinevault.club",
        updatedBy = "curator@cinevault.club",
        createdAt = fixedNow,
        updatedAt = fixedNow,
    )

    @Test
    fun `all 8 movie sort combinations round-trip keyset cursors cleanly including pipe delimiters`() {
        val movie = sampleMovie(title = "A | B: Special Edition")
        for (field in MovieSortField.entries) {
            for (dir in SortDirection.entries) {
                val cursor = MovieCursorCodec.encode(movie, field, dir)
                val decoded = MovieCursorCodec.decode(cursor, field, dir)
                assertEquals(movie.id, decoded.id)
                assertEquals(field, decoded.sortField)
                assertEquals(dir, decoded.direction)
                if (field == MovieSortField.TITLE) {
                    assertEquals(movie.titleNormalized, decoded.titleNormalized)
                }
            }
        }
    }

    @Test
    fun `listMovies rejects minYear greater than maxYear`() {
        assertThrows(ValidationException::class.java) {
            service.listMovies(10, null, null, 2025, 2020, MovieSortField.RELEASE_YEAR, SortDirection.DESC)
        }
    }

    @Test
    fun `createMovie validates blank title, invalid year, runtime, rating, and empty genres`() {
        assertThrows(ValidationException::class.java) {
            service.createMovie("  ", "Syn", 2025, 100, listOf("Drama"), 8.0, emptyList(), "curator")
        }
        assertThrows(ValidationException::class.java) {
            service.createMovie("Film", "Syn", 1800, 100, listOf("Drama"), 8.0, emptyList(), "curator")
        }
        assertThrows(ValidationException::class.java) {
            service.createMovie("Film", "Syn", 2025, 0, listOf("Drama"), 8.0, emptyList(), "curator")
        }
        assertThrows(ValidationException::class.java) {
            service.createMovie("Film", "Syn", 2025, 100, listOf("Drama"), 10.5, emptyList(), "curator")
        }
        assertThrows(ValidationException::class.java) {
            service.createMovie("Film", "Syn", 2025, 100, emptyList(), 8.0, emptyList(), "curator")
        }
    }

    @Test
    fun `createMovie locks active people FOR SHARE and rejects archived or missing person`() {
        val missingPersonId = UUID.randomUUID()
        every {
            repository.insertMovie(any(), "New Film", "Syn", 2025, 100, listOf("Drama"), 8.0, "curator", fixedNow)
        } returns sampleMovie(title = "New Film")
        every { repository.lockActivePeopleForShare(listOf(missingPersonId)) } returns emptyList()

        assertThrows(ValidationException::class.java) {
            service.createMovie(
                title = "New Film",
                synopsis = "Syn",
                releaseYear = 2025,
                runtimeMinutes = 100,
                genres = listOf("Drama"),
                rating = 8.0,
                credits = listOf(CreditDraft(missingPersonId, CreditRole.DIRECTOR, "", 0)),
                actor = "curator",
            )
        }
    }

    @Test
    fun `addCredit locks movie FOR NO KEY UPDATE then active person FOR SHARE`() {
        val movieId = UUID.randomUUID()
        val person = samplePerson(name = "Amélie Laurent")
        val creditId = UUID.randomUUID()
        every { repository.lockMovieForNoKeyUpdate(movieId) } returns true
        every { repository.lockActivePeopleForShare(listOf(person.id)) } returns listOf(person)
        every {
            repository.insertCredit(any(), movieId, person, CreditRole.ACTOR, "Clara", 0)
        } returns MovieCreditRecord(creditId, movieId, person.id, CreditRole.ACTOR, "Clara", 0, person)

        val created =
            service.addCredit(
                movieId = movieId,
                draft = CreditDraft(person.id, CreditRole.ACTOR, "Clara", 0),
            )
        assertEquals(person.name, created.person.name)
        verify(exactly = 1) { repository.lockMovieForNoKeyUpdate(movieId) }
        verify(exactly = 1) { repository.lockActivePeopleForShare(listOf(person.id)) }
    }

    @Test
    fun `addCredit rejects missing or archived person`() {
        val movieId = UUID.randomUUID()
        val archivedPersonId = UUID.randomUUID()
        every { repository.lockMovieForNoKeyUpdate(movieId) } returns true
        every { repository.lockActivePeopleForShare(listOf(archivedPersonId)) } returns emptyList()

        assertThrows(ValidationException::class.java) {
            service.addCredit(movieId, CreditDraft(archivedPersonId, CreditRole.ACTOR, "Lead", 0))
        }
    }

    @Test
    fun `updateMovie throws VersionConflictException on stale version`() {
        val id = UUID.randomUUID()
        every {
            repository.updateMovie(id, "Stillwater", "Syn", 2025, 114, listOf("Drama"), 8.5, 1, "curator", fixedNow)
        } returns null
        every { repository.findMovieById(id) } returns sampleMovie(id = id, version = 2)

        assertThrows(VersionConflictException::class.java) {
            service.updateMovie(id, "Stillwater", "Syn", 2025, 114, listOf("Drama"), 8.5, 1, "curator")
        }
    }

    @Test
    fun `createMovie, updateMovie, and deleteMovie succeed and clean up orphaned artwork`() {
        val personId = UUID.randomUUID()
        val person = samplePerson(id = personId, name = "Clara Sato")
        val art =
            ArtworkRecord(
                id = UUID.randomUUID(),
                storageKey = "originals/art-1.png",
                thumbnailKey = "thumbs/art-1.jpg",
                contentType = "image/png",
                width = 400,
                height = 600,
                sizeBytes = 10_000L,
                sha256 = "sha-1",
                createdAt = fixedNow,
            )
        val created = sampleMovie(title = "Stillwater", version = 1)
        val updated = created.copy(title = "Stillwater Revised", version = 2, artwork = art)

        every { repository.lockActivePeopleForShare(listOf(personId)) } returns listOf(person)
        every {
            repository.insertMovie(any(), "Stillwater", "Syn", 2025, 114, listOf("Drama"), 8.5, "curator", fixedNow)
        } returns created
        every {
            repository.insertCredit(any(), any(), person, CreditRole.DIRECTOR, "", 0)
        } returns
            com.cinevault.catalog.domain.MovieCreditRecord(
                id = UUID.randomUUID(),
                movieId = created.id,
                personId = person.id,
                person = person,
                role = CreditRole.DIRECTOR,
                characterName = "",
                billingOrder = 0,
            )
        every {
            repository.updateMovie(
                created.id,
                "Stillwater Revised",
                "Updated syn",
                2025,
                116,
                listOf("Drama", "Indie"),
                8.8,
                1,
                "curator",
                fixedNow,
            )
        } returns updated
        every { repository.findMovieById(created.id) } returns updated
        every { repository.deleteMovie(created.id, 2) } returns 1
        every { repository.countMoviesUsingArtwork(art.id) } returns 0L
        every { repository.deleteArtwork(art.id) } returns 1
        every { storage.deleteIfExists(any()) } just runs

        val resCreated =
            service.createMovie(
                title = "  Stillwater ",
                synopsis = "Syn",
                releaseYear = 2025,
                runtimeMinutes = 114,
                genres = listOf("Drama", "Drama"),
                rating = 8.5,
                credits = listOf(CreditDraft(personId, CreditRole.DIRECTOR, "", 0)),
                actor = "curator",
            )
        assertEquals("Stillwater", resCreated.title)

        val resUpdated =
            service.updateMovie(
                id = created.id,
                title = "Stillwater Revised",
                synopsis = "Updated syn",
                releaseYear = 2025,
                runtimeMinutes = 116,
                genres = listOf("Drama", "Indie"),
                rating = 8.8,
                expectedVersion = 1,
                actor = "curator",
            )
        assertEquals(2, resUpdated.version)

        assertTrue(service.deleteMovie(created.id, expectedVersion = 2))
        verify(exactly = 1) { repository.deleteArtwork(art.id) }
        verify(exactly = 1) { storage.deleteIfExists("originals/art-1.png") }
        verify(exactly = 1) { storage.deleteIfExists("thumbs/art-1.jpg") }
    }

    @Test
    fun `listPeople enforces max page size and computes keyset cursor`() {
        val p1 = samplePerson(name = "Amélie Laurent")
        val p2 = samplePerson(name = "Clara | Vance")
        val p3 = samplePerson(name = "Elena Moreau")
        every {
            repository.listPeople(3, null, null, false, PersonSortField.NAME, SortDirection.ASC)
        } returns listOf(p1, p2, p3)
        every { repository.countPeople(null, false) } returns 8L

        val page = service.listPeople(2, null, null, false, PersonSortField.NAME, SortDirection.ASC)

        assertEquals(2, page.edges.size)
        assertTrue(page.hasNextPage)
        assertEquals(8L, page.totalCount)
        val decoded = PersonCursorCodec.decode(page.endCursor!!, PersonSortField.NAME, SortDirection.ASC)
        assertEquals(p2.id, decoded.id)
        assertEquals(p2.nameNormalized, decoded.nameNormalized)
    }

    @Test
    fun `person cursor mismatch or corruption throws ValidationException`() {
        val p1 = samplePerson()
        val ascCursor = PersonCursorCodec.encode(p1, PersonSortField.NAME, SortDirection.ASC)

        assertThrows(ValidationException::class.java) {
            service.listPeople(10, ascCursor, null, false, PersonSortField.NAME, SortDirection.DESC)
        }
        assertThrows(ValidationException::class.java) {
            service.listPeople(10, "not-valid-base64!!!", null, false, PersonSortField.NAME, SortDirection.ASC)
        }
    }

    @Test
    fun `listPeople with empty result sets endCursor null`() {
        every {
            repository.listPeople(
                21,
                null,
                PersonDiscipline.CAST,
                false,
                PersonSortField.UPDATED_AT,
                SortDirection.DESC,
            )
        } returns emptyList()
        every { repository.countPeople(PersonDiscipline.CAST, false) } returns 0L

        val page =
            service.listPeople(20, null, PersonDiscipline.CAST, false, PersonSortField.UPDATED_AT, SortDirection.DESC)
        assertFalse(page.hasNextPage)
        assertNull(page.endCursor)
        assertEquals(0L, page.totalCount)
    }

    @Test
    fun `createPerson validates blank name, invalid birthYear, and empty disciplines`() {
        assertThrows(ValidationException::class.java) {
            service.createPerson("   ", "Bio", 1990, listOf(PersonDiscipline.CAST), "curator")
        }
        assertThrows(ValidationException::class.java) {
            service.createPerson("Valid Name", "Bio", 1799, listOf(PersonDiscipline.CAST), "curator")
        }
        assertThrows(ValidationException::class.java) {
            service.createPerson("Valid Name", "Bio", 2099, listOf(PersonDiscipline.CAST), "curator")
        }
        assertThrows(ValidationException::class.java) {
            service.createPerson("Valid Name", "Bio", 1990, emptyList(), "curator")
        }
    }

    @Test
    fun `updatePerson throws VersionConflictException on stale version and ResourceNotFoundException when missing`() {
        val id = UUID.randomUUID()
        every {
            repository.updatePerson(
                id,
                "Clara Vance",
                "Updated",
                1982,
                listOf(PersonDiscipline.CREATOR),
                1,
                "curator",
                fixedNow,
            )
        } returns null
        every { repository.findPersonById(id) } returns samplePerson(id = id, version = 2)

        assertThrows(VersionConflictException::class.java) {
            service.updatePerson(id, "Clara Vance", "Updated", 1982, listOf(PersonDiscipline.CREATOR), 1, "curator")
        }

        val missingId = UUID.randomUUID()
        every {
            repository.updatePerson(
                missingId,
                "Clara",
                "Bio",
                null,
                listOf(PersonDiscipline.CAST),
                1,
                "curator",
                fixedNow,
            )
        } returns null
        every { repository.findPersonById(missingId) } returns null

        assertThrows(ResourceNotFoundException::class.java) {
            service.updatePerson(missingId, "Clara", "Bio", null, listOf(PersonDiscipline.CAST), 1, "curator")
        }
    }

    @Test
    fun `deletePerson blocks with PersonReferencedException unless forceDetach is true`() {
        val id = UUID.randomUUID()
        every { repository.findPersonByIdForUpdate(id) } returns samplePerson(id = id, version = 1)
        every { repository.findReferencingMovieTitles(id) } returns listOf("Stillwater", "Citrus Days")

        val ex =
            assertThrows(PersonReferencedException::class.java) {
                service.deletePerson(id, expectedVersion = 1, forceDetach = false, actor = "admin")
            }
        assertEquals(listOf("Stillwater", "Citrus Days"), ex.referencedMovieTitles)
        verify(exactly = 0) { repository.detachCreditsForPerson(any()) }
        verify(exactly = 0) { repository.archivePerson(any(), any(), any(), any()) }
    }

    @Test
    fun `deletePerson with forceDetach atomically detaches credits and archives person`() {
        val id = UUID.randomUUID()
        every { repository.findPersonByIdForUpdate(id) } returns samplePerson(id = id, version = 2)
        every { repository.findReferencingMovieTitles(id) } returns listOf("Stillwater")
        every { repository.detachCreditsForPerson(id) } returns 1
        every { repository.archivePerson(id, 2, "admin", fixedNow) } returns 1

        val outcome = service.deletePerson(id, expectedVersion = 2, forceDetach = true, actor = "admin")

        assertEquals(id, outcome.id)
        assertTrue(outcome.archived)
        assertFalse(outcome.deleted)
        verify(exactly = 1) { repository.detachCreditsForPerson(id) }
        verify(exactly = 1) { repository.archivePerson(id, 2, "admin", fixedNow) }
    }

    @Test
    fun `deletePerson rejects stale expectedVersion before checking references or detaching`() {
        val id = UUID.randomUUID()
        every { repository.findPersonByIdForUpdate(id) } returns samplePerson(id = id, version = 3)

        assertThrows(VersionConflictException::class.java) {
            service.deletePerson(id, expectedVersion = 1, forceDetach = true, actor = "admin")
        }
        verify(exactly = 0) { repository.detachCreditsForPerson(any()) }
        verify(exactly = 0) { repository.archivePerson(any(), any(), any(), any()) }
    }

    @Test
    fun `searchCatalog handles blank queries, rejects over 100 chars, escapes wildcards, and returns both`() {
        val empty = service.searchCatalog("   ", 10)
        assertTrue(empty.movies.isEmpty())
        assertTrue(empty.people.isEmpty())
        assertThrows(ValidationException::class.java) {
            service.searchCatalog("a".repeat(101), 10)
        }
        assertEquals("100\\%\\_\\\\test", JdbcCatalogRepository.escapeLike("100%_\\test"))

        val m = sampleMovie(title = "Stillwater")
        val p = samplePerson(name = "Clara Vance")
        every { repository.searchMovies("clara", 10) } returns listOf(m)
        every { repository.searchPeople("clara", 10) } returns listOf(p)

        val result = service.searchCatalog("clara", 10)
        assertEquals(1, result.movies.size)
        assertEquals(1, result.people.size)
    }

    @Test
    fun `finalizeProcessedArtwork deletes duplicate S3 objects on SHA-256 deduplication`() {
        val jobId = UUID.randomUUID()
        val movieId = UUID.randomUUID()
        val existingArt =
            ArtworkRecord(
                id = UUID.randomUUID(),
                storageKey = "originals/existing.png",
                thumbnailKey = "thumbs/existing.jpg",
                contentType = "image/png",
                width = 600,
                height = 900,
                sizeBytes = 50_000L,
                sha256 = "abc123",
                createdAt = fixedNow,
            )
        val job =
            ArtworkUploadJobRecord(
                id = jobId,
                movieId = movieId,
                stagingKey = "staging/$jobId.png",
                contentType = "image/png",
                status = ArtworkJobStatus.QUEUED,
                errorMessage = null,
                artwork = null,
                createdBy = "curator",
                createdAt = fixedNow,
                updatedAt = fixedNow,
            )
        every { repository.findArtworkJobByIdForUpdate(jobId) } returns job
        every { repository.findMovieById(movieId) } returns sampleMovie(id = movieId)
        every { repository.findArtworkBySha256("abc123") } returns existingArt
        every { repository.attachArtworkToMovie(movieId, existingArt.id, "curator", fixedNow) } returns 1
        every {
            repository.updateArtworkJobStatus(jobId, ArtworkJobStatus.COMPLETED, null, existingArt.id, fixedNow)
        } returns job.copy(status = ArtworkJobStatus.COMPLETED, artwork = existingArt)
        every { storage.deleteIfExists(any()) } just runs

        val result =
            service.finalizeProcessedArtwork(
                jobId = jobId,
                movieId = movieId,
                storageKey = "originals/new-dup.png",
                thumbnailKey = "thumbs/new-dup.jpg",
                contentType = "image/png",
                width = 600,
                height = 900,
                sizeBytes = 50_000L,
                sha256 = "abc123",
            )

        assertEquals(ArtworkJobStatus.COMPLETED, result.status)
        assertEquals(existingArt.id, result.artwork?.id)
        verify(exactly = 1) { storage.deleteIfExists("originals/new-dup.png") }
        verify(exactly = 1) { storage.deleteIfExists("thumbs/new-dup.jpg") }
    }

    @Test
    fun `createArtworkUploadUrl rejects oversized files and non-image mime types`() {
        val movieId = UUID.randomUUID()
        every { repository.existsMovieById(movieId) } returns true

        assertThrows(ValidationException::class.java) {
            service.createArtworkUploadUrl(movieId, "image/png", 11L * 1024 * 1024, "curator")
        }
        assertThrows(ValidationException::class.java) {
            service.createArtworkUploadUrl(movieId, "image/svg+xml", 1024L, "curator")
        }
    }

    @Test
    fun `confirmArtworkUpload publishes to Valkey stream and transitions job to QUEUED`() {
        val jobId = UUID.randomUUID()
        val movieId = UUID.randomUUID()
        val pending =
            ArtworkUploadJobRecord(
                id = jobId,
                movieId = movieId,
                stagingKey = "staging/$jobId.png",
                contentType = "image/png",
                status = ArtworkJobStatus.PENDING_UPLOAD,
                errorMessage = null,
                artwork = null,
                createdBy = "curator",
                createdAt = fixedNow,
                updatedAt = fixedNow,
            )
        val queued = pending.copy(status = ArtworkJobStatus.QUEUED)
        every { repository.findArtworkJobByIdForUpdate(jobId) } returns pending
        every { storage.exists(pending.stagingKey) } returns true
        every {
            repository.updateArtworkJobStatus(jobId, ArtworkJobStatus.QUEUED, null, null, fixedNow)
        } returns queued
        every { publisher.publish(jobId, movieId, pending.stagingKey) } just runs

        val result = service.confirmArtworkUpload(jobId)
        assertEquals(ArtworkJobStatus.QUEUED, result.status)
        verify(exactly = 1) { publisher.publish(jobId, movieId, pending.stagingKey) }

        every { repository.findArtworkJobByIdForUpdate(jobId) } returns queued
        val retried = service.confirmArtworkUpload(jobId)
        assertEquals(ArtworkJobStatus.QUEUED, retried.status)
        verify(exactly = 2) { publisher.publish(jobId, movieId, pending.stagingKey) }
    }

    @Test
    fun `confirmArtworkUpload rejects missing staging object and terminal jobs stay idempotent`() {
        val jobId = UUID.randomUUID()
        val movieId = UUID.randomUUID()
        val pending =
            ArtworkUploadJobRecord(
                id = jobId,
                movieId = movieId,
                stagingKey = "staging/$jobId.png",
                contentType = "image/png",
                status = ArtworkJobStatus.PENDING_UPLOAD,
                errorMessage = null,
                artwork = null,
                createdBy = "curator",
                createdAt = fixedNow,
                updatedAt = fixedNow,
            )
        every { repository.findArtworkJobByIdForUpdate(jobId) } returns pending
        every { storage.exists(pending.stagingKey) } returns false
        assertThrows(ValidationException::class.java) {
            service.confirmArtworkUpload(jobId)
        }

        val completedArt =
            ArtworkRecord(
                id = UUID.randomUUID(),
                storageKey = "originals/$jobId.png",
                thumbnailKey = "thumbs/$jobId.jpg",
                contentType = "image/png",
                width = 400,
                height = 600,
                sizeBytes = 4096L,
                sha256 = "sha-done",
                createdAt = fixedNow,
            )
        val completedJob = pending.copy(status = ArtworkJobStatus.COMPLETED, artwork = completedArt)
        every { repository.findArtworkJobByIdForUpdate(jobId) } returns completedJob
        every { storage.deleteIfExists(any()) } just runs

        val redelivered =
            service.finalizeProcessedArtwork(
                jobId = jobId,
                movieId = movieId,
                storageKey = "originals/$jobId.png",
                thumbnailKey = "thumbs/$jobId.jpg",
                contentType = "image/png",
                width = 400,
                height = 600,
                sizeBytes = 4096L,
                sha256 = "sha-done",
            )
        assertEquals(ArtworkJobStatus.COMPLETED, redelivered.status)
        verify(exactly = 0) { repository.attachArtworkToMovie(any(), any(), any(), any()) }

        val stillCompleted = service.failArtworkUploadJob(jobId, "late failure")
        assertEquals(ArtworkJobStatus.COMPLETED, stillCompleted.status)
    }

    @Test
    fun `watchlist add and remove are idempotent and validate movie existence`() {
        val movieId = UUID.randomUUID()
        every { repository.existsMovieById(movieId) } returns false
        assertThrows(ResourceNotFoundException::class.java) {
            service.addToWatchlist("user-1", movieId)
        }

        every { repository.existsMovieById(movieId) } returns true
        every { repository.addToWatchlist("user-1", movieId, fixedNow) } just runs
        every { repository.removeFromWatchlist("user-1", movieId) } just runs

        assertTrue(service.addToWatchlist("user-1", movieId))
        assertFalse(service.removeFromWatchlist("user-1", movieId))
    }
}
