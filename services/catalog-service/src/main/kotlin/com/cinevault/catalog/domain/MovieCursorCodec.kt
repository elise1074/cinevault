package com.cinevault.catalog.domain

import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.Base64
import java.util.UUID

data class MovieCursor(
    val sortField: MovieSortField,
    val direction: SortDirection,
    val releaseYear: Int? = null,
    val titleNormalized: String? = null,
    val rating: Double? = null,
    val updatedAt: Instant? = null,
    val id: UUID,
)

object MovieCursorCodec {
    fun encode(
        movie: MovieRecord,
        sortField: MovieSortField,
        direction: SortDirection,
    ): String {
        val value =
            when (sortField) {
                MovieSortField.RELEASE_YEAR -> movie.releaseYear.toString()
                MovieSortField.TITLE -> movie.titleNormalized
                MovieSortField.RATING -> (movie.rating ?: -1.0).toString()
                MovieSortField.UPDATED_AT -> movie.updatedAt.toString()
            }
        val encodedValue =
            Base64
                .getUrlEncoder()
                .withoutPadding()
                .encodeToString(value.toByteArray(StandardCharsets.UTF_8))
        val raw = "v2|${sortField.name}|${direction.name}|$encodedValue|${movie.id}"
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.toByteArray(StandardCharsets.UTF_8))
    }

    fun decode(
        cursor: String,
        expectedField: MovieSortField,
        expectedDirection: SortDirection,
    ): MovieCursor {
        val decoded =
            try {
                String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8)
            } catch (_: IllegalArgumentException) {
                throw ValidationException("Invalid pagination cursor")
            }
        val parts = decoded.split("|")
        val (fieldPart, dirPart, valuePart, idPart) =
            if (parts.size == 5 && parts[0] == "v2") {
                val decodedVal =
                    try {
                        String(Base64.getUrlDecoder().decode(parts[3]), StandardCharsets.UTF_8)
                    } catch (_: IllegalArgumentException) {
                        throw ValidationException("Invalid pagination cursor")
                    }
                listOf(parts[1], parts[2], decodedVal, parts[4])
            } else {
                throw ValidationException("Invalid pagination cursor")
            }
        val field =
            runCatching { MovieSortField.valueOf(fieldPart) }
                .getOrElse { throw ValidationException("Invalid pagination cursor") }
        val dir =
            runCatching { SortDirection.valueOf(dirPart) }
                .getOrElse { throw ValidationException("Invalid pagination cursor") }
        if (field != expectedField || dir != expectedDirection) {
            throw ValidationException("Pagination cursor does not match current sort order")
        }
        val id =
            runCatching { UUID.fromString(idPart) }
                .getOrElse { throw ValidationException("Invalid pagination cursor") }
        return when (field) {
            MovieSortField.RELEASE_YEAR -> {
                val yr = valuePart.toIntOrNull() ?: throw ValidationException("Invalid pagination cursor")
                MovieCursor(field, dir, releaseYear = yr, id = id)
            }
            MovieSortField.TITLE -> MovieCursor(field, dir, titleNormalized = valuePart, id = id)
            MovieSortField.RATING -> {
                val r = valuePart.toDoubleOrNull() ?: throw ValidationException("Invalid pagination cursor")
                MovieCursor(field, dir, rating = r, id = id)
            }
            MovieSortField.UPDATED_AT -> {
                val ts =
                    runCatching { Instant.parse(valuePart) }
                        .getOrElse { throw ValidationException("Invalid pagination cursor") }
                MovieCursor(field, dir, updatedAt = ts, id = id)
            }
        }
    }
}
