package com.example.androidkiosk.ui.menu

import com.touch.ordering.Cart
import com.example.androidkiosk.model.CartItem
import java.util.Locale

/**
 * Pure formatting for cart lines. Shared by the cart, checkout,
 * and item detail overlay so prices, totals, and labels never disagree between screens.
 */
object CartPresentation {

    /** Formats a peso amount, guarding against non-finite values. */
    fun formatPrice(amount: Double): String =
        "₱" + String.format(Locale.getDefault(), "%.2f", amount.takeIf(Double::isFinite) ?: 0.0)

    /** Line subtotal using the size-adjusted unit price held on the cart item. */
    fun lineSubtotal(cartItem: CartItem): Double = cartItem.subtotal

    /**
     * Line subtotal for the item detail overlay, where there is no [CartItem] yet — the unit
     * price is the size-adjusted effective price and the quantity is what the stepper holds.
     *
     * The overlay previously showed the unit price beside a quantity control, so a customer
     * setting quantity to 3 still read a single-item price.
     */
    fun lineSubtotal(effectivePrice: Double, quantity: Int): Double =
        Cart.subtotal(effectivePrice, quantity)

    /** Sum of every line subtotal. */
    fun cartTotal(cartItems: List<CartItem>): Double = Cart.summary(cartItems).total

    /** Total number of individual items across every line. */
    fun cartItemCount(cartItems: List<CartItem>): Int = Cart.summary(cartItems).itemCount

    /** Selected size label, or null when no size applies. */
    fun sizeLabel(cartItem: CartItem): String? = cartItem.sizeLabel

    /** Display name that keeps different sizes visibly distinct (e.g. "Coffee · Large"). */
    fun displayName(cartItem: CartItem): String = cartItem.displayName
}
