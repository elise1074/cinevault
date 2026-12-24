package com.cinevault.catalog.grpc

import com.cinevault.catalog.domain.CatalogSearchResult
import com.cinevault.catalog.domain.DeletePersonOutcome
import com.cinevault.catalog.domain.PersonDiscipline
import com.cinevault.catalog.domain.PersonRecord
import com.cinevault.catalog.domain.PersonReferencedException
import com.cinevault.catalog.domain.ResourceNotFoundException
import com.cinevault.catalog.domain.VersionConflictException
import com.cinevault.catalog.service.CatalogDomainService
import com.cinevault.proto.catalog.v1.CatalogServiceGrpcKt
import com.cinevault.proto.catalog.v1.CreatePersonRequest
import com.cinevault.proto.catalog.v1.DeleteMovieRequest
import com.cinevault.proto.catalog.v1.DeletePersonRequest
import com.cinevault.proto.catalog.v1.GetMovieRequest
import com.cinevault.proto.catalog.v1.GetPersonRequest
import com.cinevault.proto.catalog.v1.PersonDisciplineProto
import com.cinevault.proto.catalog.v1.SearchCatalogRequest
import com.cinevault.proto.catalog.v1.UpdatePersonRequest
import io.grpc.Status
import io.grpc.StatusException
import io.grpc.inprocess.InProcessChannelBuilder
import io.grpc.inprocess.InProcessServerBuilder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.Base64
import java.util.UUID

class CatalogGrpcServiceTest {
    private val domainService = mockk<CatalogDomainService>()
    private val serverName = InProcessServerBuilder.generateName()
    private val server =
        InProcessServerBuilder
            .forName(serverName)
            .directExecutor()
            .addService(CatalogGrpcService(domainService))
            .build()
    private val channel = InProcessChannelBuilder.forName(serverName).directExecutor().build()
    private val stub = CatalogServiceGrpcKt.CatalogServiceCoroutineStub(channel)

    @BeforeEach
    fun setUp() {
        server.start()
    }

    @AfterEach
    fun tearDown() {
        channel.shutdownNow()
        server.shutdownNow()
    }

    @Test
    fun `getMovie and getPerson map ResourceNotFoundException to NOT_FOUND`() =
        runTest {
            val movieId = UUID.randomUUID()
            val personId = UUID.randomUUID()
            every { domainService.getMovie(movieId) } throws ResourceNotFoundException("not found")
            every { domainService.getPerson(personId) } throws ResourceNotFoundException("missing")

            val movieEx =
                assertThrows(StatusException::class.java) {
                    kotlinx.coroutines.runBlocking {
                        stub.getMovie(GetMovieRequest.newBuilder().setId(movieId.toString()).build())
                    }
                }
            assertEquals(Status.Code.NOT_FOUND, movieEx.status.code)

            val personEx =
                assertThrows(StatusException::class.java) {
                    kotlinx.coroutines.runBlocking {
                        stub.getPerson(GetPersonRequest.newBuilder().setId(personId.toString()).build())
                    }
                }
            assertEquals(Status.Code.NOT_FOUND, personEx.status.code)
        }

    @Test
    fun `getPerson rejects malformed UUID with INVALID_ARGUMENT`() =
        runTest {
            val ex =
                assertThrows(StatusException::class.java) {
                    kotlinx.coroutines.runBlocking {
                        stub.getPerson(GetPersonRequest.newBuilder().setId("not-a-uuid").build())
                    }
                }
            assertEquals(Status.Code.INVALID_ARGUMENT, ex.status.code)
        }

    @Test
    fun `deleteMovie and updatePerson map stale version to ABORTED`() =
        runTest {
            val movieId = UUID.randomUUID()
            val personId = UUID.randomUUID()
            every { domainService.deleteMovie(movieId, 1) } throws VersionConflictException("stale movie")
            every {
                domainService.updatePerson(personId, "Sofia", "Bio", null, listOf(PersonDiscipline.CAST), 1, "curator")
            } throws VersionConflictException("stale person")

            val movieEx =
                assertThrows(StatusException::class.java) {
                    kotlinx.coroutines.runBlocking {
                        stub.deleteMovie(
                            DeleteMovieRequest
                                .newBuilder()
                                .setId(movieId.toString())
                                .setExpectedVersion(1)
                                .setActor("admin")
                                .build(),
                        )
                    }
                }
            assertEquals(Status.Code.ABORTED, movieEx.status.code)

            val personEx =
                assertThrows(StatusException::class.java) {
                    kotlinx.coroutines.runBlocking {
                        stub.updatePerson(
                            UpdatePersonRequest
                                .newBuilder()
                                .setId(personId.toString())
                                .setName("Sofia")
                                .setBiography("Bio")
                                .addDisciplines(PersonDisciplineProto.PERSON_DISCIPLINE_CAST)
                                .setExpectedVersion(1)
                                .setActor("curator")
                                .build(),
                        )
                    }
                }
            assertEquals(Status.Code.ABORTED, personEx.status.code)
        }

    @Test
    fun `deletePerson maps PersonReferencedException to FAILED_PRECONDITION with structured trailers`() =
        runTest {
            val personId = UUID.randomUUID()
            every { domainService.deletePerson(personId, 1, false, "admin") } throws
                PersonReferencedException(listOf("Stillwater", "Citrus Days"))

            val ex =
                assertThrows(StatusException::class.java) {
                    kotlinx.coroutines.runBlocking {
                        stub.deletePerson(
                            DeletePersonRequest
                                .newBuilder()
                                .setId(personId.toString())
                                .setExpectedVersion(1)
                                .setForceDetach(false)
                                .setActor("admin")
                                .build(),
                        )
                    }
                }
            assertEquals(Status.Code.FAILED_PRECONDITION, ex.status.code)
            assertEquals("PERSON_REFERENCED", ex.trailers?.get(CatalogGrpcService.ERROR_CODE_KEY))
            val encoded = ex.trailers?.get(CatalogGrpcService.REFERENCED_MOVIES_KEY)
            val decoded = String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8)
            assertEquals(listOf("Stillwater", "Citrus Days"), decoded.split(CatalogGrpcService.TITLE_DELIMITER))
        }

    @Test
    fun `createPerson, deletePerson, and searchCatalog round-trip over gRPC`() =
        runTest {
            val id = UUID.randomUUID()
            val now = Instant.parse("2026-05-01T10:00:00Z")
            val person =
                PersonRecord(
                    id = id,
                    name = "Sofia Mendes",
                    nameNormalized = "sofia mendes",
                    biography = "Actor",
                    birthYear = 1991,
                    disciplines = listOf(PersonDiscipline.CAST),
                    archived = false,
                    version = 1,
                    createdBy = "curator",
                    updatedBy = "curator",
                    createdAt = now,
                    updatedAt = now,
                )
            every {
                domainService.createPerson("Sofia Mendes", "Actor", 1991, listOf(PersonDiscipline.CAST), "curator")
            } returns person
            every { domainService.deletePerson(id, 1, true, "admin") } returns
                DeletePersonOutcome(id, archived = true, deleted = false)
            every { domainService.searchCatalog("sofia", 12) } returns CatalogSearchResult(emptyList(), listOf(person))

            val created =
                stub.createPerson(
                    CreatePersonRequest
                        .newBuilder()
                        .setName("Sofia Mendes")
                        .setBiography("Actor")
                        .setBirthYear(1991)
                        .addDisciplines(PersonDisciplineProto.PERSON_DISCIPLINE_CAST)
                        .setActor("curator")
                        .build(),
                )
            assertEquals("Sofia Mendes", created.name)
            assertEquals(1991, created.birthYear)

            val search =
                stub.searchCatalog(
                    SearchCatalogRequest
                        .newBuilder()
                        .setQuery("sofia")
                        .setLimit(12)
                        .build(),
                )
            assertEquals(1, search.peopleCount)
            assertEquals("Sofia Mendes", search.getPeople(0).name)

            val archived =
                stub.deletePerson(
                    DeletePersonRequest
                        .newBuilder()
                        .setId(id.toString())
                        .setExpectedVersion(1)
                        .setForceDetach(true)
                        .setActor("admin")
                        .build(),
                )
            assertTrue(archived.archived)
            assertFalse(archived.deleted)
        }
}
