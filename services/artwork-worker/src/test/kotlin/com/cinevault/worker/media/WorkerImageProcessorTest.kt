package com.cinevault.worker.media

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class WorkerImageProcessorTest {
    private fun createPngBytes(
        width: Int = 640,
        height: Int = 960,
    ): ByteArray {
        val img = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = Color(0x24, 0x48, 0x3F)
        g.fillRect(0, 0, width, height)
        g.dispose()
        val out = ByteArrayOutputStream()
        ImageIO.write(img, "png", out)
        return out.toByteArray()
    }

    @Test
    fun `processes valid PNG into original, scaled thumbnail, and SHA-256`() {
        val raw = createPngBytes(640, 960)
        val processed = WorkerImageProcessor.process(raw)

        assertEquals("image/png", processed.contentType)
        assertEquals("png", processed.extension)
        assertEquals(640, processed.width)
        assertEquals(960, processed.height)
        assertEquals(64, processed.sha256.length)
        assertTrue(processed.originalBytes.isNotEmpty())
        assertTrue(processed.thumbnailBytes.isNotEmpty())
    }

    @Test
    fun `rejects disguised SVG payload immediately`() {
        val svg = "<svg xmlns='http://www.w3.org/2000/svg'><script>alert(1)</script></svg>".toByteArray()
        assertThrows(ArtworkValidationException::class.java) {
            WorkerImageProcessor.process(svg)
        }
    }

    @Test
    fun `rejects truncated corrupt PNG payload with ArtworkValidationException`() {
        val valid = createPngBytes(32, 32)
        val truncated = valid.copyOf(24)
        assertThrows(ArtworkValidationException::class.java) {
            WorkerImageProcessor.process(truncated)
        }
    }

    @Test
    fun `maps WEBP output format to image-png for nosniff safety`() {
        assertEquals("image/png", AllowedFormat.WEBP.outputContentType)
        assertEquals("png", AllowedFormat.WEBP.outputExtension)
    }
}
