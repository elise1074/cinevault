package com.cinevault.catalog.media

import com.cinevault.catalog.domain.ValidationException
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.math.roundToInt

enum class AllowedImageFormat(
    val mimeType: String,
    val outputExtension: String,
) {
    JPEG("image/jpeg", "jpg"),
    PNG("image/png", "png"),
    WEBP("image/webp", "png"),
    ;

    companion object {
        fun fromMimeType(mimeType: String): AllowedImageFormat =
            entries.firstOrNull { it.mimeType.equals(mimeType.trim(), ignoreCase = true) }
                ?: throw ValidationException(
                    "Unsupported artwork format '$mimeType'. Allowed: image/jpeg, image/png, image/webp",
                )
    }
}

data class ProcessedImage(
    val originalBytes: ByteArray,
    val thumbnailBytes: ByteArray,
    val contentType: String,
    val extension: String,
    val width: Int,
    val height: Int,
    val sha256: String,
)

/**
 * Lightweight poster helper for trusted internally-generated starter posters (CatalogSeeder).
 * All untrusted user uploads are validated, EXIF-stripped, and resized in artwork-worker.
 */
object ImageSanitizer {
    const val MAX_FILE_BYTES: Long = 10L * 1024L * 1024L
    private const val THUMB_MAX_WIDTH: Int = 480

    fun process(rawPngBytes: ByteArray): ProcessedImage {
        val decoded =
            ImageIO.read(ByteArrayInputStream(rawPngBytes))
                ?: throw ValidationException("Corrupt or unreadable starter PNG payload")
        val thumbBytes = encodeJpeg(scaleThumbnail(decoded), 0.82f)
        return ProcessedImage(
            originalBytes = rawPngBytes,
            thumbnailBytes = thumbBytes,
            contentType = "image/png",
            extension = "png",
            width = decoded.width,
            height = decoded.height,
            sha256 = sha256Hex(rawPngBytes),
        )
    }

    private fun scaleThumbnail(source: BufferedImage): BufferedImage {
        val targetW = minOf(source.width, THUMB_MAX_WIDTH)
        val ratio = targetW.toDouble() / source.width.toDouble()
        val targetH = maxOf(1, (source.height * ratio).roundToInt())
        val thumb = BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_RGB)
        val g = thumb.createGraphics()
        try {
            g.color = Color(0x18, 0x16, 0x15)
            g.fillRect(0, 0, targetW, targetH)
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.drawImage(source, 0, 0, targetW, targetH, null)
        } finally {
            g.dispose()
        }
        return thumb
    }

    private fun encodeJpeg(
        image: BufferedImage,
        quality: Float,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val writer = ImageIO.getImageWritersByFormatName("jpg").next()
        try {
            ImageIO.createImageOutputStream(out).use { ios ->
                writer.output = ios
                val param = writer.defaultWriteParam
                if (param.canWriteCompressed()) {
                    param.compressionMode = ImageWriteParam.MODE_EXPLICIT
                    param.compressionQuality = quality
                }
                writer.write(null, IIOImage(image, null, null), param)
            }
        } finally {
            writer.dispose()
        }
        return out.toByteArray()
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
}
