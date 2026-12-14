package com.example.androidkiosk.model

import com.touch.ordering.CartLine
import com.touch.ordering.MenuProduct
import com.touch.ordering.MenuSection
import com.touch.ordering.MenuSize
import com.google.firebase.database.Exclude
import com.google.firebase.database.PropertyName
import kotlinx.serialization.Serializable

/** A single size option for a drink item. */
@Serializable
data class SizeOption(override val priceModifier: Double = 0.0) : MenuSize

data class MenuItem(
    override val id: String = "",
    /** Category this item belongs to. Populated from the entity, not from Firebase directly. */
    @get:Exclude override val categoryName: String = "",
    override val name: String = "",
    override val price: Double = 0.0,
    val imageUrl: String = "",
    override val available: Boolean = true,
    @get:PropertyName("isBestSeller")
    var isBestSeller: Boolean = false,
    /** Size options keyed by size name ("Medium", "Large"). Populated from the entity. */
    @get:Exclude override val sizes: Map<String, SizeOption> = emptyMap()
) : MenuProduct

typealias CategoryWithItems = MenuSection<MenuItem>

typealias CartItem = CartLine<MenuItem>

enum class PaymentMethod {
    QR_CODE,
    MANUAL_QR,
    COUNTER
}

enum class PaymentStatus {
    CUSTOMER_REPORTED_PAID,
    PAY_AT_COUNTER
}

data class QrCheckoutSession(
    val orderId: String,
    val orderNumber: String,
    val total: Double,
    val status: String,
    val expiresAt: Long,
    val qrImage: String? = null
) {
    val isPaid: Boolean get() = status == "paid"
    val isPending: Boolean get() = status in setOf("creating", "awaiting_payment", "processing", "cancel_requested")
}

data class Order(
    val id: String,
    val orderNumber: String,
    val customerName: String = "",
    val items: List<CartItem>,
    val total: Double,
    val paymentMethod: PaymentMethod? = null,
    val paymentStatus: PaymentStatus? = null,
    val manualQrRevision: String? = null
)
