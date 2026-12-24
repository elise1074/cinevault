package com.cinevault.worker.service

import com.cinevault.worker.client.WorkerCatalogClient
import com.cinevault.worker.client.WorkerS3Port
import com.cinevault.worker.media.ArtworkValidationException
import com.cinevault.worker.media.WorkerImageProcessor
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import software.amazon.awssdk.services.s3.model.NoSuchKeyException

data class ArtworkJobMessage(
    val jobId: String,
    val movieId: String,
    val stagingKey: String,
)

@Service
class ArtworkJobProcessor(
    private val s3: WorkerS3Port,
    private val catalogClient: WorkerCatalogClient,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun processJob(message: ArtworkJobMessage) {
        val processed =
            try {
                val rawBytes = s3.getObjectBytes(message.stagingKey)
                WorkerImageProcessor.process(rawBytes)
            } catch (_: NoSuchKeyException) {
                log.warn(
                    "Staging key {} missing for job {}; calling idempotent failJob (completed jobs remain COMPLETED)",
                    message.stagingKey,
                    message.jobId,
                )
                runBlocking {
                    catalogClient.failJob(message.jobId, "Uploaded staging object was not found in storage")
                }
                return
            } catch (ex: ArtworkValidationException) {
                log.warn("Validation failed for artwork job {}: {}", message.jobId, ex.message)
                // Do NOT swallow failJob exceptions: only XACK once catalog-service records FAILED
                runBlocking {
                    catalogClient.failJob(message.jobId, ex.message ?: "Invalid artwork file")
                }
                s3.deleteIfExists(message.stagingKey)
                return
            }

        // Deterministic job-scoped keys prevent S3 orphan leaks across worker retries
        val originalKey = "originals/${message.jobId}.${processed.extension}"
        val thumbKey = "thumbs/${message.jobId}.jpg"

        s3.putObject(originalKey, processed.originalBytes, processed.contentType)
        s3.putObject(thumbKey, processed.thumbnailBytes, "image/jpeg")

        runBlocking {
            catalogClient.finalizeProcessedArtwork(
                jobId = message.jobId,
                movieId = message.movieId,
                storageKey = originalKey,
                thumbnailKey = thumbKey,
                contentType = processed.contentType,
                width = processed.width,
                height = processed.height,
                sizeBytes = processed.originalBytes.size.toLong(),
                sha256 = processed.sha256,
            )
        }
        s3.deleteIfExists(message.stagingKey)
        log.info("Completed artwork job {} for movie {}", message.jobId, message.movieId)
    }
}
