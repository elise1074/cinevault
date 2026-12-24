package com.cinevault.catalog.media

import jakarta.annotation.PostConstruct
import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider
import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.S3Configuration
import software.amazon.awssdk.services.s3.model.CreateBucketRequest
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest
import software.amazon.awssdk.services.s3.model.HeadBucketRequest
import software.amazon.awssdk.services.s3.model.HeadObjectRequest
import software.amazon.awssdk.services.s3.model.NoSuchBucketException
import software.amazon.awssdk.services.s3.model.NoSuchKeyException
import software.amazon.awssdk.services.s3.model.PutObjectRequest
import software.amazon.awssdk.services.s3.model.S3Exception
import software.amazon.awssdk.services.s3.presigner.S3Presigner
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest
import java.net.URI
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean

interface ArtworkStoragePort {
    fun presignStagingUpload(
        storageKey: String,
        contentType: String,
        sizeBytes: Long,
        ttlSeconds: Int,
    ): String

    fun putObject(
        storageKey: String,
        bytes: ByteArray,
        contentType: String,
    )

    fun exists(storageKey: String): Boolean

    fun deleteIfExists(storageKey: String)

    fun toPublicUrl(storageKey: String): String
}

@Component
class S3ArtworkStorage(
    @Value("\${cinevault.s3.internal-endpoint:http://localhost:8333}")
    private val internalEndpoint: String,
    @Value("\${cinevault.s3.public-endpoint:http://localhost:3000}")
    private val publicEndpoint: String,
    @Value("\${cinevault.s3.bucket:cinevault-artwork}")
    private val bucket: String,
    @Value("\${cinevault.s3.region:us-east-1}")
    private val region: String,
    @Value("\${cinevault.s3.access-key:cinevault-access-key}")
    private val accessKey: String,
    @Value("\${cinevault.s3.secret-key:cinevault-secret-key}")
    private val secretKey: String,
    @Value("\${cinevault.s3.artwork-public-prefix:/artwork}")
    private val publicPrefix: String,
) : ArtworkStoragePort {
    private val log = LoggerFactory.getLogger(javaClass)
    private val bucketInitialized = AtomicBoolean(false)

    private val credentialsProvider by lazy {
        StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey))
    }

    private val s3Config by lazy {
        S3Configuration.builder().pathStyleAccessEnabled(true).build()
    }

    private val s3ClientLazy =
        lazy {
            S3Client
                .builder()
                .endpointOverride(URI.create(internalEndpoint))
                .region(Region.of(region))
                .credentialsProvider(credentialsProvider)
                .serviceConfiguration(s3Config)
                .build()
        }
    private val s3Client: S3Client get() = s3ClientLazy.value

    private val s3PresignerLazy =
        lazy {
            S3Presigner
                .builder()
                .endpointOverride(URI.create(publicEndpoint))
                .region(Region.of(region))
                .credentialsProvider(credentialsProvider)
                .serviceConfiguration(s3Config)
                .build()
        }
    private val s3Presigner: S3Presigner get() = s3PresignerLazy.value

    @PostConstruct
    fun warmUpClients() {
        runCatching {
            s3Presigner
            ensureBucketOnce()
        }.onFailure { ex ->
            log.debug("Deferred S3 warm-up: {}", ex.message)
        }
    }

    @PreDestroy
    fun close() {
        if (s3PresignerLazy.isInitialized()) {
            runCatching { s3PresignerLazy.value.close() }
        }
        if (s3ClientLazy.isInitialized()) {
            runCatching { s3ClientLazy.value.close() }
        }
    }

    private fun ensureBucketOnce() {
        if (bucketInitialized.get()) return
        try {
            s3Client.headBucket(HeadBucketRequest.builder().bucket(bucket).build())
            bucketInitialized.set(true)
        } catch (_: NoSuchBucketException) {
            runCatching {
                s3Client.createBucket(CreateBucketRequest.builder().bucket(bucket).build())
                bucketInitialized.set(true)
            }.onFailure { ex ->
                log.warn("Bucket creation check failed for {}: {}", bucket, ex.message)
            }
        } catch (ex: Exception) {
            log.debug("Deferred bucket initialization check for {}: {}", bucket, ex.message)
        }
    }

    override fun presignStagingUpload(
        storageKey: String,
        contentType: String,
        sizeBytes: Long,
        ttlSeconds: Int,
    ): String {
        ensureBucketOnce()
        val putReq =
            PutObjectRequest
                .builder()
                .bucket(bucket)
                .key(storageKey)
                .contentType(contentType)
                .contentLength(sizeBytes)
                .build()
        val presignReq =
            PutObjectPresignRequest
                .builder()
                .signatureDuration(Duration.ofSeconds(ttlSeconds.toLong()))
                .putObjectRequest(putReq)
                .build()
        return s3Presigner.presignPutObject(presignReq).url().toString()
    }

    override fun putObject(
        storageKey: String,
        bytes: ByteArray,
        contentType: String,
    ) {
        ensureBucketOnce()
        val putReq =
            PutObjectRequest
                .builder()
                .bucket(bucket)
                .key(storageKey)
                .contentType(contentType)
                .contentLength(bytes.size.toLong())
                .build()
        s3Client.putObject(putReq, RequestBody.fromBytes(bytes))
    }

    override fun exists(storageKey: String): Boolean =
        try {
            s3Client.headObject(
                HeadObjectRequest
                    .builder()
                    .bucket(bucket)
                    .key(storageKey)
                    .build(),
            )
            true
        } catch (_: NoSuchKeyException) {
            false
        } catch (ex: S3Exception) {
            if (ex.statusCode() == 404) false else throw ex
        }

    override fun deleteIfExists(storageKey: String) {
        runCatching {
            s3Client.deleteObject(
                DeleteObjectRequest
                    .builder()
                    .bucket(bucket)
                    .key(storageKey)
                    .build(),
            )
        }.onFailure { ex ->
            log.warn("Failed to delete S3 object {}: {}", storageKey, ex.message)
        }
    }

    override fun toPublicUrl(storageKey: String): String = "${publicPrefix.trimEnd('/')}/${storageKey.trimStart('/')}"
}
