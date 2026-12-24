package com.cinevault.worker.client

import com.cinevault.proto.catalog.v1.CatalogServiceGrpcKt
import com.cinevault.proto.catalog.v1.FailArtworkUploadJobRequest
import com.cinevault.proto.catalog.v1.FinalizeProcessedArtworkRequest
import com.cinevault.worker.media.ArtworkValidationException
import com.cinevault.worker.media.WorkerImageProcessor
import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.grpc.client.GrpcChannelFactory
import org.springframework.stereotype.Component
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider
import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.S3Configuration
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest
import software.amazon.awssdk.services.s3.model.GetObjectRequest
import software.amazon.awssdk.services.s3.model.PutObjectRequest
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.concurrent.TimeUnit

interface WorkerS3Port {
    fun getObjectBytes(key: String): ByteArray

    fun putObject(
        key: String,
        bytes: ByteArray,
        contentType: String,
    )

    fun deleteIfExists(key: String)
}

interface WorkerCatalogClient {
    suspend fun finalizeProcessedArtwork(
        jobId: String,
        movieId: String,
        storageKey: String,
        thumbnailKey: String,
        contentType: String,
        width: Int,
        height: Int,
        sizeBytes: Long,
        sha256: String,
    )

    suspend fun failJob(
        jobId: String,
        errorMessage: String,
    )
}

@Component
class S3WorkerStorage(
    @Value("\${cinevault.s3.internal-endpoint:http://localhost:8333}")
    private val internalEndpoint: String,
    @Value("\${cinevault.s3.bucket:cinevault-artwork}")
    private val bucket: String,
    @Value("\${cinevault.s3.region:us-east-1}")
    private val region: String,
    @Value("\${cinevault.s3.access-key:cinevault-access-key}")
    private val accessKey: String,
    @Value("\${cinevault.s3.secret-key:cinevault-secret-key}")
    private val secretKey: String,
) : WorkerS3Port {
    private val log = LoggerFactory.getLogger(javaClass)

    private val clientLazy =
        lazy {
            S3Client
                .builder()
                .endpointOverride(URI.create(internalEndpoint))
                .region(Region.of(region))
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey)))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
                .build()
        }
    private val client: S3Client get() = clientLazy.value

    @PreDestroy
    fun close() {
        if (clientLazy.isInitialized()) {
            runCatching { clientLazy.value.close() }
        }
    }

    override fun getObjectBytes(key: String): ByteArray {
        client
            .getObject(
                GetObjectRequest
                    .builder()
                    .bucket(bucket)
                    .key(key)
                    .build(),
            ).use { stream ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0L
                while (true) {
                    val read = stream.read(buf)
                    if (read == -1) break
                    total += read
                    if (total > WorkerImageProcessor.MAX_FILE_BYTES) {
                        throw ArtworkValidationException("Uploaded artwork exceeds 10 MB limit")
                    }
                    out.write(buf, 0, read)
                }
                return out.toByteArray()
            }
    }

    override fun putObject(
        key: String,
        bytes: ByteArray,
        contentType: String,
    ) {
        client.putObject(
            PutObjectRequest
                .builder()
                .bucket(bucket)
                .key(key)
                .contentType(contentType)
                .contentLength(bytes.size.toLong())
                .build(),
            RequestBody.fromBytes(bytes),
        )
    }

    override fun deleteIfExists(key: String) {
        runCatching {
            client.deleteObject(
                DeleteObjectRequest
                    .builder()
                    .bucket(bucket)
                    .key(key)
                    .build(),
            )
        }.onFailure { ex ->
            log.warn("Failed deleting staging key {}: {}", key, ex.message)
        }
    }
}

@Configuration
class GrpcClientConfig {
    @Bean
    fun catalogServiceStub(channels: GrpcChannelFactory): CatalogServiceGrpcKt.CatalogServiceCoroutineStub =
        CatalogServiceGrpcKt.CatalogServiceCoroutineStub(channels.createChannel("catalog-service"))
}

@Component
class GrpcWorkerCatalogClient(
    private val stub: CatalogServiceGrpcKt.CatalogServiceCoroutineStub,
) : WorkerCatalogClient {
    override suspend fun finalizeProcessedArtwork(
        jobId: String,
        movieId: String,
        storageKey: String,
        thumbnailKey: String,
        contentType: String,
        width: Int,
        height: Int,
        sizeBytes: Long,
        sha256: String,
    ) {
        stub
            .withDeadlineAfter(5, TimeUnit.SECONDS)
            .finalizeProcessedArtwork(
                FinalizeProcessedArtworkRequest
                    .newBuilder()
                    .setJobId(jobId)
                    .setMovieId(movieId)
                    .setStorageKey(storageKey)
                    .setThumbnailKey(thumbnailKey)
                    .setContentType(contentType)
                    .setWidth(width)
                    .setHeight(height)
                    .setSizeBytes(sizeBytes)
                    .setSha256(sha256)
                    .build(),
            )
    }

    override suspend fun failJob(
        jobId: String,
        errorMessage: String,
    ) {
        stub
            .withDeadlineAfter(5, TimeUnit.SECONDS)
            .failArtworkUploadJob(
                FailArtworkUploadJobRequest
                    .newBuilder()
                    .setJobId(jobId)
                    .setErrorMessage(errorMessage)
                    .build(),
            )
    }
}
