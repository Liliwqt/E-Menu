package com.touch.ordering.ui

import com.touch.ordering.CartProduct
import com.touch.ordering.MenuQuantityRules
import com.touch.ordering.ProductSelection

object QuantityLabels {
    fun availabilityText(choice: ProductSelection<*>): String = when {
        !choice.limit.isAvailable -> "Out of stock"
        choice.remaining == 0 -> "No more available for this order"
        choice.inCart == 0 -> availabilityText(choice.limit)
        choice.limit.source == MenuQuantityRules.LimitSource.STOCK ->
            "${choice.inCart} in cart · ${choice.remaining} more available"
        else -> "${choice.inCart} in cart · ${availabilityText(choice.limit)}"
    }

    /** "Medium" or "" — used to build accessible control labels. */
    private fun sizeSuffix(selectedSize: String): String =
        if (selectedSize.isBlank()) "" else " ($selectedSize)"

    /** Accessible label for a decrease control, including item name and selected size. */
    fun decreaseContentDescription(item: CartProduct, selectedSize: String): String =
        "Decrease quantity of ${item.name}${sizeSuffix(selectedSize)}"

    /**
     * Accessible label for an increase control, including item name, selected size, and — when the
     * control is disabled at the limit — why it is disabled.
     */
    fun increaseContentDescription(
        item: CartProduct,
        selectedSize: String,
        atLimit: Boolean,
        limit: MenuQuantityRules.QuantityLimit
    ): String {
        val base = "Increase quantity of ${item.name}${sizeSuffix(selectedSize)}"
        if (!atLimit) return base
        return when {
            limit.maxQuantity <= 0 -> "$base, unavailable"
            limit.source == MenuQuantityRules.LimitSource.STOCK ->
                "$base, maximum reached, only ${limit.maxQuantity} in stock"
            else -> "$base, maximum reached, ${limit.maxQuantity} per order"
        }
    }

    /** Text shown when numeric inventory is unavailable for an item. */
    const val UNKNOWN_AVAILABILITY = "Availability checked when ordering"

    /**
     * Stock line for the item detail overlay.
     *
     * "1 available" read ambiguously against the price and the quantity stepper — it was
     * unclear whether it meant one in stock, one on hand for this size, or one allowed per
     * order. It is the count for the *selected size*, so it says so.
     */
    fun availabilityText(limit: MenuQuantityRules.QuantityLimit): String {
        val stock = limit.trackedStock ?: return UNKNOWN_AVAILABILITY
        return if (stock > 0) "$stock left in stock" else "Out of stock"
    }
}
