package com.touch.ordering

import org.junit.Assert.assertEquals
import org.junit.Test

class MenuTest {
    private data class Item(
        override val categoryName: String,
        override val id: String = "tea",
        override val name: String = "Tea"
    ) : MenuProduct {
        override val price = 90.0
        override val available = true
        override val sizes = mapOf("Large" to Size(25.0), "Medium" to Size(0.0))
    }
    private data class Size(override val priceModifier: Double) : MenuSize

    @Test fun `detail and cart agree on price and quantity after size or inventory changes`() {
        val tea = Item("Drinks")
        val stock = mapOf("Large" to 2, "Medium" to 4)
        val choice = ProductSelection(tea, stock, "Large", 4)
        assertEquals(CartLine(tea, 115.0, 2, "Large"), choice.line)
        assertEquals(230.0, choice.line!!.subtotal, 0.0)
        assertEquals(null, ProductSelection(tea, emptyMap(), "Large").line)
        assertEquals(null, ProductSelection(tea, stock, "Large", 0).line)
        assertEquals(CartLine(tea, 90.0, 1, "Medium"), ProductSelection(tea, null, "Old size").line)
    }

    @Test fun `featured items lead without hiding an actual Best Sellers category or changing product identity`() {
        val tea = Item("Drinks")
        val special = Item("best SELLERS")
        val categories = listOf(MenuSection("Drinks", listOf(tea)), MenuSection("best SELLERS", listOf(special)))
        val sections = menuSections(listOf(tea, special), categories)
        assertEquals(listOf("Best Sellers", "Drinks"), sections.map { it.categoryName })
        assertEquals(listOf(tea, special), sections.first().items)
        assertEquals(categories, menuSections(emptyList(), categories))
        assertEquals(listOf(tea, special), menuSections(listOf(tea), categories).first().items)
    }
}
