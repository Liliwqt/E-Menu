package com.example.androidkiosk.model

import org.junit.Assert.assertTrue
import org.junit.Test

class QrImageDataTest {
    @Test fun embeddedRasterDecodesLocally() {
        val image = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAAC0lEQVR4nGP4DwQACfsD/fteaysAAAAASUVORK5CYII="
        assertTrue(QrImageData.decode(image).isNotEmpty())
    }
    @Test fun urlsAndActiveContentCannotBeFetchedOrSavedAsPaymentImages() {
        for (source in listOf("https://example.com/qr.png", "file:///etc/passwd", "data:image/svg+xml;base64,PHN2Zz4=", "data:image/png;base64,aHRtbA==")) {
            assertTrue(runCatching { QrImageData.decode(source) }.isFailure)
        }
    }
    @Test fun oversizedImagesAreRejectedBeforeDecoding() {
        assertTrue(runCatching { QrImageData.decode("data:image/png;base64," + "A".repeat(1_000_000)) }.isFailure)
    }
}
