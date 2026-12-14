package com.example.androidkiosk.model

/** A branch's static merchant QR. It cannot establish payment confirmation. */
data class ManualPaymentQr(val revision: String, val imageData: String, val label: String) {
    companion object {
        fun fromValue(value: Any?): ManualPaymentQr? = runCatching {
            val fields = value as? Map<*, *> ?: return null
            if (fields["enabled"] != true) return null
            val revision = fields["revision"] as? String ?: return null
            if (!revision.matches(Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}"))) return null
            val label = (fields["label"] as? String)?.trim() ?: return null
            if (label.isBlank() || label.length > 80 || label.any { it.code < 32 }) return null
            val image = fields["imageData"] as? String ?: return null
            if (image.length > 683000) return null
            QrImageData.decode(image)
            ManualPaymentQr(revision, image, label)
        }.getOrNull()
    }
}
