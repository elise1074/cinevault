package com.cinevault.catalog.grpc

import io.grpc.ForwardingServerCallListener
import io.grpc.Metadata
import io.grpc.ServerCall
import io.grpc.ServerCallHandler
import io.grpc.ServerInterceptor
import org.slf4j.LoggerFactory
import org.slf4j.MDC
import org.springframework.grpc.server.GlobalServerInterceptor
import org.springframework.stereotype.Component
import java.util.UUID

@Component
@GlobalServerInterceptor
class CorrelationServerInterceptor : ServerInterceptor {
    private val log = LoggerFactory.getLogger(javaClass)

    companion object {
        val REQUEST_ID_KEY: Metadata.Key<String> =
            Metadata.Key.of("x-request-id", Metadata.ASCII_STRING_MARSHALLER)
        private const val MDC_REQUEST_ID = "requestId"
    }

    override fun <ReqT : Any, RespT : Any> interceptCall(
        call: ServerCall<ReqT, RespT>,
        headers: Metadata,
        next: ServerCallHandler<ReqT, RespT>,
    ): ServerCall.Listener<ReqT> {
        val requestId = headers.get(REQUEST_ID_KEY)?.take(64) ?: UUID.randomUUID().toString()
        val method = call.methodDescriptor.bareMethodName ?: call.methodDescriptor.fullMethodName
        log.debug("grpc_call requestId={} method={}", requestId, method)
        val delegate = next.startCall(call, headers)
        return object : ForwardingServerCallListener.SimpleForwardingServerCallListener<ReqT>(delegate) {
            override fun onMessage(message: ReqT) {
                withRequestId(requestId) { super.onMessage(message) }
            }

            override fun onHalfClose() {
                withRequestId(requestId) { super.onHalfClose() }
            }
        }
    }

    private inline fun withRequestId(
        requestId: String,
        block: () -> Unit,
    ) {
        val previous = MDC.get(MDC_REQUEST_ID)
        MDC.put(MDC_REQUEST_ID, requestId)
        try {
            block()
        } finally {
            if (previous == null) {
                MDC.remove(MDC_REQUEST_ID)
            } else {
                MDC.put(MDC_REQUEST_ID, previous)
            }
        }
    }
}
