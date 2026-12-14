package com.example.androidkiosk.model

import org.junit.Assert.*
import org.junit.Test

class ManualPaymentQrTest {
    private val record = mapOf("enabled" to true, "revision" to "11111111-1111-4111-8111-111111111111", "label" to "GCash",
        "imageData" to "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAAC0lEQVR4nGP4DwQACfsD/fteaysAAAAASUVORK5CYII=")

    @Test fun onlyEnabledEmbeddedBranchQrIsOffered() {
        assertEquals("GCash", ManualPaymentQr.fromValue(record)?.label)
        assertNull(ManualPaymentQr.fromValue(record + ("enabled" to false)))
        assertNull(ManualPaymentQr.fromValue(null))
        assertNull(ManualPaymentQr.fromValue(record + ("imageData" to "https://example.test/qr.png")))
        assertNull(ManualPaymentQr.fromValue(record + ("revision" to "other/path")))
        assertNull(ManualPaymentQr.fromValue(record + ("label" to "")))
    }
}
