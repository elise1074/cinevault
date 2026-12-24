package com.cinevault.gateway.edge

import com.cinevault.gateway.auth.AuthService
import com.cinevault.gateway.domain.GatewayException
import com.cinevault.gateway.telemetry.RequestTelemetryContext
import com.cinevault.gateway.telemetry.RequestTelemetryHolder
import com.cinevault.gateway.telemetry.TELEMETRY_CONTEXT_KEY
import graphql.GraphQLError
import graphql.GraphqlErrorException
import graphql.analysis.MaxQueryDepthInstrumentation
import graphql.schema.DataFetchingEnvironment
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.graphql.execution.DataFetcherExceptionResolverAdapter
import org.springframework.graphql.execution.ErrorType
import org.springframework.graphql.server.WebGraphQlInterceptor
import org.springframework.graphql.server.WebGraphQlRequest
import org.springframework.graphql.server.WebGraphQlResponse
import org.springframework.http.HttpHeaders
import org.springframework.stereotype.Component
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.UrlBasedCorsConfigurationSource
import org.springframework.web.filter.CorsFilter
import org.springframework.web.filter.OncePerRequestFilter
import reactor.core.publisher.Mono
import java.util.UUID

@Configuration
class GatewayGraphQlConfig(
    @Value("\${cinevault.graphql.max-depth:8}")
    private val maxDepth: Int,
    @Value("\${cinevault.cors.allowed-origins:http://localhost:3000,http://localhost:5173}")
    private val allowedOriginsRaw: String,
) {
    @Bean
    fun maxQueryDepthInstrumentation(): MaxQueryDepthInstrumentation = MaxQueryDepthInstrumentation(maxDepth)

    @Bean
    fun corsFilter(): CorsFilter {
        val config = CorsConfiguration()
        config.allowedOrigins = allowedOriginsRaw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        config.allowedMethods = listOf("GET", "POST", "OPTIONS")
        config.allowedHeaders =
            listOf(
                "Authorization",
                "Content-Type",
                "X-Request-Id",
            )
        config.exposedHeaders =
            listOf(
                "X-Request-Id",
                "X-GraphQL-Duration-Ms",
                "X-Grpc-Calls",
            )
        config.allowCredentials = true
        val source = UrlBasedCorsConfigurationSource()
        source.registerCorsConfiguration("/**", config)
        return CorsFilter(source)
    }
}

@Component
class GatewayExceptionResolver : DataFetcherExceptionResolverAdapter() {
    override fun resolveToSingleError(
        ex: Throwable,
        env: DataFetchingEnvironment,
    ): GraphQLError? {
        if (ex !is GatewayException) return null
        val errorType =
            when (ex.code) {
                "VALIDATION_ERROR", "CONFLICT", "PERSON_REFERENCED", "PRECONDITION_FAILED" ->
                    ErrorType.BAD_REQUEST
                "UNAUTHENTICATED" -> ErrorType.UNAUTHORIZED
                "FORBIDDEN" -> ErrorType.FORBIDDEN
                "NOT_FOUND" -> ErrorType.NOT_FOUND
                else -> ErrorType.INTERNAL_ERROR
            }
        val ext = LinkedHashMap<String, Any>()
        ext["code"] = ex.code
        ext.putAll(ex.extensions)
        return GraphqlErrorException
            .newErrorException()
            .errorClassification(errorType)
            .message(ex.message)
            .extensions(ext)
            .build()
    }
}

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class RequestTelemetryFilter(
    private val authService: AuthService,
) : OncePerRequestFilter() {
    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        if (request.getHeader("Sec-Fetch-Site").equals("cross-site", ignoreCase = true)) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN, "Cross-site requests are forbidden")
            return
        }

        val requestId = request.getHeader("X-Request-Id")?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val refreshCookie =
            request.cookies
                ?.firstOrNull { it.name == AuthService.REFRESH_COOKIE_NAME }
                ?.value
        val ctx = RequestTelemetryContext(requestId = requestId, incomingRefreshCookie = refreshCookie)

        val authHeader = request.getHeader(HttpHeaders.AUTHORIZATION)
        if (!authHeader.isNullOrBlank() && authHeader.startsWith("Bearer ", ignoreCase = true)) {
            val token = authHeader.substring(7).trim()
            ctx.authenticatedUser.set(authService.verifyAccessToken(token))
        }

        RequestTelemetryHolder.set(ctx)
        response.setHeader("X-Request-Id", requestId)
        try {
            filterChain.doFilter(request, response)
        } finally {
            RequestTelemetryHolder.clear()
        }
    }
}

@Component
class TelemetryWebGraphQlInterceptor(
    @Value("\${cinevault.auth.cookie-secure:false}")
    private val cookieSecure: Boolean,
    @Value("\${cinevault.auth.refresh-ttl-seconds:604800}")
    private val refreshTtlSeconds: Long,
) : WebGraphQlInterceptor {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun intercept(
        request: WebGraphQlRequest,
        chain: WebGraphQlInterceptor.Chain,
    ): Mono<WebGraphQlResponse> {
        val ctx = RequestTelemetryHolder.get() ?: RequestTelemetryContext(UUID.randomUUID().toString())
        request.configureExecutionInput { _, builder ->
            builder.graphQLContext(mapOf(TELEMETRY_CONTEXT_KEY to ctx)).build()
        }
        return chain.next(request).doOnSuccess { response ->
            if (response == null) return@doOnSuccess
            val durationMs = ctx.durationMs()
            val grpcCalls = ctx.grpcCalls.get()
            val headers = response.responseHeaders
            headers.set("X-GraphQL-Duration-Ms", durationMs.toString())
            headers.set("X-Grpc-Calls", grpcCalls.toString())
            log.info(
                "graphql_request requestId={} operation={} durationMs={} grpcCalls={}",
                ctx.requestId,
                request.operationName ?: "anonymous",
                durationMs,
                grpcCalls,
            )
            ctx.pendingRefreshCookie.getAndSet(null)?.let { refreshToken ->
                headers.add(
                    HttpHeaders.SET_COOKIE,
                    AuthService.buildRefreshCookieHeader(refreshToken, cookieSecure, refreshTtlSeconds),
                )
            }
            if (ctx.clearRefreshCookie.getAndSet(false)) {
                headers.add(
                    HttpHeaders.SET_COOKIE,
                    AuthService.buildClearRefreshCookieHeader(cookieSecure),
                )
            }
        }
    }
}
