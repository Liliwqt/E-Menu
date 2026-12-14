package com.touch.ordering

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckoutDraftTest {
    private val item = object : CartProduct {
        override val categoryName = "Drinks"
        override val id = "latte"
        override val name = "Latte"
    }
    private val line = CartLine(item, 125.0, 2)

    @Test fun `confirmation requires a cart and a trimmed name of at most 80 characters`() {
        assertFalse(CheckoutDraft(emptyList<CartLine<CartProduct>>(), "Guest").canConfirm)
        assertFalse(CheckoutDraft(listOf(line), "   ").canConfirm)
        val tooLong = CheckoutDraft(listOf(line), "a".repeat(81))
        assertFalse(tooLong.canConfirm)
        assertEquals("Customer name must be 80 characters or fewer", tooLong.nameError)
        val valid = CheckoutDraft(listOf(line), "  ${"a".repeat(80)}  ")
        assertTrue(valid.canConfirm)
        assertNull(valid.nameError)
        assertEquals("a".repeat(80), valid.customerName)
    }

    @Test fun `draft retains reviewed lines and total after the cart changes`() {
        val cart = mutableListOf(line)
        val draft = CheckoutDraft(cart, " Guest ")
        cart.clear()
        assertEquals(listOf(line), draft.items)
        assertEquals(CartSummary(2, 250.0), draft.summary)
        assertTrue(draft.canConfirm)
    }
}
