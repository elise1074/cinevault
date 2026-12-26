package com.cinevault.catalog.repository

import com.cinevault.catalog.domain.MovieCursorCodec
import com.cinevault.catalog.domain.MovieSortField
import com.cinevault.catalog.domain.PersonDiscipline
import com.cinevault.catalog.domain.PersonSortField
import com.cinevault.catalog.domain.SortDirection
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.simple.JdbcClient
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.postgresql.PostgreSQLContainer
import java.time.Instant
import java.util.UUID

@Testcontainers(disabledWithoutDocker = true)
class CatalogRepositoryIntegrationTest {
    companion object {
        @Container
        @JvmStatic
        val postgres: PostgreSQLContainer = PostgreSQLContainer("postgres:17-alpine")

        private lateinit var dataSource: HikariDataSource
        private lateinit var jdbcClient: JdbcClient
        private lateinit var repository: JdbcCatalogRepository

        @BeforeAll
        @JvmStatic
        fun setUpDatabase() {
            val config =
                HikariConfig().apply {
                    jdbcUrl = postgres.jdbcUrl
                    username = postgres.username
                    password = postgres.password
                    maximumPoolSize = 4
                }
            dataSource = HikariDataSource(config)
            Flyway
                .configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .load()
                .migrate()
            jdbcClient = JdbcClient.create(dataSource)
            repository = JdbcCatalogRepository(jdbcClient)
        }

        @AfterAll
        @JvmStatic
        fun tearDownDatabase() {
            if (::dataSource.isInitialized) {
                dataSource.close()
            }
        }
    }

    private val now = Instant.parse("2026-03-01T12:00:00Z")

    @BeforeEach
    fun cleanTables() {
        jdbcClient
            .sql("TRUNCATE TABLE user_watchlists, movie_credits, artwork_upload_jobs, movies, people, artworks CASCADE")
            .update()
    }

    @Test
    fun `searchMovies and searchPeople handle accent-insensitive and typo-tolerant queries`() {
        repository.insertMovie(
            id = UUID.randomUUID(),
            title = "Stillwater",
            synopsis = "A quiet coastal mystery.",
            releaseYear = 2024,
            runtimeMinutes = 112,
            genres = listOf("Drama", "Indie"),
            rating = 8.5,
            actor = "curator",
            now = now,
        )
        repository.insertPerson(
            id = UUID.randomUUID(),
            name = "Amélie Laurent",
            biography = "Cinematographer from Lyon.",
            birthYear = 1984,
            disciplines = listOf(PersonDiscipline.CREATOR),
            actor = "curator",
            now = now,
        )
        repository.insertPerson(
            id = UUID.randomUUID(),
            name = "Hannah Lin",
            biography = "Lead actress.",
            birthYear = 1990,
            disciplines = listOf(PersonDiscipline.CAST),
            actor = "curator",
            now = now,
        )

        val typoMovies = repository.searchMovies("Stilwater", 10)
        assertEquals(listOf("Stillwater"), typoMovies.map { it.title })

        val genreMovies = repository.searchMovies("Indie", 10)
        assertEquals(listOf("Stillwater"), genreMovies.map { it.title })

        val accentPeople = repository.searchPeople("Amelie", 10)
        assertEquals(listOf("Amélie Laurent"), accentPeople.map { it.name })

        // Trigram threshold (0.35) rejects unrelated shared last-name queries
        assertTrue(repository.searchPeople("jia lin", 10).isEmpty())
        assertTrue(repository.searchMovies("zzznomatch", 10).isEmpty())
    }

    @Test
    fun `listMovies keyset cursor paginates across tied sort values without duplicates`() {
        val ids =
            listOf(
                UUID.fromString("00000000-0000-0000-0000-000000000001"),
                UUID.fromString("00000000-0000-0000-0000-000000000002"),
                UUID.fromString("00000000-0000-0000-0000-000000000003"),
            )
        ids.forEachIndexed { idx, id ->
            repository.insertMovie(
                id = id,
                title = "Tied Year Film ${idx + 1}",
                synopsis = "Released the same year.",
                releaseYear = 2024,
                runtimeMinutes = 100,
                genres = listOf("Drama"),
                rating = 8.0,
                actor = "curator",
                now = now,
            )
        }

        val page1Raw =
            repository.listMovies(
                limitPlusOne = 3,
                cursor = null,
                genre = null,
                minYear = null,
                maxYear = null,
                sortField = MovieSortField.RELEASE_YEAR,
                direction = SortDirection.DESC,
            )
        assertEquals(3, page1Raw.size)
        val page1 = page1Raw.take(2)
        val cursor =
            MovieCursorCodec.decode(
                MovieCursorCodec.encode(page1.last(), MovieSortField.RELEASE_YEAR, SortDirection.DESC),
                MovieSortField.RELEASE_YEAR,
                SortDirection.DESC,
            )

        val page2 =
            repository.listMovies(
                limitPlusOne = 3,
                cursor = cursor,
                genre = null,
                minYear = null,
                maxYear = null,
                sortField = MovieSortField.RELEASE_YEAR,
                direction = SortDirection.DESC,
            )
        assertEquals(1, page2.size)
        assertEquals(ids.reversed(), (page1 + page2).map { it.id })
    }

    @Test
    fun `listMovies returns empty result and zero count when no records match`() {
        repository.insertMovie(
            id = UUID.randomUUID(),
            title = "Stillwater",
            synopsis = "A quiet coastal mystery.",
            releaseYear = 2024,
            runtimeMinutes = 112,
            genres = listOf("Drama"),
            rating = 8.5,
            actor = "curator",
            now = now,
        )

        val movies =
            repository.listMovies(
                limitPlusOne = 11,
                cursor = null,
                genre = "Western",
                minYear = null,
                maxYear = null,
                sortField = MovieSortField.UPDATED_AT,
                direction = SortDirection.DESC,
            )
        assertTrue(movies.isEmpty())
        assertEquals(0L, repository.countMovies(genre = "Western", minYear = null, maxYear = null))
    }

    @Test
    fun `updateMovie and deleteMovie reject stale expectedVersion`() {
        val id = UUID.randomUUID()
        val created =
            repository.insertMovie(
                id = id,
                title = "Original",
                synopsis = "First draft.",
                releaseYear = 2023,
                runtimeMinutes = 98,
                genres = listOf("Drama"),
                rating = 7.9,
                actor = "curator",
                now = now,
            )
        assertEquals(1, created.version)

        val updated =
            repository.updateMovie(
                id = id,
                title = "Revised",
                synopsis = "Second draft.",
                releaseYear = 2023,
                runtimeMinutes = 102,
                genres = listOf("Drama"),
                rating = 8.2,
                expectedVersion = 1,
                actor = "curator",
                now = now.plusSeconds(60),
            )
        assertNotNull(updated)
        assertEquals(2, updated!!.version)

        val staleUpdate =
            repository.updateMovie(
                id = id,
                title = "Stale",
                synopsis = "Should fail.",
                releaseYear = 2023,
                runtimeMinutes = 102,
                genres = listOf("Drama"),
                rating = 8.0,
                expectedVersion = 1,
                actor = "curator",
                now = now.plusSeconds(120),
            )
        assertNull(staleUpdate)
        assertEquals(0, repository.deleteMovie(id, expectedVersion = 1))
        assertEquals(1, repository.deleteMovie(id, expectedVersion = 2))
    }

    @Test
    fun `archivePerson hides archived talent from default listPeople and searchPeople`() {
        val activeId = UUID.randomUUID()
        val archivedId = UUID.randomUUID()
        repository.insertPerson(
            id = activeId,
            name = "Clara Sato",
            biography = "Director.",
            birthYear = 1982,
            disciplines = listOf(PersonDiscipline.CREATOR),
            actor = "curator",
            now = now,
        )
        repository.insertPerson(
            id = archivedId,
            name = "Clara Former",
            biography = "Archived credit.",
            birthYear = 1978,
            disciplines = listOf(PersonDiscipline.CAST),
            actor = "curator",
            now = now,
        )

        assertEquals(1, repository.archivePerson(archivedId, expectedVersion = 1, actor = "admin", now = now))

        val visible =
            repository.listPeople(
                limitPlusOne = 11,
                cursor = null,
                discipline = null,
                includeArchived = false,
                sortField = PersonSortField.NAME,
                direction = SortDirection.ASC,
            )
        assertEquals(listOf(activeId), visible.map { it.id })
        assertEquals(listOf(activeId), repository.searchPeople("Clara", 10).map { it.id })

        val all =
            repository.listPeople(
                limitPlusOne = 11,
                cursor = null,
                discipline = null,
                includeArchived = true,
                sortField = PersonSortField.NAME,
                direction = SortDirection.ASC,
            )
        assertEquals(setOf(activeId, archivedId), all.map { it.id }.toSet())
    }
}
