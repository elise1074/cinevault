package com.cinevault.gateway.telemetry

import com.cinevault.gateway.domain.AuthUserDto
import kotlinx.coroutines.asContextElement
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

const val TELEMETRY_CONTEXT_KEY = "cinevault.telemetry"

class RequestTelemetryContext(
    val requestId: String,
    val startNanos: Long = System.nanoTime(),
    val incomingRefreshCookie: String? = null,
) {
    val grpcCalls = AtomicInteger(0)
    val authenticatedUser = AtomicReference<AuthUserDto?>(null)
    val pendingRefreshCookie = AtomicReference<String?>(null)
    val clearRefreshCookie = AtomicReference(false)

    fun recordGrpcCall() {
        grpcCalls.incrementAndGet()
    }

    fun durationMs(): Long = ((System.nanoTime() - startNanos) / 1_000_000L).coerceAtLeast(0L)
}

object RequestTelemetryHolder {
    private val local = ThreadLocal<RequestTelemetryContext>()

    fun set(ctx: RequestTelemetryContext) {
        local.set(ctx)
    }

    fun get(): RequestTelemetryContext? = local.get()

    fun clear() {
        local.remove()
    }

    fun asContextElement(ctx: RequestTelemetryContext?): CoroutineContext =
        if (ctx != null) local.asContextElement(ctx) else EmptyCoroutineContext
}
