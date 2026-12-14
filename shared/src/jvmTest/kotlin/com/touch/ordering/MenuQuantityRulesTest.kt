package com.touch.ordering

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MenuQuantityRulesTest {
    @Test
    fun `fallback respects available sizes and their menu order`() {
        val sizes = linkedSetOf("Small", "Medium", "Large")
        assertEquals("Large", MenuQuantityRules.resolveSize(sizes, "Large"))
        assertEquals("Medium", MenuQuantityRules.resolveSize(sizes, "Other"))
        assertEquals("Small", MenuQuantityRules.resolveSize(sizes - "Medium", "Other"))
        assertEquals("", MenuQuantityRules.resolveSize(emptySet(), "Other"))
    }

    @Test
    fun `invalid size adjustments cannot make the displayed price negative or nonfinite`() {
        assertEquals(125.50, MenuQuantityRules.effectivePrice(100.0, 25.50), 0.0)
        for (modifier in listOf(-101.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertEquals(0.0, MenuQuantityRules.effectivePrice(100.0, modifier), 0.0)
        }
    }

    @Test
    fun `stock at the ceiling binds but higher stock uses the order limit`() {
        val exact = MenuQuantityRules.quantityLimit(mapOf("Small" to 99), "Small")
        assertEquals(MenuQuantityRules.LimitSource.STOCK, exact.source)
        val above = MenuQuantityRules.quantityLimit(mapOf("Small" to 101), "Small")
        assertEquals(MenuQuantityRules.LimitSource.MAX_ORDER_QUANTITY, above.source)
        assertEquals(101, above.trackedStock)
        assertEquals(99, above.maxQuantity)
    }

    @Test
    fun `untracked stock differs from a size missing in tracked stock`() {
        val untracked = MenuQuantityRules.quantityLimit(null, "Large")
        assertNull(untracked.trackedStock)
        assertEquals(99, untracked.maxQuantity)
        assertEquals(0, MenuQuantityRules.quantityLimit(mapOf("Medium" to 4), "Large").maxQuantity)
    }
}
