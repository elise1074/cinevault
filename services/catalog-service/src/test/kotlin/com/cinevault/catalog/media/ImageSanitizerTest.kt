package com.cinevault.catalog.media

import com.cinevault.catalog.domain.ValidationException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class ImageSanitizerTest {
    @Test
    fun `rejects unsupported mime type and maps WEBP staging extension to png`() {
        assertEquals("png", AllowedImageFormat.WEBP.outputExtension)
        assertThrows(ValidationException::class.java) {
            AllowedImageFormat.fromMimeType("image/svg+xml")
        }
    }
}
