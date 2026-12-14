package com.touch.ordering

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CartTest {
    private data class Product(
        override val categoryName: String,
        override val id: String = "coffee",
        override val name: String = "Coffee"
    ) : CartProduct

    private val coffee = Product("Drinks")
    private val medium = CartLine(coffee, 100.0, 1, "Medium")
    private val stock = mapOf("Drinks/coffee" to mapOf("Medium" to 2, "Large" to 4))

    @Test fun `stock caps only the selected category item and size`() {
        val original = listOf(medium, medium.copy(selectedSize = "Large", price = 125.0))
        val more = Cart.add(original, medium.copy(quantity = Int.MAX_VALUE), stock)
        val special = medium.copy(menuItem = Product("Specials"), price = 150.0, quantity = 3)
        val cart = Cart.add(more, special, stock)
        assertEquals(listOf(2, 1, 3), cart.map { it.quantity })
        assertEquals(CartSummary(6, 775.0), Cart.summary(cart))
        assertEquals("Coffee · Large", cart[1].displayName)
        assertEquals(listOf(1, 1), original.map { it.quantity })
        assertEquals(more, Cart.setQuantity(cart, special, 0, stock))
    }

    @Test fun `sold out and invalid additions do not change a pending cart`() {
        val lines = listOf(medium)
        val soldOut = mapOf("Drinks/coffee" to emptyMap<String, Int>())
        assertEquals(lines, Cart.add(lines, medium, soldOut))
        assertEquals(lines, Cart.add(lines, medium.copy(quantity = -1), stock))
        assertEquals(lines, Cart.add(lines, medium.copy(selectedSize = "Small"), stock))
        assertTrue(Cart.setQuantity(lines, medium, 1, soldOut).isEmpty())
        assertTrue(Cart.setQuantity(emptyList(), medium, 1, stock).isEmpty())
    }

    @Test fun `size free products use Medium inventory without a size label`() {
        val plain = medium.copy(selectedSize = "", quantity = 5)
        val lines = Cart.add(emptyList(), plain, stock)
        assertEquals(2, lines.single().quantity)
        assertEquals("Coffee", lines.single().displayName)
        assertEquals(99, Cart.setQuantity(lines, plain, Int.MAX_VALUE, emptyMap()).single().quantity)
        assertEquals("View cart", Cart.summary(emptyList()).buttonLabel)
        assertEquals("View cart · 1 item", Cart.summary(listOf(medium)).buttonLabel)
        assertEquals("View cart · 2 items", Cart.summary(lines).buttonLabel)
    }
}
