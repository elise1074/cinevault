package com.cinevault.catalog.repository

import com.cinevault.catalog.domain.ArtworkJobStatus
import com.cinevault.catalog.domain.ArtworkRecord
import com.cinevault.catalog.domain.ArtworkUploadJobRecord
import com.cinevault.catalog.domain.CreditRole
import com.cinevault.catalog.domain.FilmographyEntryRecord
import com.cinevault.catalog.domain.MovieCreditRecord
import com.cinevault.catalog.domain.MovieCursor
import com.cinevault.catalog.domain.MovieRecord
import com.cinevault.catalog.domain.MovieSortField
import com.cinevault.catalog.domain.PersonCursor
import com.cinevault.catalog.domain.PersonDiscipline
import com.cinevault.catalog.domain.PersonRecord
import com.cinevault.catalog.domain.PersonSortField
import com.cinevault.catalog.domain.SortDirection
import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

interface CatalogRepository {
    // Movies
    fun listMovies(
        limitPlusOne: Int,
        cursor: MovieCursor?,
        genre: String?,
        minYear: Int?,
        maxYear: Int?,
        sortField: MovieSortField,
        direction: SortDirection,
    ): List<MovieRecord>

    fun countMovies(
        genre: String?,
        minYear: Int?,
        maxYear: Int?,
    ): Long

    fun findMovieById(id: UUID): MovieRecord?

    fun existsMovieById(id: UUID): Boolean

    fun lockMovieForNoKeyUpdate(id: UUID): Boolean

    fun insertMovie(
        id: UUID,
        title: String,
        synopsis: String,
        releaseYear: Int,
        runtimeMinutes: Int,
        genres: List<String>,
        rating: Double?,
        actor: String,
        now: Instant,
    ): MovieRecord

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
        now: Instant,
    ): MovieRecord?

    fun deleteMovie(
        id: UUID,
        expectedVersion: Int,
    ): Int

    fun searchMovies(
        query: String,
        limit: Int,
    ): List<MovieRecord>

    // People
    fun listPeople(
        limitPlusOne: Int,
        cursor: PersonCursor?,
        discipline: PersonDiscipline?,
        includeArchived: Boolean,
        sortField: PersonSortField,
        direction: SortDirection,
    ): List<PersonRecord>

    fun countPeople(
        discipline: PersonDiscipline?,
        includeArchived: Boolean,
    ): Long

    fun findPersonById(id: UUID): PersonRecord?

    fun findPersonByIdForUpdate(id: UUID): PersonRecord?

    fun existsPersonById(id: UUID): Boolean

    fun lockActivePeopleForShare(ids: Collection<UUID>): List<PersonRecord>

    fun searchPeople(
        query: String,
        limit: Int,
    ): List<PersonRecord>

    fun insertPerson(
        id: UUID,
        name: String,
        biography: String,
        birthYear: Int?,
        disciplines: List<PersonDiscipline>,
        actor: String,
        now: Instant,
    ): PersonRecord

    fun updatePerson(
        id: UUID,
        name: String,
        biography: String,
        birthYear: Int?,
        disciplines: List<PersonDiscipline>,
        expectedVersion: Int,
        actor: String,
        now: Instant,
    ): PersonRecord?

    fun archivePerson(
        id: UUID,
        expectedVersion: Int,
        actor: String,
        now: Instant,
    ): Int

    // Credits & filmography
    fun insertCredit(
        id: UUID,
        movieId: UUID,
        person: PersonRecord,
        role: CreditRole,
        characterName: String,
        billingOrder: Int,
    ): MovieCreditRecord

    fun insertSeedCredit(
        id: UUID,
        movieId: UUID,
        personId: UUID,
        role: CreditRole,
        characterName: String,
        billingOrder: Int,
    )

    fun deleteCredit(
        movieId: UUID,
        creditId: UUID,
    ): Int

    fun findCreditsByMovieIds(movieIds: Collection<UUID>): List<MovieCreditRecord>

    fun findFilmographyByPersonIds(personIds: Collection<UUID>): Map<UUID, List<FilmographyEntryRecord>>

    fun findReferencingMovieTitles(personId: UUID): List<String>

    fun detachCreditsForPerson(personId: UUID): Int

    // Artwork & jobs
    fun findArtworkBySha256(sha256: String): ArtworkRecord?

    fun insertArtwork(record: ArtworkRecord): ArtworkRecord

    fun attachArtworkToMovie(
        movieId: UUID,
        artworkId: UUID,
        actor: String,
        now: Instant,
    ): Int

    fun countMoviesUsingArtwork(artworkId: UUID): Long

    fun deleteArtwork(artworkId: UUID): Int

    fun insertArtworkJob(
        id: UUID,
        movieId: UUID,
        stagingKey: String,
        contentType: String,
        sizeBytes: Long,
        status: ArtworkJobStatus,
        actor: String,
        now: Instant,
    )

    fun findArtworkJobById(jobId: UUID): ArtworkUploadJobRecord?

    fun findArtworkJobByIdForUpdate(jobId: UUID): ArtworkUploadJobRecord?

    fun updateArtworkJobStatus(
        jobId: UUID,
        status: ArtworkJobStatus,
        errorMessage: String?,
        artworkId: UUID?,
        now: Instant,
    ): ArtworkUploadJobRecord?

    // Watchlist
    fun listWatchlistMovies(
        userId: String,
        limit: Int,
    ): List<MovieRecord>

    fun findWatchlistedMovieIds(
        userId: String,
        movieIds: Collection<UUID>,
    ): Set<UUID>

    fun addToWatchlist(
        userId: String,
        movieId: UUID,
        now: Instant,
    )

    fun removeFromWatchlist(
        userId: String,
        movieId: UUID,
    )
}

@Repository
class JdbcCatalogRepository(
    private val jdbcClient: JdbcClient,
) : CatalogRepository {
    private val personRowMapper =
        RowMapper<PersonRecord> { rs: ResultSet, _: Int ->
            mapPerson(rs, prefix = "")
        }

    private val movieRowMapper =
        RowMapper<MovieRecord> { rs: ResultSet, _: Int ->
            val genres = (rs.getArray("genres").array as Array<*>).map { it.toString() }
            val ratingObj = rs.getObject("rating") as Number?
            val artworkId = rs.getObject("artwork_id", UUID::class.java)
            val artwork =
                if (artworkId != null) {
                    ArtworkRecord(
                        id = artworkId,
                        storageKey = rs.getString("art_storage_key"),
                        thumbnailKey = rs.getString("art_thumbnail_key"),
                        contentType = rs.getString("art_content_type"),
                        width = rs.getInt("art_width"),
                        height = rs.getInt("art_height"),
                        sizeBytes = rs.getLong("art_size_bytes"),
                        sha256 = rs.getString("art_sha256"),
                        createdAt = rs.getTimestamp("art_created_at").toInstant(),
                    )
                } else {
                    null
                }
            MovieRecord(
                id = rs.getObject("id", UUID::class.java),
                title = rs.getString("title"),
                titleNormalized = rs.getString("title_normalized"),
                synopsis = rs.getString("synopsis"),
                releaseYear = rs.getInt("release_year"),
                runtimeMinutes = rs.getInt("runtime_minutes"),
                genres = genres,
                rating = ratingObj?.toDouble(),
                artwork = artwork,
                version = rs.getInt("version"),
                createdBy = rs.getString("created_by"),
                updatedBy = rs.getString("updated_by"),
                createdAt = rs.getTimestamp("created_at").toInstant(),
                updatedAt = rs.getTimestamp("updated_at").toInstant(),
            )
        }

    private val artworkRowMapper =
        RowMapper<ArtworkRecord> { rs: ResultSet, _: Int ->
            ArtworkRecord(
                id = rs.getObject("id", UUID::class.java),
                storageKey = rs.getString("storage_key"),
                thumbnailKey = rs.getString("thumbnail_key"),
                contentType = rs.getString("content_type"),
                width = rs.getInt("width"),
                height = rs.getInt("height"),
                sizeBytes = rs.getLong("size_bytes"),
                sha256 = rs.getString("sha256"),
                createdAt = rs.getTimestamp("created_at").toInstant(),
            )
        }

    private val jobRowMapper =
        RowMapper<ArtworkUploadJobRecord> { rs: ResultSet, _: Int ->
            val artworkId = rs.getObject("artwork_id", UUID::class.java)
            val artwork =
                if (artworkId != null) {
                    ArtworkRecord(
                        id = artworkId,
                        storageKey = rs.getString("art_storage_key"),
                        thumbnailKey = rs.getString("art_thumbnail_key"),
                        contentType = rs.getString("art_content_type"),
                        width = rs.getInt("art_width"),
                        height = rs.getInt("art_height"),
                        sizeBytes = rs.getLong("art_size_bytes"),
                        sha256 = rs.getString("art_sha256"),
                        createdAt = rs.getTimestamp("art_created_at").toInstant(),
                    )
                } else {
                    null
                }
            ArtworkUploadJobRecord(
                id = rs.getObject("id", UUID::class.java),
                movieId = rs.getObject("movie_id", UUID::class.java),
                stagingKey = rs.getString("staging_key"),
                contentType = rs.getString("content_type"),
                status = ArtworkJobStatus.valueOf(rs.getString("status")),
                errorMessage = rs.getString("error_message"),
                artwork = artwork,
                createdBy = rs.getString("created_by"),
                createdAt = rs.getTimestamp("created_at").toInstant(),
                updatedAt = rs.getTimestamp("updated_at").toInstant(),
            )
        }

    private val creditRowMapper =
        RowMapper<MovieCreditRecord> { rs: ResultSet, _: Int ->
            val person = mapPerson(rs, prefix = "p_")
            MovieCreditRecord(
                id = rs.getObject("id", UUID::class.java),
                movieId = rs.getObject("movie_id", UUID::class.java),
                personId = rs.getObject("person_id", UUID::class.java),
                role = CreditRole.valueOf(rs.getString("role")),
                characterName = rs.getString("character_name"),
                billingOrder = rs.getInt("billing_order"),
                person = person,
            )
        }

    private fun mapPerson(
        rs: ResultSet,
        prefix: String,
    ): PersonRecord {
        val rawDisciplines =
            (rs.getArray("${prefix}disciplines").array as Array<*>).map {
                PersonDiscipline.valueOf(it.toString())
            }
        val birthYearObj = rs.getObject("${prefix}birth_year") as Number?
        return PersonRecord(
            id = rs.getObject("${prefix}id", UUID::class.java),
            name = rs.getString("${prefix}name"),
            nameNormalized = rs.getString("${prefix}name_normalized"),
            biography = rs.getString("${prefix}biography"),
            birthYear = birthYearObj?.toInt(),
            disciplines = rawDisciplines,
            archived = rs.getBoolean("${prefix}archived"),
            version = rs.getInt("${prefix}version"),
            createdBy = rs.getString("${prefix}created_by"),
            updatedBy = rs.getString("${prefix}updated_by"),
            createdAt = rs.getTimestamp("${prefix}created_at").toInstant(),
            updatedAt = rs.getTimestamp("${prefix}updated_at").toInstant(),
        )
    }

    private val selectMovieColumns =
        """
        SELECT m.id, m.title, m.title_normalized, m.synopsis, m.release_year,
               m.runtime_minutes, m.genres, m.rating, m.artwork_id,
               m.version, m.created_by, m.updated_by, m.created_at, m.updated_at,
               a.storage_key AS art_storage_key,
               a.thumbnail_key AS art_thumbnail_key,
               a.content_type AS art_content_type,
               a.width AS art_width,
               a.height AS art_height,
               a.size_bytes AS art_size_bytes,
               a.sha256 AS art_sha256,
               a.created_at AS art_created_at
        FROM movies m
        LEFT JOIN artworks a ON a.id = m.artwork_id
        """.trimIndent()

    private val selectPersonColumns =
        """
        SELECT id, name, name_normalized, biography, birth_year, disciplines,
               archived, version, created_by, updated_by, created_at, updated_at
        FROM people
        """.trimIndent()

    // ---- Movies ----

    override fun listMovies(
        limitPlusOne: Int,
        cursor: MovieCursor?,
        genre: String?,
        minYear: Int?,
        maxYear: Int?,
        sortField: MovieSortField,
        direction: SortDirection,
    ): List<MovieRecord> {
        val conditions = mutableListOf<String>()
        val params = mutableMapOf<String, Any>()

        if (!genre.isNullOrBlank()) {
            conditions.add(":genre = ANY(m.genres)")
            params["genre"] = genre.trim()
        }
        if (minYear != null) {
            conditions.add("m.release_year >= :minYear")
            params["minYear"] = minYear
        }
        if (maxYear != null) {
            conditions.add("m.release_year <= :maxYear")
            params["maxYear"] = maxYear
        }

        val cmp = if (direction == SortDirection.ASC) ">" else "<"
        if (cursor != null) {
            when (sortField) {
                MovieSortField.RELEASE_YEAR -> {
                    conditions.add("(m.release_year, m.id) $cmp (:cursorYear, :cursorId)")
                    params["cursorYear"] = requireNotNull(cursor.releaseYear)
                    params["cursorId"] = cursor.id
                }
                MovieSortField.TITLE -> {
                    conditions.add("(m.title_normalized, m.id) $cmp (:cursorTitle, :cursorId)")
                    params["cursorTitle"] = requireNotNull(cursor.titleNormalized)
                    params["cursorId"] = cursor.id
                }
                MovieSortField.RATING -> {
                    conditions.add("(COALESCE(m.rating, -1.0), m.id) $cmp (:cursorRating, :cursorId)")
                    params["cursorRating"] = requireNotNull(cursor.rating)
                    params["cursorId"] = cursor.id
                }
                MovieSortField.UPDATED_AT -> {
                    conditions.add("(m.updated_at, m.id) $cmp (:cursorUpdatedAt, :cursorId)")
                    params["cursorUpdatedAt"] = Timestamp.from(requireNotNull(cursor.updatedAt))
                    params["cursorId"] = cursor.id
                }
            }
        }

        val whereClause = if (conditions.isEmpty()) "" else "WHERE ${conditions.joinToString(" AND ")}"
        val dirSql = if (direction == SortDirection.ASC) "ASC" else "DESC"
        val orderBy =
            when (sortField) {
                MovieSortField.RELEASE_YEAR -> "ORDER BY m.release_year $dirSql, m.id $dirSql"
                MovieSortField.TITLE -> "ORDER BY m.title_normalized $dirSql, m.id $dirSql"
                MovieSortField.RATING -> "ORDER BY COALESCE(m.rating, -1.0) $dirSql, m.id $dirSql"
                MovieSortField.UPDATED_AT -> "ORDER BY m.updated_at $dirSql, m.id $dirSql"
            }

        params["limit"] = limitPlusOne
        val sql =
            """
            $selectMovieColumns
            $whereClause
            $orderBy
            LIMIT :limit
            """.trimIndent()
        var spec = jdbcClient.sql(sql)
        params.forEach { (k, v) -> spec = spec.param(k, v) }
        return spec.query(movieRowMapper).list()
    }

    override fun countMovies(
        genre: String?,
        minYear: Int?,
        maxYear: Int?,
    ): Long {
        val conditions = mutableListOf<String>()
        val params = mutableMapOf<String, Any>()
        if (!genre.isNullOrBlank()) {
            conditions.add(":genre = ANY(genres)")
            params["genre"] = genre.trim()
        }
        if (minYear != null) {
            conditions.add("release_year >= :minYear")
            params["minYear"] = minYear
        }
        if (maxYear != null) {
            conditions.add("release_year <= :maxYear")
            params["maxYear"] = maxYear
        }
        val whereClause = if (conditions.isEmpty()) "" else "WHERE ${conditions.joinToString(" AND ")}"
        var spec = jdbcClient.sql("SELECT COUNT(*) FROM movies $whereClause")
        params.forEach { (k, v) -> spec = spec.param(k, v) }
        return spec.query(Long::class.java).single()
    }

    override fun findMovieById(id: UUID): MovieRecord? =
        jdbcClient
            .sql("$selectMovieColumns WHERE m.id = :id")
            .param("id", id)
            .query(movieRowMapper)
            .optional()
            .orElse(null)

    override fun existsMovieById(id: UUID): Boolean =
        jdbcClient
            .sql("SELECT EXISTS(SELECT 1 FROM movies WHERE id = :id)")
            .param("id", id)
            .query(Boolean::class.java)
            .single()

    override fun lockMovieForNoKeyUpdate(id: UUID): Boolean =
        jdbcClient
            .sql("SELECT id FROM movies WHERE id = :id FOR NO KEY UPDATE")
            .param("id", id)
            .query(UUID::class.java)
            .optional()
            .isPresent

    override fun insertMovie(
        id: UUID,
        title: String,
        synopsis: String,
        releaseYear: Int,
        runtimeMinutes: Int,
        genres: List<String>,
        rating: Double?,
        actor: String,
        now: Instant,
    ): MovieRecord {
        jdbcClient
            .sql(
                """
                INSERT INTO movies (
                    id, title, synopsis, release_year, runtime_minutes, genres, rating,
                    version, created_by, updated_by, created_at, updated_at
                )
                VALUES (
                    :id, :title, :synopsis, :releaseYear, :runtimeMinutes, :genres, :rating,
                    1, :actor, :actor, :now, :now
                )
                """.trimIndent(),
            ).param("id", id)
            .param("title", title)
            .param("synopsis", synopsis)
            .param("releaseYear", releaseYear)
            .param("runtimeMinutes", runtimeMinutes)
            .param("genres", genres.toTypedArray())
            .param("rating", rating)
            .param("actor", actor)
            .param("now", Timestamp.from(now))
            .update()
        return requireNotNull(findMovieById(id))
    }

    override fun updateMovie(
        id: UUID,
        title: String,
        synopsis: String,
        releaseYear: Int,
        runtimeMinutes: Int,
        genres: List<String>,
        rating: Double?,
        expectedVersion: Int,
        actor: String,
        now: Instant,
    ): MovieRecord? {
        val rows =
            jdbcClient
                .sql(
                    """
                    UPDATE movies
                    SET title = :title,
                        synopsis = :synopsis,
                        release_year = :releaseYear,
                        runtime_minutes = :runtimeMinutes,
                        genres = :genres,
                        rating = :rating,
                        version = version + 1,
                        updated_by = :actor,
                        updated_at = :now
                    WHERE id = :id AND version = :expectedVersion
                    """.trimIndent(),
                ).param("id", id)
                .param("title", title)
                .param("synopsis", synopsis)
                .param("releaseYear", releaseYear)
                .param("runtimeMinutes", runtimeMinutes)
                .param("genres", genres.toTypedArray())
                .param("rating", rating)
                .param("expectedVersion", expectedVersion)
                .param("actor", actor)
                .param("now", Timestamp.from(now))
                .update()
        return if (rows == 1) findMovieById(id) else null
    }

    override fun deleteMovie(
        id: UUID,
        expectedVersion: Int,
    ): Int =
        jdbcClient
            .sql("DELETE FROM movies WHERE id = :id AND version = :expectedVersion")
            .param("id", id)
            .param("expectedVersion", expectedVersion)
            .update()

    override fun searchMovies(
        query: String,
        limit: Int,
    ): List<MovieRecord> {
        val escaped = escapeLike(query)
        return jdbcClient
            .sql(
                """
                WITH q AS (SELECT lower(immutable_unaccent(:rawQuery)) AS norm)
                $selectMovieColumns, q
                WHERE m.title_normalized = q.norm
                   OR m.title_normalized LIKE lower(immutable_unaccent(:prefixPattern)) ESCAPE '\'
                   OR m.title_normalized LIKE lower(immutable_unaccent(:containsPattern)) ESCAPE '\'
                   OR (length(q.norm) >= 3 AND similarity(m.title_normalized, q.norm) >= 0.35)
                   OR to_tsvector('simple', immutable_unaccent(m.synopsis)) @@ websearch_to_tsquery('simple', immutable_unaccent(:rawQuery))
                   OR EXISTS (
                       SELECT 1 FROM unnest(m.genres) AS g
                       WHERE lower(immutable_unaccent(g)) LIKE lower(immutable_unaccent(:containsPattern)) ESCAPE '\'
                   )
                ORDER BY
                    CASE
                        WHEN m.title_normalized = q.norm THEN 0
                        WHEN m.title_normalized LIKE lower(immutable_unaccent(:prefixPattern)) ESCAPE '\' THEN 1
                        WHEN m.title_normalized LIKE lower(immutable_unaccent(:containsPattern)) ESCAPE '\' THEN 2
                        ELSE 3
                    END ASC,
                    similarity(m.title_normalized, q.norm) DESC,
                    m.release_year DESC,
                    m.id ASC
                LIMIT :limit
                """.trimIndent(),
            ).param("rawQuery", query)
            .param("prefixPattern", "$escaped%")
            .param("containsPattern", "%$escaped%")
            .param("limit", limit)
            .query(movieRowMapper)
            .list()
    }

    // ---- People ----

    override fun listPeople(
        limitPlusOne: Int,
        cursor: PersonCursor?,
        discipline: PersonDiscipline?,
        includeArchived: Boolean,
        sortField: PersonSortField,
        direction: SortDirection,
    ): List<PersonRecord> {
        val conditions = mutableListOf<String>()
        val params = mutableMapOf<String, Any>()

        if (!includeArchived) {
            conditions.add("archived = FALSE")
        }
        if (discipline != null) {
            conditions.add(":discipline = ANY(disciplines)")
            params["discipline"] = discipline.name
        }

        val cmp = if (direction == SortDirection.ASC) ">" else "<"
        if (cursor != null) {
            when (sortField) {
                PersonSortField.NAME -> {
                    conditions.add("(name_normalized, id) $cmp (:cursorName, :cursorId)")
                    params["cursorName"] = requireNotNull(cursor.nameNormalized)
                    params["cursorId"] = cursor.id
                }
                PersonSortField.UPDATED_AT -> {
                    conditions.add("(updated_at, id) $cmp (:cursorUpdatedAt, :cursorId)")
                    params["cursorUpdatedAt"] = Timestamp.from(requireNotNull(cursor.updatedAt))
                    params["cursorId"] = cursor.id
                }
            }
        }

        val whereClause = if (conditions.isEmpty()) "" else "WHERE ${conditions.joinToString(" AND ")}"
        val dirSql = if (direction == SortDirection.ASC) "ASC" else "DESC"
        val orderBy =
            when (sortField) {
                PersonSortField.NAME -> "ORDER BY name_normalized $dirSql, id $dirSql"
                PersonSortField.UPDATED_AT -> "ORDER BY updated_at $dirSql, id $dirSql"
            }

        params["limit"] = limitPlusOne
        val sql =
            """
            $selectPersonColumns
            $whereClause
            $orderBy
            LIMIT :limit
            """.trimIndent()
        var spec = jdbcClient.sql(sql)
        params.forEach { (k, v) -> spec = spec.param(k, v) }
        return spec.query(personRowMapper).list()
    }

    override fun countPeople(
        discipline: PersonDiscipline?,
        includeArchived: Boolean,
    ): Long {
        val conditions = mutableListOf<String>()
        val params = mutableMapOf<String, Any>()
        if (!includeArchived) {
            conditions.add("archived = FALSE")
        }
        if (discipline != null) {
            conditions.add(":discipline = ANY(disciplines)")
            params["discipline"] = discipline.name
        }
        val whereClause = if (conditions.isEmpty()) "" else "WHERE ${conditions.joinToString(" AND ")}"
        var spec = jdbcClient.sql("SELECT COUNT(*) FROM people $whereClause")
        params.forEach { (k, v) -> spec = spec.param(k, v) }
        return spec.query(Long::class.java).single()
    }

    override fun findPersonById(id: UUID): PersonRecord? =
        jdbcClient
            .sql("$selectPersonColumns WHERE id = :id")
            .param("id", id)
            .query(personRowMapper)
            .optional()
            .orElse(null)

    override fun findPersonByIdForUpdate(id: UUID): PersonRecord? =
        jdbcClient
            .sql("$selectPersonColumns WHERE id = :id FOR UPDATE")
            .param("id", id)
            .query(personRowMapper)
            .optional()
            .orElse(null)

    override fun existsPersonById(id: UUID): Boolean =
        jdbcClient
            .sql("SELECT EXISTS(SELECT 1 FROM people WHERE id = :id)")
            .param("id", id)
            .query(Boolean::class.java)
            .single()

    override fun lockActivePeopleForShare(ids: Collection<UUID>): List<PersonRecord> {
        if (ids.isEmpty()) return emptyList()
        return jdbcClient
            .sql(
                """
                $selectPersonColumns
                WHERE id = ANY(:ids)
                  AND archived = FALSE
                ORDER BY id ASC
                FOR SHARE
                """.trimIndent(),
            ).param("ids", ids.toTypedArray())
            .query(personRowMapper)
            .list()
    }

    override fun searchPeople(
        query: String,
        limit: Int,
    ): List<PersonRecord> {
        val escaped = escapeLike(query)
        return jdbcClient
            .sql(
                """
                WITH q AS (SELECT lower(immutable_unaccent(:rawQuery)) AS norm)
                SELECT p.id, p.name, p.name_normalized, p.biography, p.birth_year, p.disciplines,
                       p.archived, p.version, p.created_by, p.updated_by, p.created_at, p.updated_at
                FROM people p, q
                WHERE p.archived = FALSE
                  AND (
                      p.name_normalized = q.norm
                      OR p.name_normalized LIKE lower(immutable_unaccent(:prefixPattern)) ESCAPE '\'
                      OR p.name_normalized LIKE lower(immutable_unaccent(:containsPattern)) ESCAPE '\'
                      OR (length(q.norm) >= 3 AND similarity(p.name_normalized, q.norm) >= 0.35)
                  )
                ORDER BY
                    CASE
                        WHEN p.name_normalized = q.norm THEN 0
                        WHEN p.name_normalized LIKE lower(immutable_unaccent(:prefixPattern)) ESCAPE '\' THEN 1
                        WHEN p.name_normalized LIKE lower(immutable_unaccent(:containsPattern)) ESCAPE '\' THEN 2
                        ELSE 3
                    END ASC,
                    similarity(p.name_normalized, q.norm) DESC,
                    p.name_normalized ASC,
                    p.id ASC
                LIMIT :limit
                """.trimIndent(),
            ).param("rawQuery", query)
            .param("prefixPattern", "$escaped%")
            .param("containsPattern", "%$escaped%")
            .param("limit", limit)
            .query(personRowMapper)
            .list()
    }

    override fun insertPerson(
        id: UUID,
        name: String,
        biography: String,
        birthYear: Int?,
        disciplines: List<PersonDiscipline>,
        actor: String,
        now: Instant,
    ): PersonRecord =
        jdbcClient
            .sql(
                """
                INSERT INTO people (
                    id, name, biography, birth_year, disciplines,
                    archived, version, created_by, updated_by, created_at, updated_at
                )
                VALUES (
                    :id, :name, :biography, :birthYear, :disciplines,
                    FALSE, 1, :actor, :actor, :now, :now
                )
                RETURNING id, name, name_normalized, biography, birth_year, disciplines,
                          archived, version, created_by, updated_by, created_at, updated_at
                """.trimIndent(),
            ).param("id", id)
            .param("name", name)
            .param("biography", biography)
            .param("birthYear", birthYear)
            .param("disciplines", disciplines.map { it.name }.toTypedArray())
            .param("actor", actor)
            .param("now", Timestamp.from(now))
            .query(personRowMapper)
            .single()

    override fun updatePerson(
        id: UUID,
        name: String,
        biography: String,
        birthYear: Int?,
        disciplines: List<PersonDiscipline>,
        expectedVersion: Int,
        actor: String,
        now: Instant,
    ): PersonRecord? =
        jdbcClient
            .sql(
                """
                UPDATE people
                SET name = :name,
                    biography = :biography,
                    birth_year = :birthYear,
                    disciplines = :disciplines,
                    version = version + 1,
                    updated_by = :actor,
                    updated_at = :now
                WHERE id = :id
                  AND version = :expectedVersion
                  AND archived = FALSE
                RETURNING id, name, name_normalized, biography, birth_year, disciplines,
                          archived, version, created_by, updated_by, created_at, updated_at
                """.trimIndent(),
            ).param("id", id)
            .param("name", name)
            .param("biography", biography)
            .param("birthYear", birthYear)
            .param("disciplines", disciplines.map { it.name }.toTypedArray())
            .param("expectedVersion", expectedVersion)
            .param("actor", actor)
            .param("now", Timestamp.from(now))
            .query(personRowMapper)
            .optional()
            .orElse(null)

    override fun archivePerson(
        id: UUID,
        expectedVersion: Int,
        actor: String,
        now: Instant,
    ): Int =
        jdbcClient
            .sql(
                """
                UPDATE people
                SET archived = TRUE,
                    version = version + 1,
                    updated_by = :actor,
                    updated_at = :now
                WHERE id = :id
                  AND version = :expectedVersion
                  AND archived = FALSE
                """.trimIndent(),
            ).param("id", id)
            .param("expectedVersion", expectedVersion)
            .param("actor", actor)
            .param("now", Timestamp.from(now))
            .update()

    // ---- Credits & Filmography ----

    override fun insertCredit(
        id: UUID,
        movieId: UUID,
        person: PersonRecord,
        role: CreditRole,
        characterName: String,
        billingOrder: Int,
    ): MovieCreditRecord {
        insertSeedCredit(id, movieId, person.id, role, characterName, billingOrder)
        return MovieCreditRecord(id, movieId, person.id, role, characterName, billingOrder, person)
    }

    override fun insertSeedCredit(
        id: UUID,
        movieId: UUID,
        personId: UUID,
        role: CreditRole,
        characterName: String,
        billingOrder: Int,
    ) {
        jdbcClient
            .sql(
                """
                INSERT INTO movie_credits (id, movie_id, person_id, role, character_name, billing_order)
                VALUES (:id, :movieId, :personId, :role, :characterName, :billingOrder)
                """.trimIndent(),
            ).param("id", id)
            .param("movieId", movieId)
            .param("personId", personId)
            .param("role", role.name)
            .param("characterName", characterName)
            .param("billingOrder", billingOrder)
            .update()
    }

    override fun deleteCredit(
        movieId: UUID,
        creditId: UUID,
    ): Int =
        jdbcClient
            .sql("DELETE FROM movie_credits WHERE id = :creditId AND movie_id = :movieId")
            .param("creditId", creditId)
            .param("movieId", movieId)
            .update()

    override fun findCreditsByMovieIds(movieIds: Collection<UUID>): List<MovieCreditRecord> {
        if (movieIds.isEmpty()) return emptyList()
        return jdbcClient
            .sql(
                """
                SELECT c.id, c.movie_id, c.person_id, c.role, c.character_name, c.billing_order,
                       p.id AS p_id,
                       p.name AS p_name,
                       p.name_normalized AS p_name_normalized,
                       p.biography AS p_biography,
                       p.birth_year AS p_birth_year,
                       p.disciplines AS p_disciplines,
                       p.archived AS p_archived,
                       p.version AS p_version,
                       p.created_by AS p_created_by,
                       p.updated_by AS p_updated_by,
                       p.created_at AS p_created_at,
                       p.updated_at AS p_updated_at
                FROM movie_credits c
                JOIN people p ON p.id = c.person_id
                WHERE c.movie_id = ANY(:movieIds)
                ORDER BY c.billing_order ASC, c.id ASC
                """.trimIndent(),
            ).param("movieIds", movieIds.toTypedArray())
            .query(creditRowMapper)
            .list()
    }

    override fun findFilmographyByPersonIds(personIds: Collection<UUID>): Map<UUID, List<FilmographyEntryRecord>> {
        if (personIds.isEmpty()) return emptyMap()
        val pairs =
            jdbcClient
                .sql(
                    """
                    SELECT c.person_id, m.id AS movie_id, m.title AS movie_title, m.release_year,
                           a.thumbnail_key AS artwork_thumbnail_key, c.role, c.character_name
                    FROM movie_credits c
                    JOIN movies m ON m.id = c.movie_id
                    LEFT JOIN artworks a ON a.id = m.artwork_id
                    WHERE c.person_id = ANY(:personIds)
                    ORDER BY m.release_year DESC, m.title_normalized ASC
                    """.trimIndent(),
                ).param("personIds", personIds.toTypedArray())
                .query { rs, _ ->
                    rs.getObject("person_id", UUID::class.java) to
                        FilmographyEntryRecord(
                            movieId = rs.getObject("movie_id", UUID::class.java),
                            movieTitle = rs.getString("movie_title"),
                            releaseYear = rs.getInt("release_year"),
                            artworkThumbnailKey = rs.getString("artwork_thumbnail_key"),
                            role = CreditRole.valueOf(rs.getString("role")),
                            characterName = rs.getString("character_name"),
                        )
                }.list()
        return pairs.groupBy({ it.first }, { it.second })
    }

    override fun findReferencingMovieTitles(personId: UUID): List<String> =
        jdbcClient
            .sql(
                """
                SELECT title
                FROM (
                    SELECT DISTINCT m.id, m.title
                    FROM movie_credits c
                    JOIN movies m ON m.id = c.movie_id
                    WHERE c.person_id = :personId
                ) refs
                ORDER BY title ASC, id ASC
                """.trimIndent(),
            ).param("personId", personId)
            .query(String::class.java)
            .list()
            .filterNotNull()

    override fun detachCreditsForPerson(personId: UUID): Int =
        jdbcClient
            .sql("DELETE FROM movie_credits WHERE person_id = :personId")
            .param("personId", personId)
            .update()

    // ---- Artwork & Upload Jobs ----

    override fun findArtworkBySha256(sha256: String): ArtworkRecord? =
        jdbcClient
            .sql(
                """
                SELECT id, storage_key, thumbnail_key, content_type, width, height, size_bytes, sha256, created_at
                FROM artworks
                WHERE sha256 = :sha256
                """.trimIndent(),
            ).param("sha256", sha256)
            .query(artworkRowMapper)
            .optional()
            .orElse(null)

    override fun insertArtwork(record: ArtworkRecord): ArtworkRecord {
        val inserted =
            jdbcClient
                .sql(
                    """
                    INSERT INTO artworks (
                        id, storage_key, thumbnail_key, content_type, width, height, size_bytes, sha256, created_at
                    )
                    VALUES (
                        :id, :storageKey, :thumbnailKey, :contentType, :width, :height, :sizeBytes, :sha256, :createdAt
                    )
                    ON CONFLICT (sha256) DO NOTHING
                    """.trimIndent(),
                ).param("id", record.id)
                .param("storageKey", record.storageKey)
                .param("thumbnailKey", record.thumbnailKey)
                .param("contentType", record.contentType)
                .param("width", record.width)
                .param("height", record.height)
                .param("sizeBytes", record.sizeBytes)
                .param("sha256", record.sha256)
                .param("createdAt", Timestamp.from(record.createdAt))
                .update()
        return if (inserted == 1) record else requireNotNull(findArtworkBySha256(record.sha256))
    }

    override fun attachArtworkToMovie(
        movieId: UUID,
        artworkId: UUID,
        actor: String,
        now: Instant,
    ): Int =
        jdbcClient
            .sql(
                """
                UPDATE movies
                SET artwork_id = :artworkId,
                    version = version + 1,
                    updated_by = :actor,
                    updated_at = :now
                WHERE id = :movieId
                """.trimIndent(),
            ).param("movieId", movieId)
            .param("artworkId", artworkId)
            .param("actor", actor)
            .param("now", Timestamp.from(now))
            .update()

    override fun countMoviesUsingArtwork(artworkId: UUID): Long =
        jdbcClient
            .sql("SELECT COUNT(*) FROM movies WHERE artwork_id = :artworkId")
            .param("artworkId", artworkId)
            .query(Long::class.java)
            .single()

    override fun deleteArtwork(artworkId: UUID): Int =
        jdbcClient
            .sql("DELETE FROM artworks WHERE id = :artworkId")
            .param("artworkId", artworkId)
            .update()

    override fun insertArtworkJob(
        id: UUID,
        movieId: UUID,
        stagingKey: String,
        contentType: String,
        sizeBytes: Long,
        status: ArtworkJobStatus,
        actor: String,
        now: Instant,
    ) {
        jdbcClient
            .sql(
                """
                INSERT INTO artwork_upload_jobs (
                    id, movie_id, staging_key, content_type, size_bytes, status,
                    created_by, created_at, updated_at
                )
                VALUES (
                    :id, :movieId, :stagingKey, :contentType, :sizeBytes, :status,
                    :actor, :now, :now
                )
                """.trimIndent(),
            ).param("id", id)
            .param("movieId", movieId)
            .param("stagingKey", stagingKey)
            .param("contentType", contentType)
            .param("sizeBytes", sizeBytes)
            .param("status", status.name)
            .param("actor", actor)
            .param("now", Timestamp.from(now))
            .update()
    }

    override fun findArtworkJobById(jobId: UUID): ArtworkUploadJobRecord? =
        jdbcClient
            .sql(
                """
                SELECT j.id, j.movie_id, j.staging_key, j.content_type, j.size_bytes,
                       j.status, j.error_message, j.artwork_id, j.created_by, j.created_at, j.updated_at,
                       a.storage_key AS art_storage_key,
                       a.thumbnail_key AS art_thumbnail_key,
                       a.content_type AS art_content_type,
                       a.width AS art_width,
                       a.height AS art_height,
                       a.size_bytes AS art_size_bytes,
                       a.sha256 AS art_sha256,
                       a.created_at AS art_created_at
                FROM artwork_upload_jobs j
                LEFT JOIN artworks a ON a.id = j.artwork_id
                WHERE j.id = :jobId
                """.trimIndent(),
            ).param("jobId", jobId)
            .query(jobRowMapper)
            .optional()
            .orElse(null)

    override fun findArtworkJobByIdForUpdate(jobId: UUID): ArtworkUploadJobRecord? =
        jdbcClient
            .sql(
                """
                SELECT j.id, j.movie_id, j.staging_key, j.content_type, j.size_bytes,
                       j.status, j.error_message, j.artwork_id, j.created_by, j.created_at, j.updated_at,
                       a.storage_key AS art_storage_key,
                       a.thumbnail_key AS art_thumbnail_key,
                       a.content_type AS art_content_type,
                       a.width AS art_width,
                       a.height AS art_height,
                       a.size_bytes AS art_size_bytes,
                       a.sha256 AS art_sha256,
                       a.created_at AS art_created_at
                FROM artwork_upload_jobs j
                LEFT JOIN artworks a ON a.id = j.artwork_id
                WHERE j.id = :jobId
                FOR UPDATE OF j
                """.trimIndent(),
            ).param("jobId", jobId)
            .query(jobRowMapper)
            .optional()
            .orElse(null)

    override fun updateArtworkJobStatus(
        jobId: UUID,
        status: ArtworkJobStatus,
        errorMessage: String?,
        artworkId: UUID?,
        now: Instant,
    ): ArtworkUploadJobRecord? {
        val rows =
            jdbcClient
                .sql(
                    """
                    UPDATE artwork_upload_jobs
                    SET status = :status,
                        error_message = :errorMessage,
                        artwork_id = COALESCE(:artworkId, artwork_id),
                        updated_at = :now
                    WHERE id = :jobId
                    """.trimIndent(),
                ).param("jobId", jobId)
                .param("status", status.name)
                .param("errorMessage", errorMessage)
                .param("artworkId", artworkId)
                .param("now", Timestamp.from(now))
                .update()
        return if (rows == 1) findArtworkJobById(jobId) else null
    }

    // ---- Watchlist ----

    override fun listWatchlistMovies(
        userId: String,
        limit: Int,
    ): List<MovieRecord> =
        jdbcClient
            .sql(
                """
                $selectMovieColumns
                JOIN user_watchlists w ON w.movie_id = m.id
                WHERE w.user_id = :userId
                ORDER BY w.created_at DESC
                LIMIT :limit
                """.trimIndent(),
            ).param("userId", userId)
            .param("limit", limit)
            .query(movieRowMapper)
            .list()

    override fun findWatchlistedMovieIds(
        userId: String,
        movieIds: Collection<UUID>,
    ): Set<UUID> {
        if (movieIds.isEmpty()) return emptySet()
        return jdbcClient
            .sql(
                """
                SELECT movie_id
                FROM user_watchlists
                WHERE user_id = :userId AND movie_id = ANY(:movieIds)
                """.trimIndent(),
            ).param("userId", userId)
            .param("movieIds", movieIds.toTypedArray())
            .query(UUID::class.java)
            .list()
            .filterNotNull()
            .toSet()
    }

    override fun addToWatchlist(
        userId: String,
        movieId: UUID,
        now: Instant,
    ) {
        jdbcClient
            .sql(
                """
                INSERT INTO user_watchlists (user_id, movie_id, created_at)
                VALUES (:userId, :movieId, :now)
                ON CONFLICT (user_id, movie_id) DO NOTHING
                """.trimIndent(),
            ).param("userId", userId)
            .param("movieId", movieId)
            .param("now", Timestamp.from(now))
            .update()
    }

    override fun removeFromWatchlist(
        userId: String,
        movieId: UUID,
    ) {
        jdbcClient
            .sql("DELETE FROM user_watchlists WHERE user_id = :userId AND movie_id = :movieId")
            .param("userId", userId)
            .param("movieId", movieId)
            .update()
    }

    companion object {
        fun escapeLike(input: String): String =
            input
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_")
    }
}
