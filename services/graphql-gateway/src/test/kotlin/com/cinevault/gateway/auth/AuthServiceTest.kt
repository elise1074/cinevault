package com.cinevault.gateway.auth

import com.cinevault.gateway.domain.GatewayException
import com.cinevault.gateway.domain.Role
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.springframework.data.redis.core.StringRedisTemplate
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class AuthServiceTest {
    private val redis = mockk<StringRedisTemplate>(relaxed = true)
    private val jsonMapper = JsonMapper.builder().build()
    private val fixedNow = Instant.parse("2026-06-01T12:00:00Z")
    private val authService =
        AuthService(
            jsonMapper = jsonMapper,
            redisTemplate = redis,
            jwtSecret = "test-secret-key-with-plenty-of-entropy-2026!!",
            accessTtlSeconds = 900,
            refreshTtlSeconds = 604800,
            valkeyEnabled = false,
            clock = Clock.fixed(fixedNow, ZoneOffset.UTC),
        )

    @Test
    fun `demo curator login issues valid JWT and rotating refresh token`() {
        val session = authService.login("curator@cinevault.club", "cinevault123")

        assertEquals(Role.CURATOR, session.payload.user.role)
        val verified = authService.verifyAccessToken(session.payload.accessToken)
        assertNotNull(verified)
        assertEquals("curator@cinevault.club", verified?.email)

        // Refresh rotates token and invalidates the old refresh token
        val rotated = authService.refresh(session.refreshToken)
        assertNotEquals(session.refreshToken, rotated.refreshToken)
        assertThrows(GatewayException::class.java) {
            authService.refresh(session.refreshToken)
        }
    }

    @Test
    fun `register creates VIEWER account and rejects duplicates or weak passwords`() {
        val registered = authService.register("newviewer@example.com", "Alex", "strongpass123")
        assertEquals(Role.VIEWER, registered.payload.user.role)

        assertThrows(GatewayException::class.java) {
            authService.register("newviewer@example.com", "Alex 2", "strongpass123")
        }
        assertThrows(GatewayException::class.java) {
            authService.register("short@example.com", "Al", "123")
        }
        assertThrows(GatewayException::class.java) {
            authService.register("not-an-email", "Alex", "strongpass123")
        }
    }

    @Test
    fun `tampered JWT is rejected and RBAC guards enforce role hierarchy`() {
        val session = authService.login("viewer@cinevault.club", "cinevault123")
        assertNull(authService.verifyAccessToken(session.payload.accessToken + "tampered"))

        val viewer = session.payload.user
        assertEquals(viewer, authService.requireAuthenticated(viewer))

        val forbidden =
            assertThrows(GatewayException::class.java) {
                authService.requireRole(viewer, Role.CURATOR, Role.ADMIN)
            }
        assertEquals("FORBIDDEN", forbidden.code)

        val unauth =
            assertThrows(GatewayException::class.java) {
                authService.requireAuthenticated(null)
            }
        assertEquals("UNAUTHENTICATED", unauth.code)
    }

    @Test
    fun `register rejects passwords exceeding 72 UTF-8 bytes and respects demoAccountsEnabled=false`() {
        val tooLong =
            assertThrows(GatewayException::class.java) {
                authService.register("longpw@example.com", "Alex", "a".repeat(73))
            }
        assertEquals("VALIDATION_ERROR", tooLong.code)

        val prodAuth =
            AuthService(
                jsonMapper = jsonMapper,
                redisTemplate = redis,
                jwtSecret = "test-secret-key-with-plenty-of-entropy-2026!!",
                valkeyEnabled = false,
                demoAccountsEnabled = false,
                clock = Clock.fixed(fixedNow, ZoneOffset.UTC),
            )
        assertThrows(GatewayException::class.java) {
            prodAuth.login("admin@cinevault.club", "cinevault123")
        }
    }
}
