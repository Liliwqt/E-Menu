package com.touch.ordering

/** Reviewed cart and customer input, before the host assigns an order ID or payment method. */
class CheckoutDraft<T : CartProduct>(lines: List<CartLine<T>>, name: String) {
    val items = lines.toList()
    val summary = Cart.summary(items)
    val customerName = name.trim()
    val nameError: String? = when {
        customerName.isEmpty() -> "Customer name is required"
        customerName.length > MAX_NAME_LENGTH -> "Customer name must be $MAX_NAME_LENGTH characters or fewer"
        else -> null
    }
    val canConfirm = items.isNotEmpty() && nameError == null

    private companion object {
        const val MAX_NAME_LENGTH = 80
    }
}
