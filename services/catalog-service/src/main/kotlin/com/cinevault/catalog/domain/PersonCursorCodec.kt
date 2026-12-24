package com.cinevault.catalog.domain

import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.Base64
import java.util.UUID

data class PersonCursor(
    val sortField: PersonSortField,
    val direction: SortDirection,
    val nameNormalized: String?,
    val updatedAt: Instant?,
    val id: UUID,
)

object PersonCursorCodec {
    fun encode(
        person: PersonRecord,
        sortField: PersonSortField,
        direction: SortDirection,
    ): String {
        val value =
            when (sortField) {
                PersonSortField.NAME -> person.nameNormalized
                PersonSortField.UPDATED_AT -> person.updatedAt.toString()
            }
        val encodedValue =
            Base64
                .getUrlEncoder()
                .withoutPadding()
                .encodeToString(value.toByteArray(StandardCharsets.UTF_8))
        val raw = "v2|${sortField.name}|${direction.name}|$encodedValue|${person.id}"
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.toByteArray(StandardCharsets.UTF_8))
    }

    fun decode(
        cursor: String,
        expectedField: PersonSortField,
        expectedDirection: SortDirection,
    ): PersonCursor {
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
            runCatching { PersonSortField.valueOf(fieldPart) }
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
            PersonSortField.NAME -> PersonCursor(field, dir, valuePart, null, id)
            PersonSortField.UPDATED_AT -> {
                val ts =
                    runCatching { Instant.parse(valuePart) }
                        .getOrElse { throw ValidationException("Invalid pagination cursor") }
                PersonCursor(field, dir, null, ts, id)
            }
        }
    }
}
