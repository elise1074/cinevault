package com.cinevault.gateway.service

import com.cinevault.gateway.auth.AuthService
import com.cinevault.gateway.client.CatalogClientPort
import com.cinevault.gateway.client.mapGrpcException
import com.cinevault.gateway.domain.ArchivePersonPayloadDto
import com.cinevault.gateway.domain.AuthUserDto
import com.cinevault.gateway.domain.GatewayException
import com.cinevault.gateway.domain.MovieDto
import com.cinevault.gateway.domain.PersonDiscipline
import com.cinevault.gateway.domain.PersonDto
import com.cinevault.gateway.domain.Role
import com.cinevault.gateway.domain.UnifiedSearchResultDto
import com.cinevault.gateway.domain.UpdatePersonInput
import io.grpc.Metadata
import io.grpc.Status
import io.grpc.StatusException
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.data.redis.core.StringRedisTemplate
import tools.jackson.databind.json.JsonMapper
import java.nio.charset.StandardCharsets
import java.util.Base64

class GatewayOrchestrationServiceTest {
    private val catalogClient = mockk<CatalogClientPort>()
    private val authService =
        AuthService(
            jsonMapper = JsonMapper.builder().build(),
            redisTemplate = mockk<StringRedisTemplate>(relaxed = true),
            jwtSecret = "test-secret-key-with-plenty-of-entropy-2026!!",
            valkeyEnabled = false,
        )
    private val service = GatewayOrchestrationService(catalogClient, authService)

    private val admin = AuthUserDto("u-admin", "admin@cinevault.club", "Admin", Role.ADMIN, "2025-01-01T00:00:00Z")
    private val curator =
        AuthUserDto("u-cur", "curator@cinevault.club", "Curator", Role.CURATOR, "2025-01-01T00:00:00Z")
    private val viewer = AuthUserDto("u-view", "viewer@cinevault.club", "Viewer", Role.VIEWER, "2025-01-01T00:00:00Z")

    private fun samplePerson(
        id: String = "p-1",
        name: String = "Clara Vance",
        archived: Boolean = false,
    ) = PersonDto(
        id = id,
        name = name,
        biography = "Director",
        birthYear = 1982,
        disciplines = listOf(PersonDiscipline.CREATOR),
        archived = archived,
        version = 1,
        createdBy = "curator",
        updatedBy = "curator",
        createdAt = "2025-01-01T00:00:00Z",
        updatedAt = "2025-01-01T00:00:00Z",
    )

    @Test
    fun `deletePerson delegates forceDetach to catalog-service and requires ADMIN role`() =
        runTest {
            assertThrows(GatewayException::class.java) {
                kotlinx.coroutines.runBlocking {
                    service.deletePerson("p-1", 1, forceDetach = false, user = curator)
                }
            }

            coEvery { catalogClient.deletePerson("p-1", 1, true, "admin@cinevault.club") } returns
                ArchivePersonPayloadDto("p-1", archived = true, deleted = false)

            val outcome = service.deletePerson("p-1", 1, forceDetach = true, user = admin)

            assertTrue(outcome.archived)
            assertFalse(outcome.deleted)
            coVerify(exactly = 1) { catalogClient.deletePerson("p-1", 1, true, "admin@cinevault.club") }
        }

    @Test
    fun `mapGrpcException translates PERSON_REFERENCED trailers into structured GatewayException`() {
        val trailers = Metadata()
        trailers.put(Metadata.Key.of("x-error-code", Metadata.ASCII_STRING_MARSHALLER), "PERSON_REFERENCED")
        val encoded =
            Base64
                .getUrlEncoder()
                .withoutPadding()
                .encodeToString("Stillwater\u001FCitrus Days".toByteArray(StandardCharsets.UTF_8))
        trailers.put(Metadata.Key.of("x-referenced-movies-b64", Metadata.ASCII_STRING_MARSHALLER), encoded)

        val mapped =
            mapGrpcException(
                StatusException(Status.FAILED_PRECONDITION.withDescription("Referenced in 2 films"), trailers),
            )
        assertEquals("PERSON_REFERENCED", mapped.code)
        assertEquals(2, mapped.extensions["referencedMovieCount"])
        assertEquals(listOf("Stillwater", "Citrus Days"), mapped.extensions["referencedMovieTitles"])
    }

    @Test
    fun `updatePerson rejects VIEWER role and succeeds for CURATOR`() =
        runTest {
            val input = UpdatePersonInput("Clara V.", "Bio", 1982, listOf(PersonDiscipline.CREATOR), 1)
            assertThrows(GatewayException::class.java) {
                kotlinx.coroutines.runBlocking {
                    service.updatePerson("p-1", input, viewer)
                }
            }

            coEvery { catalogClient.updatePerson("p-1", input, "curator@cinevault.club") } returns
                samplePerson(name = "Clara V.")

            val updated = service.updatePerson("p-1", input, curator)
            assertEquals("Clara V.", updated.name)
        }

    @Test
    fun `searchCatalog executes in a single catalog-service call and validates length`() =
        runTest {
            val movie =
                MovieDto(
                    id = "m-1",
                    title = "Stillwater",
                    synopsis = "Lake",
                    releaseYear = 2025,
                    runtimeMinutes = 114,
                    genres = listOf("Drama"),
                    rating = 8.4,
                    artwork = null,
                    version = 1,
                    createdBy = "curator",
                    updatedBy = "curator",
                    createdAt = "2025-01-01T00:00:00Z",
                    updatedAt = "2025-01-01T00:00:00Z",
                )
            val person = samplePerson("p-1", "Clara Vance")
            coEvery { catalogClient.searchCatalog("Still", 12) } returns
                UnifiedSearchResultDto("Still", listOf(movie), listOf(person))

            val result = service.searchCatalog("Still", 12)
            assertEquals(1, result.movies.size)
            assertEquals(1, result.people.size)
            coVerify(exactly = 1) { catalogClient.searchCatalog("Still", 12) }

            val ex =
                assertThrows(GatewayException::class.java) {
                    kotlinx.coroutines.runBlocking {
                        service.searchCatalog("a".repeat(101), 12)
                    }
                }
            assertEquals("VALIDATION_ERROR", ex.code)
        }
}
