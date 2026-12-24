package com.cinevault.gateway.edge

import com.cinevault.gateway.auth.AuthService
import com.cinevault.gateway.client.CatalogClientPort
import com.cinevault.gateway.domain.ArtworkUploadUrlPayloadDto
import com.cinevault.gateway.domain.CreditRole
import com.cinevault.gateway.domain.GatewayException
import com.cinevault.gateway.domain.MovieConnectionDto
import com.cinevault.gateway.domain.MovieCreditDto
import com.cinevault.gateway.domain.MovieDto
import com.cinevault.gateway.domain.MovieEdgeDto
import com.cinevault.gateway.domain.PageInfoDto
import com.cinevault.gateway.domain.PersonDiscipline
import com.cinevault.gateway.domain.PersonDto
import com.ninjasquad.springmockk.MockkBean
import io.mockk.coEvery
import io.mockk.coVerify
import jakarta.servlet.http.Cookie
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import tools.jackson.databind.json.JsonMapper

@SpringBootTest(
    properties = [
        "cinevault.auth.valkey-enabled=false",
        "management.health.redis.enabled=false",
    ],
)
@AutoConfigureMockMvc
class GatewayGraphQlIntegrationTest {
    @Autowired
    lateinit var mockMvc: MockMvc

    @Autowired
    lateinit var authService: AuthService

    @Autowired
    lateinit var jsonMapper: JsonMapper

    @MockkBean
    lateinit var catalogClient: CatalogClientPort

    private fun executeGraphQl(
        query: String,
        bearerToken: String? = null,
        cookies: List<Cookie> = emptyList(),
    ): MvcResult {
        val body = jsonMapper.writeValueAsString(mapOf("query" to query))
        val builder = post("/graphql").contentType(MediaType.APPLICATION_JSON).content(body)
        if (bearerToken != null) {
            builder.header(HttpHeaders.AUTHORIZATION, "Bearer $bearerToken")
        }
        if (cookies.isNotEmpty()) {
            builder.cookie(*cookies.toTypedArray())
        }
        val initial = mockMvc.perform(builder).andReturn()
        return if (initial.request.isAsyncStarted) {
            mockMvc.perform(asyncDispatch(initial)).andReturn()
        } else {
            initial
        }
    }

    private fun sampleMovie() =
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

    private fun samplePerson(
        id: String = "p-1",
        name: String = "Theo Lindqvist",
    ) = PersonDto(
        id = id,
        name = name,
        biography = "Director",
        birthYear = 1984,
        disciplines = listOf(PersonDiscipline.CREATOR),
        archived = false,
        version = 1,
        createdBy = "curator",
        updatedBy = "curator",
        createdAt = "2025-01-01T00:00:00Z",
        updatedAt = "2025-01-01T00:00:00Z",
    )

    private fun sampleCredit(
        id: String = "c-1",
        movieId: String = "m-1",
        person: PersonDto = samplePerson(),
        role: CreditRole = CreditRole.DIRECTOR,
    ) = MovieCreditDto(
        id = id,
        movieId = movieId,
        personId = person.id,
        role = role,
        characterName = null,
        billingOrder = 0,
        person = person,
    )

    @Test
    fun `batching resolves credits with joined people across multiple movies in a single batched gRPC call`() {
        val movie1 = sampleMovie()
        val movie2 = sampleMovie().copy(id = "m-2", title = "Citrus Days")
        val person1 = samplePerson("p-1", "Theo Lindqvist")
        val person2 = samplePerson("p-2", "Clara Vance")
        val credit1 = sampleCredit("c-1", "m-1", person1, CreditRole.DIRECTOR)
        val credit2 = sampleCredit("c-2", "m-2", person1, CreditRole.DIRECTOR)
        val credit3 = sampleCredit("c-3", "m-2", person2, CreditRole.ACTOR)

        coEvery { catalogClient.listMovies(any(), any(), any(), any(), any(), any(), any()) } returns
            MovieConnectionDto(
                listOf(MovieEdgeDto(movie1, "cur-1"), MovieEdgeDto(movie2, "cur-2")),
                PageInfoDto(false, "cur-2"),
                2,
            )
        coEvery { catalogClient.batchGetCreditsByMovieIds(listOf("m-1", "m-2")) } returns
            mapOf("m-1" to listOf(credit1), "m-2" to listOf(credit2, credit3))

        val result =
            executeGraphQl(
                """
                query {
                  movies(first: 10) {
                    edges {
                      node {
                        id
                        title
                        credits {
                          id
                          person { id name archived }
                        }
                      }
                    }
                  }
                }
                """.trimIndent(),
            )

        assertEquals(200, result.response.status)
        assertNotNull(result.response.getHeader("X-Request-Id"))
        val json = jsonMapper.readTree(result.response.contentAsString)
        val edges = json.get("data").get("movies").get("edges")
        assertEquals(
            "Stillwater",
            edges
                .get(0)
                .get("node")
                .get("title")
                .asString(),
        )
        assertEquals(
            "Theo Lindqvist",
            edges
                .get(0)
                .get("node")
                .get("credits")
                .get(0)
                .get("person")
                .get("name")
                .asString(),
        )
        assertEquals(
            "Clara Vance",
            edges
                .get(1)
                .get("node")
                .get("credits")
                .get(1)
                .get("person")
                .get("name")
                .asString(),
        )

        coVerify(exactly = 1) { catalogClient.listMovies(any(), any(), any(), any(), any(), any(), any()) }
        coVerify(exactly = 1) { catalogClient.batchGetCreditsByMovieIds(listOf("m-1", "m-2")) }
    }

    @Test
    fun `deletePerson propagates structured PERSON_REFERENCED extensions to GraphQL clients`() {
        val adminJwt = authService.login("admin@cinevault.club", "cinevault123").payload.accessToken
        coEvery { catalogClient.deletePerson("p-1", 1, false, "admin@cinevault.club") } throws
            GatewayException(
                code = "PERSON_REFERENCED",
                message = "Referenced in 2 films",
                extensions =
                    mapOf(
                        "referencedMovieCount" to 2,
                        "referencedMovieTitles" to listOf("Stillwater", "Citrus Days"),
                    ),
            )

        val res =
            executeGraphQl(
                """
                mutation {
                  deletePerson(id: "p-1", expectedVersion: 1, forceDetach: false) {
                    id
                    archived
                    deleted
                  }
                }
                """.trimIndent(),
                adminJwt,
            )

        assertEquals(200, res.response.status)
        val ext =
            jsonMapper
                .readTree(res.response.contentAsString)
                .get("errors")
                .get(0)
                .get("extensions")
        assertEquals("PERSON_REFERENCED", ext.get("code").asString())
        assertEquals(2, ext.get("referencedMovieCount").asInt())
        assertEquals("Stillwater", ext.get("referencedMovieTitles").get(0).asString())
    }

    @Test
    fun `createArtworkUploadUrl succeeds for CURATOR and fails FORBIDDEN for VIEWER`() {
        val curatorJwt = authService.login("curator@cinevault.club", "cinevault123").payload.accessToken
        val viewerJwt = authService.login("viewer@cinevault.club", "cinevault123").payload.accessToken

        coEvery { catalogClient.createArtworkUploadUrl(any(), "curator@cinevault.club") } returns
            ArtworkUploadUrlPayloadDto(
                jobId = "job-1",
                uploadUrl = "http://localhost:3000/cinevault-artwork/staging/job-1.png",
                storageKey = "staging/job-1.png",
                contentType = "image/png",
                sizeBytes = 4096,
                expiresInSeconds = 300,
            )

        val query =
            """
            mutation {
              createArtworkUploadUrl(input: {
                movieId: "m-1",
                fileName: "poster.png",
                contentType: "image/png",
                sizeBytes: 4096
              }) {
                jobId
                uploadUrl
              }
            }
            """.trimIndent()

        val viewerRes = executeGraphQl(query, viewerJwt)
        assertEquals(200, viewerRes.response.status)
        val viewerJson = jsonMapper.readTree(viewerRes.response.contentAsString)
        assertEquals(
            "FORBIDDEN",
            viewerJson
                .get("errors")
                .get(0)
                .get("extensions")
                .get("code")
                .asString(),
        )

        val curatorRes = executeGraphQl(query, curatorJwt)
        assertEquals(200, curatorRes.response.status)
        val curatorJson = jsonMapper.readTree(curatorRes.response.contentAsString)
        assertEquals(
            "job-1",
            curatorJson
                .get("data")
                .get("createArtworkUploadUrl")
                .get("jobId")
                .asString(),
        )
    }

    @Test
    fun `GraphQL refreshSession rotates Set-Cookie and logout revokes and clears cookie`() {
        val loginRes =
            executeGraphQl(
                """
                mutation {
                  login(input: { email: "curator@cinevault.club", password: "cinevault123" }) {
                    accessToken
                    user { role }
                  }
                }
                """.trimIndent(),
            )
        assertEquals(200, loginRes.response.status)
        val loginCookieHeader = loginRes.response.getHeader(HttpHeaders.SET_COOKIE)
        assertNotNull(loginCookieHeader)
        assertTrue(loginCookieHeader!!.contains("Path=/graphql"))
        assertTrue(loginCookieHeader.contains("HttpOnly"))
        assertTrue(loginCookieHeader.contains("SameSite=Strict"))
        val firstToken = extractRefreshCookieValue(loginCookieHeader)

        val refreshMutation =
            """
            mutation {
              refreshSession {
                accessToken
                expiresInSeconds
                user { id email role }
              }
            }
            """.trimIndent()
        val cookieFor = { value: String -> listOf(Cookie(AuthService.REFRESH_COOKIE_NAME, value)) }

        val refresh1 = executeGraphQl(refreshMutation, cookies = cookieFor(firstToken))
        assertEquals(200, refresh1.response.status)
        val rotatedHeader1 = refresh1.response.getHeader(HttpHeaders.SET_COOKIE)
        assertNotNull(rotatedHeader1)
        val secondToken = extractRefreshCookieValue(rotatedHeader1!!)
        assertNotEquals(firstToken, secondToken)

        val refresh2 = executeGraphQl(refreshMutation, cookies = cookieFor(secondToken))
        assertEquals(200, refresh2.response.status)
        val thirdToken = extractRefreshCookieValue(refresh2.response.getHeader(HttpHeaders.SET_COOKIE)!!)
        assertNotEquals(secondToken, thirdToken)

        val replay = executeGraphQl(refreshMutation, cookies = cookieFor(firstToken))
        assertEquals(200, replay.response.status)
        val replayErrCode =
            jsonMapper
                .readTree(replay.response.contentAsString)
                .get("errors")
                .get(0)
                .get("extensions")
                .get("code")
                .asString()
        assertEquals("UNAUTHENTICATED", replayErrCode)
        val replayCookie = replay.response.getHeader(HttpHeaders.SET_COOKIE).orEmpty()
        assertTrue(replayCookie.contains("Max-Age=0"))

        val logout = executeGraphQl("mutation { logout }", cookies = cookieFor(thirdToken))
        assertEquals(200, logout.response.status)
        assertTrue(
            jsonMapper
                .readTree(logout.response.contentAsString)
                .get("data")
                .get("logout")
                .asBoolean(),
        )
        val logoutCookie = logout.response.getHeader(HttpHeaders.SET_COOKIE).orEmpty()
        assertTrue(logoutCookie.contains("Max-Age=0"))

        val afterLogout = executeGraphQl(refreshMutation, cookies = cookieFor(thirdToken))
        assertEquals(200, afterLogout.response.status)
        val afterLogoutCode =
            jsonMapper
                .readTree(afterLogout.response.contentAsString)
                .get("errors")
                .get(0)
                .get("extensions")
                .get("code")
                .asString()
        assertEquals("UNAUTHENTICATED", afterLogoutCode)

        // Cross-site browser requests are blocked with 403
        val crossSite =
            mockMvc
                .perform(
                    post("/graphql")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Sec-Fetch-Site", "cross-site")
                        .content(jsonMapper.writeValueAsString(mapOf("query" to "mutation { logout }"))),
                ).andReturn()
        assertEquals(403, crossSite.response.status)
    }

    private fun extractRefreshCookieValue(setCookieHeader: String): String =
        setCookieHeader
            .substringAfter("${AuthService.REFRESH_COOKIE_NAME}=")
            .substringBefore(";")
}
