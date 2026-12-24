package com.cinevault.worker.service

import com.cinevault.worker.client.WorkerCatalogClient
import io.grpc.Status
import io.grpc.StatusException
import io.grpc.StatusRuntimeException
import jakarta.annotation.PostConstruct
import jakarta.annotation.PreDestroy
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.data.domain.Range
import org.springframework.data.redis.connection.stream.Consumer
import org.springframework.data.redis.connection.stream.MapRecord
import org.springframework.data.redis.connection.stream.ReadOffset
import org.springframework.data.redis.connection.stream.StreamOffset
import org.springframework.data.redis.connection.stream.StreamReadOptions
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@Component
class ValkeyStreamWorker(
    private val redisTemplate: StringRedisTemplate,
    private val jobProcessor: ArtworkJobProcessor,
    private val catalogClient: WorkerCatalogClient,
    @Value("\${cinevault.worker.enabled:true}")
    private val enabled: Boolean,
    @Value("\${cinevault.worker.stream-key:artwork:jobs}")
    private val streamKey: String,
    @Value("\${cinevault.worker.consumer-group:artwork-workers}")
    private val consumerGroup: String,
    @Value("\${cinevault.worker.consumer-name:artwork-worker-1}")
    private val consumerName: String,
    @Value("\${cinevault.worker.max-concurrency:2}")
    private val maxConcurrency: Int,
    @Value("\${cinevault.worker.reclaim-idle-ms:30000}")
    private val reclaimIdleMs: Long,
    @Value("\${cinevault.worker.max-deliveries:3}")
    private val maxDeliveries: Long,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val semaphore = Semaphore(maxConcurrency.coerceAtLeast(1))
    private val executor = Executors.newFixedThreadPool(maxConcurrency.coerceAtLeast(1))
    private val groupReady = AtomicBoolean(false)

    @PostConstruct
    fun ensureConsumerGroup() {
        if (!enabled) return
        runCatching {
            redisTemplate.opsForStream<String, String>().createGroup(streamKey, ReadOffset.from("0-0"), consumerGroup)
            groupReady.set(true)
            log.info("Created Valkey stream consumer group {} on {}", consumerGroup, streamKey)
        }.onFailure { ex ->
            if (hasCauseContaining(ex, "BUSYGROUP")) {
                groupReady.set(true)
            }
            log.debug("Consumer group {} already exists or deferred: {}", consumerGroup, ex.message)
        }
    }

    @PreDestroy
    fun shutdown() {
        executor.shutdown()
        runCatching {
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                executor.shutdownNow()
            }
        }
    }

    @Scheduled(fixedDelayString = "\${cinevault.worker.poll-interval-ms:400}")
    fun pollStream() {
        if (!enabled) return
        val available = semaphore.availablePermits()
        if (available <= 0) return

        val records =
            try {
                if (!groupReady.get()) {
                    ensureConsumerGroup()
                }
                redisTemplate
                    .opsForStream<String, String>()
                    .read(
                        Consumer.from(consumerGroup, consumerName),
                        StreamReadOptions.empty().count(available.toLong()).block(Duration.ofMillis(200)),
                        StreamOffset.create(streamKey, ReadOffset.lastConsumed()),
                    )
            } catch (ex: Exception) {
                if (hasCauseContaining(ex, "NOGROUP")) {
                    groupReady.set(false)
                }
                log.debug("Valkey stream read deferred: {}", ex.message)
                return
            } ?: return

        records.forEach { record ->
            if (semaphore.tryAcquire()) {
                dispatchWithHeldPermit(record)
            }
        }
    }

    @Scheduled(fixedDelay = 10_000)
    fun reclaimPendingEntries() {
        if (!enabled) return
        val streamOps = redisTemplate.opsForStream<String, String>()
        val pending =
            runCatching {
                streamOps.pending(streamKey, consumerGroup, Range.unbounded<String>(), 10L)
            }.onFailure { ex ->
                log.debug("PEL pending inspect deferred: {}", ex.message)
            }.getOrNull() ?: return

        pending.forEach { entry ->
            if (entry.elapsedTimeSinceLastDelivery.toMillis() < reclaimIdleMs) return@forEach
            val isOverRetries = entry.totalDeliveryCount >= maxDeliveries

            if (isOverRetries) {
                runCatching {
                    val claimed =
                        streamOps.claim(
                            streamKey,
                            consumerGroup,
                            consumerName,
                            Duration.ofMillis(reclaimIdleMs),
                            entry.id,
                        )
                    claimed.forEach { record ->
                        val jobId = record.value["jobId"]
                        if (!jobId.isNullOrBlank()) {
                            try {
                                runBlocking {
                                    catalogClient.failJob(jobId, "Artwork processing exceeded retry limit")
                                }
                            } catch (ex: Exception) {
                                if (!isNotFoundError(ex)) throw ex
                                log.info("Job {} no longer exists (movie deleted); acknowledging orphaned entry", jobId)
                            }
                        }
                        streamOps.acknowledge(streamKey, consumerGroup, record.id)
                        log.warn(
                            "Marked artwork stream entry {} failed after {} deliveries and acknowledged",
                            record.id,
                            entry.totalDeliveryCount,
                        )
                    }
                }.onFailure { ex ->
                    log.warn("Retry-exhaustion handling failed for entry {}: {}", entry.id, ex.message)
                }
                return@forEach
            }

            // Reserve executor capacity BEFORE XCLAIM so unprocessed jobs never burn retry counts
            if (!semaphore.tryAcquire()) return@forEach
            var dispatched = false
            try {
                val claimed =
                    streamOps.claim(
                        streamKey,
                        consumerGroup,
                        consumerName,
                        Duration.ofMillis(reclaimIdleMs),
                        entry.id,
                    )
                val record = claimed.firstOrNull()
                if (record != null) {
                    dispatchWithHeldPermit(record)
                    dispatched = true
                }
            } catch (ex: Exception) {
                log.debug("PEL reclaim failed for entry {}: {}", entry.id, ex.message)
            } finally {
                if (!dispatched) {
                    semaphore.release()
                }
            }
        }
    }

    private fun dispatchWithHeldPermit(record: MapRecord<String, String, String>) {
        try {
            executor.submit {
                try {
                    val jobId = record.value["jobId"] ?: return@submit
                    val movieId = record.value["movieId"] ?: return@submit
                    val stagingKey = record.value["stagingKey"] ?: return@submit
                    jobProcessor.processJob(ArtworkJobMessage(jobId, movieId, stagingKey))
                    redisTemplate.opsForStream<String, String>().acknowledge(streamKey, consumerGroup, record.id)
                } catch (ex: Exception) {
                    log.error(
                        "Transient error processing stream record {}; leaving in PEL for retry: {}",
                        record.id,
                        ex.message,
                    )
                } finally {
                    semaphore.release()
                }
            }
        } catch (ex: Exception) {
            semaphore.release()
            throw ex
        }
    }

    private fun hasCauseContaining(
        ex: Throwable,
        needle: String,
    ): Boolean =
        generateSequence(ex) { it.cause }
            .any { it.message.orEmpty().contains(needle, ignoreCase = true) }

    private fun isNotFoundError(ex: Throwable): Boolean =
        generateSequence(ex) { it.cause }.any { cause ->
            (cause is StatusException && cause.status.code == Status.Code.NOT_FOUND) ||
                (cause is StatusRuntimeException && cause.status.code == Status.Code.NOT_FOUND)
        }
}
