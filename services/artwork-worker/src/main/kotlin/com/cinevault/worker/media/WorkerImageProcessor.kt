package com.cinevault.worker.media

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

class ArtworkValidationException(
    message: String,
) : RuntimeException(message)

enum class AllowedFormat(
    val outputContentType: String,
    val outputExtension: String,
    val writeFormatName: String,
) {
    JPEG("image/jpeg", "jpg", "jpg"),
    PNG("image/png", "png", "png"),
    WEBP("image/png", "png", "png"),
}

data class ProcessedArtwork(
    val originalBytes: ByteArray,
    val thumbnailBytes: ByteArray,
    val contentType: String,
    val extension: String,
    val width: Int,
    val height: Int,
    val sha256: String,
)

object WorkerImageProcessor {
    const val MAX_FILE_BYTES: Long = 10L * 1024L * 1024L
    const val MAX_WIDTH: Int = 4096
    const val MAX_HEIGHT: Int = 4096
    const val MAX_PIXELS: Long = 16_000_000L
    const val THUMB_MAX_WIDTH: Int = 480

    fun process(rawBytes: ByteArray): ProcessedArtwork {
        if (rawBytes.isEmpty()) throw ArtworkValidationException("Uploaded artwork is empty")
        if (rawBytes.size.toLong() > MAX_FILE_BYTES) {
            throw ArtworkValidationException("Uploaded artwork exceeds 10 MB limit")
        }
        val format = detectMagicFormat(rawBytes)
        val decoded = decodeSafely(rawBytes)
        val normalized = normalizeColorModel(decoded, format)
        val originalBytes =
            if (format == AllowedFormat.JPEG) {
                encodeJpeg(normalized, 0.88f)
            } else {
                encode(normalized, format.writeFormatName)
            }
        val thumbImage = scaleThumbnail(normalized)
        val thumbBytes = encodeJpeg(thumbImage, 0.82f)

        return ProcessedArtwork(
            originalBytes = originalBytes,
            thumbnailBytes = thumbBytes,
            contentType = format.outputContentType,
            extension = format.outputExtension,
            width = decoded.width,
            height = decoded.height,
            sha256 = sha256Hex(originalBytes),
        )
    }

    private fun detectMagicFormat(bytes: ByteArray): AllowedFormat {
        if (bytes.size < 12) throw ArtworkValidationException("File too small to be a valid image")
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF
        if (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) return AllowedFormat.JPEG
        if (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) return AllowedFormat.PNG
        if (String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP"
        ) {
            return AllowedFormat.WEBP
        }
        throw ArtworkValidationException("Disallowed or invalid image signature (SVG/non-image rejected)")
    }

    private fun decodeSafely(bytes: ByteArray): BufferedImage {
        try {
            val stream =
                ImageIO.createImageInputStream(ByteArrayInputStream(bytes))
                    ?: throw ArtworkValidationException("Corrupt or unreadable image stream")
            stream.use { iis ->
                val readers = ImageIO.getImageReaders(iis)
                if (!readers.hasNext()) {
                    throw ArtworkValidationException("Corrupt or unsupported image payload")
                }
                val reader = readers.next()
                try {
                    reader.input = iis
                    val w = reader.getWidth(0)
                    val h = reader.getHeight(0)
                    if (w <= 0 || h <= 0 || w > MAX_WIDTH || h > MAX_HEIGHT || w.toLong() * h.toLong() > MAX_PIXELS) {
                        throw ArtworkValidationException(
                            "Image dimensions ${w}x$h exceed maximum bounds (${MAX_WIDTH}x$MAX_HEIGHT, 16 MP)",
                        )
                    }
                    return reader.read(0) ?: throw ArtworkValidationException("Corrupt or unreadable image payload")
                } finally {
                    reader.dispose()
                }
            }
        } catch (ex: ArtworkValidationException) {
            throw ex
        } catch (ex: Exception) {
            throw ArtworkValidationException("Corrupt or unreadable image payload: ${ex.message}")
        }
    }

    private fun normalizeColorModel(
        source: BufferedImage,
        format: AllowedFormat,
    ): BufferedImage {
        val targetType = if (format == AllowedFormat.JPEG) BufferedImage.TYPE_INT_RGB else BufferedImage.TYPE_INT_ARGB
        if (source.type == targetType) return source
        val copy = BufferedImage(source.width, source.height, targetType)
        val g = copy.createGraphics()
        try {
            if (format == AllowedFormat.JPEG) {
                g.color = Color(0x18, 0x16, 0x15)
                g.fillRect(0, 0, source.width, source.height)
            }
            g.drawImage(source, 0, 0, null)
        } finally {
            g.dispose()
        }
        return copy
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

    private fun encode(
        image: BufferedImage,
        formatName: String,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        if (!ImageIO.write(image, formatName, out)) {
            throw ArtworkValidationException("Unable to re-encode image as $formatName")
        }
        return out.toByteArray()
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
}
