package com.example.androidkiosk.model

import java.util.Base64

/** Payment images are embedded rasters; saving or displaying them never fetches a URL. */
object QrImageData {
    fun decode(source: String): ByteArray {
        require(source.length <= 1_000_000) { "QR image is too large" }
        require(source.matches(Regex("data:image/(png|jpeg);base64,[A-Za-z0-9+/]+={0,2}"))) { "Unsupported QR image" }
        val bytes = Base64.getDecoder().decode(source.substringAfter(','))
        val png = bytes.size >= 8 && bytes.copyOfRange(0, 8).contentEquals(
            byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
        )
        val jpeg = bytes.size >= 3 && bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte() && bytes[2] == 0xff.toByte()
        require((png && source.startsWith("data:image/png;")) || (jpeg && source.startsWith("data:image/jpeg;"))) { "Invalid raster QR image" }
        return bytes
    }
}
