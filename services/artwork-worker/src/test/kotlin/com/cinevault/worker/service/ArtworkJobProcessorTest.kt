package com.cinevault.worker.service

import com.cinevault.worker.client.WorkerCatalogClient
import com.cinevault.worker.client.WorkerS3Port
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import software.amazon.awssdk.services.s3.model.NoSuchKeyException
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class ArtworkJobProcessorTest {
    private val s3 = mockk<WorkerS3Port>()
    private val catalogClient = mockk<WorkerCatalogClient>()
    private val processor = ArtworkJobProcessor(s3, catalogClient)

    private fun samplePng(
        w: Int = 400,
        h: Int = 600,
    ): ByteArray {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = Color(0xB4, 0x52, 0x35)
        g.fillRect(0, 0, w, h)
        g.dispose()
        val out = ByteArrayOutputStream()
        ImageIO.write(img, "png", out)
        return out.toByteArray()
    }

    @Test
    fun `valid PNG uploads original and thumbnail, finalizes via gRPC, and deletes staging`() {
        val msg = ArtworkJobMessage("job-1", "movie-1", "staging/job-1.png")
        every { s3.getObjectBytes("staging/job-1.png") } returns samplePng()
        every { s3.putObject(any(), any(), any()) } just runs
        every { s3.deleteIfExists("staging/job-1.png") } just runs
        coEvery {
            catalogClient.finalizeProcessedArtwork(
                jobId = "job-1",
                movieId = "movie-1",
                storageKey = match { it.startsWith("originals/") && it.endsWith(".png") },
                thumbnailKey = match { it.startsWith("thumbs/") && it.endsWith(".jpg") },
                contentType = "image/png",
                width = 400,
                height = 600,
                sizeBytes = any(),
                sha256 = match { it.length == 64 },
            )
        } just runs

        processor.processJob(msg)

        verify(exactly = 2) { s3.putObject(any(), any(), any()) }
        verify(exactly = 1) { s3.deleteIfExists("staging/job-1.png") }
        coVerify(exactly = 1) {
            catalogClient.finalizeProcessedArtwork(any(), any(), any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun `disguised SVG calls failJob immediately and cleans staging`() {
        val msg = ArtworkJobMessage("job-svg", "movie-1", "staging/job-svg.png")
        every { s3.getObjectBytes("staging/job-svg.png") } returns "<svg><script>alert(1)</script></svg>".toByteArray()
        every { s3.deleteIfExists("staging/job-svg.png") } just runs
        coEvery { catalogClient.failJob("job-svg", any()) } just runs

        processor.processJob(msg)

        coVerify(exactly = 1) { catalogClient.failJob("job-svg", any()) }
        verify(exactly = 1) { s3.deleteIfExists("staging/job-svg.png") }
        verify(exactly = 0) { s3.putObject(any(), any(), any()) }
    }

    @Test
    fun `truncated corrupt PNG fails immediately via failJob and deletes staging`() {
        val msg = ArtworkJobMessage("job-bad", "movie-1", "staging/job-bad.png")
        every { s3.getObjectBytes("staging/job-bad.png") } returns samplePng(32, 32).copyOf(24)
        every { s3.deleteIfExists("staging/job-bad.png") } just runs
        coEvery { catalogClient.failJob("job-bad", any()) } just runs

        processor.processJob(msg)

        coVerify(exactly = 1) { catalogClient.failJob("job-bad", match { it.contains("Corrupt", ignoreCase = true) }) }
        verify(exactly = 1) { s3.deleteIfExists("staging/job-bad.png") }
    }

    @Test
    fun `missing S3 staging key calls idempotent failJob before acknowledging`() {
        val msg = ArtworkJobMessage("job-gone", "movie-1", "staging/job-gone.png")
        every { s3.getObjectBytes("staging/job-gone.png") } throws NoSuchKeyException.builder().message("gone").build()
        coEvery { catalogClient.failJob("job-gone", any()) } just runs

        processor.processJob(msg)

        coVerify(exactly = 1) {
            catalogClient.failJob("job-gone", match { it.contains("not found", ignoreCase = true) })
        }
    }

    @Test
    fun `transient failJob error propagates so entry stays in PEL without XACK`() {
        val msg = ArtworkJobMessage("job-retry", "movie-1", "staging/job-retry.png")
        every { s3.getObjectBytes("staging/job-retry.png") } returns "not-an-image-at-all".toByteArray()
        coEvery { catalogClient.failJob("job-retry", any()) } throws RuntimeException("catalog-service unavailable")

        assertThrows(RuntimeException::class.java) {
            processor.processJob(msg)
        }
        verify(exactly = 0) { s3.deleteIfExists(any()) }
    }
}
