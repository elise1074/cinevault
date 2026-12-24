package com.cinevault.catalog.media

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.data.redis.connection.RedisStreamCommands
import org.springframework.data.redis.connection.stream.MapRecord
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Component
import java.util.UUID

interface ArtworkJobPublisher {
    fun publish(
        jobId: UUID,
        movieId: UUID,
        stagingKey: String,
    )
}

@Component
class ValkeyArtworkJobPublisher(
    private val redisTemplate: StringRedisTemplate,
    @Value("\${cinevault.valkey.stream-enabled:false}")
    private val streamEnabled: Boolean,
    @Value("\${cinevault.valkey.artwork-stream-key:artwork:jobs}")
    private val streamKey: String,
    @Value("\${cinevault.valkey.artwork-stream-max-len:10000}")
    private val maxLen: Long,
) : ArtworkJobPublisher {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun publish(
        jobId: UUID,
        movieId: UUID,
        stagingKey: String,
    ) {
        if (!streamEnabled) {
            log.debug("Valkey stream disabled; skipping publish for job {}", jobId)
            return
        }
        val payload =
            mapOf(
                "jobId" to jobId.toString(),
                "movieId" to movieId.toString(),
                "stagingKey" to stagingKey,
            )
        val record = MapRecord.create(streamKey, payload)

        @Suppress("DEPRECATION")
        val options =
            RedisStreamCommands.XAddOptions
                .maxlen(maxLen)
                .approximateTrimming(true)
        redisTemplate.opsForStream<String, String>().add(record, options)
        log.info("Published artwork job {} for movie {} to stream {}", jobId, movieId, streamKey)
    }
}
