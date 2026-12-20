package com.rtiqa.backend.tutor

import io.ktor.http.HttpStatusCode
import java.io.ByteArrayOutputStream
import java.util.Base64
import javax.imageio.ImageIO
import javax.imageio.stream.MemoryCacheImageInputStream
import javax.imageio.stream.MemoryCacheImageOutputStream

// Decode a single bounded JPEG and emit pixels only. No metadata, original file or disk cache.
internal fun sanitizedImage(encoded: String): String {
    if (encoded.length !in 4..350_000) reject(HttpStatusCode.BadRequest)
    return try {
        val bytes = Base64.getDecoder().decode(encoded)
        val reader = ImageIO.getImageReadersByFormatName("JPEG").next()
        try {
            MemoryCacheImageInputStream(bytes.inputStream()).use { input ->
                reader.setInput(input, true, true)
                require(reader.getWidth(0) in 1..1280 && reader.getHeight(0) in 1..1280)
                val pixels = reader.read(0)
                val buffer = ByteArrayOutputStream()
                MemoryCacheImageOutputStream(buffer).use { stream ->
                    check(ImageIO.write(pixels, "jpeg", stream))
                }
                require(buffer.size() <= 320_000)
                Base64.getEncoder().encodeToString(buffer.toByteArray())
            }
        } finally {
            reader.dispose()
        }
    } catch (_: Exception) { reject(HttpStatusCode.BadRequest) }
}
