package com.cinevault.gateway.auth

import com.cinevault.gateway.domain.AuthPayloadDto
import com.cinevault.gateway.domain.AuthUserDto
import com.cinevault.gateway.domain.GatewayException
import com.cinevault.gateway.domain.Role
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.stereotype.Service
import tools.jackson.databind.json.JsonMapper
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class StoredUser(
    val id: String,
    val email: String,
    val displayName: String,
    val passwordHash: String,
    val role: Role,
    val createdAt: String,
)

data class AuthSessionResult(
    val payload: AuthPayloadDto,
    val refreshToken: String,
)

@Service
class AuthService(
    private val jsonMapper: JsonMapper,
    private val redisTemplate: StringRedisTemplate,
    @Value("\${cinevault.auth.jwt-secret:cinevault-dev-jwt-secret-key-at-least-32-bytes-long-2026!}")
    private val jwtSecret: String,
    @Value("\${cinevault.auth.access-ttl-seconds:900}")
    private val accessTtlSeconds: Int = 900,
    @Value("\${cinevault.auth.refresh-ttl-seconds:604800}")
    private val refreshTtlSeconds: Long = 604800L,
    @Value("\${cinevault.auth.valkey-enabled:false}")
    private val valkeyEnabled: Boolean = false,
    @Value("\${cinevault.auth.demo-accounts-enabled:true}")
    private val demoAccountsEnabled: Boolean = true,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val passwordEncoder = BCryptPasswordEncoder(10)
    private val random = SecureRandom()
    private val memoryUsers = ConcurrentHashMap<String, StoredUser>()
    private val memoryRefresh = ConcurrentHashMap<String, Pair<String, Instant>>()

    init {
        if (demoAccountsEnabled) {
            seedDemoAccounts()
        }
    }

    private fun seedDemoAccounts() {
        val created = "2025-01-01T00:00:00Z"
        val demoHash = passwordEncoder.encode("cinevault123") ?: error("BCrypt encoder returned null")
        val demos =
            listOf(
                StoredUser(
                    id = "u-viewer-0001",
                    email = "viewer@cinevault.club",
                    displayName = "Sam (Viewer)",
                    passwordHash = demoHash,
                    role = Role.VIEWER,
                    createdAt = created,
                ),
                StoredUser(
                    id = "u-curator-0002",
                    email = "curator@cinevault.club",
                    displayName = "Elise",
                    passwordHash = demoHash,
                    role = Role.CURATOR,
                    createdAt = created,
                ),
                StoredUser(
                    id = "u-admin-0003",
                    email = "admin@cinevault.club",
                    displayName = "Elise Admin",
                    passwordHash = demoHash,
                    role = Role.ADMIN,
                    createdAt = created,
                ),
            )
        demos.forEach { user ->
            memoryUsers[user.email.lowercase()] = user
        }
    }

    fun register(
        email: String,
        displayName: String,
        password: String,
    ): AuthSessionResult {
        val normEmail = email.trim().lowercase()
        if (!EMAIL_REGEX.matches(normEmail)) {
            throw GatewayException("VALIDATION_ERROR", "Please provide a valid email address")
        }
        val cleanName = displayName.trim()
        if (cleanName.length < 2 || cleanName.length > 80) {
            throw GatewayException("VALIDATION_ERROR", "Display name must be between 2 and 80 characters")
        }
        if (password.length < 8 || password.toByteArray(StandardCharsets.UTF_8).size > MAX_PASSWORD_BYTES) {
            throw GatewayException("VALIDATION_ERROR", "Password must be between 8 characters and 72 bytes")
        }
        val hash = passwordEncoder.encode(password) ?: error("BCrypt encoder returned null")
        val user =
            StoredUser(
                id = "u-${UUID.randomUUID()}",
                email = normEmail,
                displayName = cleanName,
                passwordHash = hash,
                role = Role.VIEWER,
                createdAt = clock.instant().toString(),
            )
        createUserAtomically(user)
        return issueSession(user)
    }

    fun login(
        email: String,
        password: String,
    ): AuthSessionResult {
        val normEmail = email.trim().lowercase()
        val user =
            findUserByEmail(normEmail)
                ?: throw GatewayException("UNAUTHENTICATED", "Invalid email or password")
        if (!passwordEncoder.matches(password, user.passwordHash)) {
            throw GatewayException("UNAUTHENTICATED", "Invalid email or password")
        }
        return issueSession(user)
    }

    fun refresh(rawRefreshToken: String?): AuthSessionResult {
        if (rawRefreshToken.isNullOrBlank()) {
            throw GatewayException("UNAUTHENTICATED", "Refresh token is missing")
        }
        val tokenHash = sha256Hex(rawRefreshToken)
        val email =
            consumeRefreshToken(tokenHash)
                ?: throw GatewayException("UNAUTHENTICATED", "Refresh token is invalid or expired")
        val user =
            findUserByEmail(email)
                ?: throw GatewayException("UNAUTHENTICATED", "User account no longer exists")
        return issueSession(user)
    }

    fun revokeRefreshToken(rawRefreshToken: String?) {
        if (rawRefreshToken.isNullOrBlank()) return
        val tokenHash = sha256Hex(rawRefreshToken)
        if (valkeyEnabled) {
            runCatching { redisTemplate.unlink("$REFRESH_PREFIX$tokenHash") }
                .onFailure { log.warn("Failed to revoke refresh token in Valkey: {}", it.message) }
        } else {
            memoryRefresh.remove(tokenHash)
        }
    }

    fun verifyAccessToken(token: String?): AuthUserDto? {
        if (token.isNullOrBlank()) return null
        val parts = token.split(".")
        if (parts.size != 3) return null
        val signingInput = "${parts[0]}.${parts[1]}"
        val expectedSig = hmacSha256Base64Url(signingInput)
        if (!MessageDigest.isEqual(expectedSig.toByteArray(), parts[2].toByteArray())) {
            return null
        }
        return runCatching {
            val payloadJson = String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8)
            val claims = jsonMapper.readTree(payloadJson)
            val exp = claims.get("exp")?.asLong() ?: return null
            if (clock.instant().epochSecond >= exp) return null
            AuthUserDto(
                id = claims.get("sub").asString(),
                email = claims.get("email").asString(),
                displayName = claims.get("name").asString(),
                role = Role.valueOf(claims.get("role").asString()),
                createdAt = claims.get("createdAt")?.asString() ?: "",
            )
        }.getOrNull()
    }

    fun requireAuthenticated(user: AuthUserDto?): AuthUserDto =
        user ?: throw GatewayException("UNAUTHENTICATED", "Sign in to perform this action")

    fun requireRole(
        user: AuthUserDto?,
        vararg allowed: Role,
    ): AuthUserDto {
        val current = requireAuthenticated(user)
        if (current.role !in allowed) {
            throw GatewayException(
                "FORBIDDEN",
                "Requires role ${allowed.joinToString(" or ")}; current role is ${current.role}",
            )
        }
        return current
    }

    private fun issueSession(user: StoredUser): AuthSessionResult {
        val now = clock.instant()
        val exp = now.plusSeconds(accessTtlSeconds.toLong())
        val header = base64Url("""{"alg":"HS256","typ":"JWT"}""")
        val payloadMap =
            mapOf(
                "sub" to user.id,
                "email" to user.email,
                "name" to user.displayName,
                "role" to user.role.name,
                "createdAt" to user.createdAt,
                "iat" to now.epochSecond,
                "exp" to exp.epochSecond,
            )
        val payload = base64Url(jsonMapper.writeValueAsString(payloadMap))
        val sig = hmacSha256Base64Url("$header.$payload")
        val accessToken = "$header.$payload.$sig"

        val refreshBytes = ByteArray(32)
        random.nextBytes(refreshBytes)
        val rawRefresh = Base64.getUrlEncoder().withoutPadding().encodeToString(refreshBytes)
        storeRefreshToken(sha256Hex(rawRefresh), user.email, now.plusSeconds(refreshTtlSeconds))

        return AuthSessionResult(
            payload =
                AuthPayloadDto(
                    accessToken = accessToken,
                    expiresInSeconds = accessTtlSeconds,
                    user =
                        AuthUserDto(
                            id = user.id,
                            email = user.email,
                            displayName = user.displayName,
                            role = user.role,
                            createdAt = user.createdAt,
                        ),
                ),
            refreshToken = rawRefresh,
        )
    }

    private fun findUserByEmail(email: String): StoredUser? {
        if (valkeyEnabled) {
            val stored =
                try {
                    redisTemplate.opsForValue().get("$USER_PREFIX$email")?.let {
                        jsonMapper.readValue(it, StoredUser::class.java)
                    }
                } catch (ex: Exception) {
                    log.warn("Valkey user lookup failed for {}: {}", email, ex.message)
                    throw GatewayException("SERVICE_UNAVAILABLE", "Authentication store is temporarily unavailable")
                }
            if (stored != null) return stored
            // Seeded demo accounts live in memoryUsers when enabled
            return memoryUsers[email]
        }
        return memoryUsers[email]
    }

    private fun createUserAtomically(user: StoredUser) {
        if (memoryUsers.containsKey(user.email)) {
            throw GatewayException("CONFLICT", "An account with this email already exists")
        }
        if (valkeyEnabled) {
            val created =
                try {
                    // Atomic SET NX prevents concurrent duplicate registrations; non-TTL survives volatile-lru
                    redisTemplate
                        .opsForValue()
                        .setIfAbsent("$USER_PREFIX${user.email}", jsonMapper.writeValueAsString(user))
                } catch (ex: Exception) {
                    log.warn("Failed to persist user {} to Valkey: {}", user.email, ex.message)
                    throw GatewayException("SERVICE_UNAVAILABLE", "Authentication store is temporarily unavailable")
                }
            if (created != true) {
                throw GatewayException("CONFLICT", "An account with this email already exists")
            }
            return
        }
        val existing = memoryUsers.putIfAbsent(user.email, user)
        if (existing != null) {
            throw GatewayException("CONFLICT", "An account with this email already exists")
        }
    }

    private fun storeRefreshToken(
        hash: String,
        email: String,
        expiresAt: Instant,
    ) {
        if (valkeyEnabled) {
            try {
                redisTemplate
                    .opsForValue()
                    .set("$REFRESH_PREFIX$hash", email, Duration.ofSeconds(refreshTtlSeconds))
            } catch (ex: Exception) {
                log.warn("Failed to persist refresh token to Valkey: {}", ex.message)
                throw GatewayException("SERVICE_UNAVAILABLE", "Authentication store is temporarily unavailable")
            }
            return
        }
        val now = clock.instant()
        if (memoryRefresh.size > MAX_MEMORY_REFRESH_TOKENS) {
            memoryRefresh.entries.removeIf { now.isAfter(it.value.second) }
        }
        memoryRefresh[hash] = email to expiresAt
    }

    private fun consumeRefreshToken(hash: String): String? {
        if (valkeyEnabled) {
            return try {
                // Atomic GETDEL ensures single-use rotation even under concurrent refresh requests
                redisTemplate.opsForValue().getAndDelete("$REFRESH_PREFIX$hash")
            } catch (ex: Exception) {
                log.warn("Valkey refresh consume failed: {}", ex.message)
                throw GatewayException("SERVICE_UNAVAILABLE", "Authentication store is temporarily unavailable")
            }
        }
        val entry = memoryRefresh.remove(hash) ?: return null
        if (clock.instant().isAfter(entry.second)) return null
        return entry.first
    }

    private fun hmacSha256Base64Url(data: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(jwtSecret.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(
            mac.doFinal(data.toByteArray(StandardCharsets.UTF_8)),
        )
    }

    private fun base64Url(input: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(input.toByteArray(StandardCharsets.UTF_8))

    private fun sha256Hex(input: String): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    companion object {
        private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
        private const val USER_PREFIX = "auth:user:"
        private const val REFRESH_PREFIX = "auth:refresh:"
        private const val MAX_PASSWORD_BYTES = 72
        private const val MAX_MEMORY_REFRESH_TOKENS = 4096
        const val REFRESH_COOKIE_NAME = "cinevault_refresh"

        fun buildRefreshCookieHeader(
            refreshToken: String,
            cookieSecure: Boolean,
            refreshTtlSeconds: Long,
        ): String =
            org.springframework.http.ResponseCookie
                .from(REFRESH_COOKIE_NAME, refreshToken)
                .httpOnly(true)
                .secure(cookieSecure)
                .sameSite("Strict")
                .path("/graphql")
                .maxAge(Duration.ofSeconds(refreshTtlSeconds))
                .build()
                .toString()

        fun buildClearRefreshCookieHeader(cookieSecure: Boolean): String =
            org.springframework.http.ResponseCookie
                .from(REFRESH_COOKIE_NAME, "")
                .httpOnly(true)
                .secure(cookieSecure)
                .sameSite("Strict")
                .path("/graphql")
                .maxAge(Duration.ZERO)
                .build()
                .toString()
    }
}
