package com.touch.ordering

/** A host may keep additional catalog fields (images, pricing options) on its product. */
interface CartProduct {
    val categoryName: String
    val id: String
    val name: String
}

typealias InventoryStock = Map<String, Map<String, Int>>

/** Price is the selected size's unit price at the time the line was added. */
data class CartLine<T : CartProduct>(
    val menuItem: T,
    val price: Double,
    val quantity: Int,
    val selectedSize: String = ""
) {
    val subtotal: Double get() = Cart.subtotal(price, quantity)
    val sizeLabel: String? get() = selectedSize.ifBlank { null }
    val displayName: String get() = sizeLabel?.let { "${menuItem.name} · $it" } ?: menuItem.name

    internal fun matches(other: CartLine<*>) = matches(other.menuItem, other.selectedSize)

    internal fun matches(item: CartProduct, size: String): Boolean =
        menuItem.categoryName == item.categoryName && menuItem.id == item.id && selectedSize == size

    fun limit(stock: InventoryStock) = Cart.limit(menuItem, selectedSize, stock)
}

data class CartSummary(val itemCount: Int, val total: Double) {
    val buttonLabel: String get() = when (itemCount) {
        0 -> "View cart"
        1 -> "View cart · 1 item"
        else -> "View cart · $itemCount items"
    }
}

/** Pure edits return a new list so a confirmed order can retain the previous snapshot. */
object Cart {
    fun limit(item: CartProduct, size: String, stock: InventoryStock) = MenuQuantityRules.quantityLimit(
        stock["${item.categoryName}/${item.id}"], size.ifEmpty { MenuQuantityRules.DEFAULT_STOCK_SIZE }
    )

    fun <T : CartProduct> add(
        lines: List<CartLine<T>>, addition: CartLine<T>, stock: InventoryStock
    ): List<CartLine<T>> {
        val cap = addition.limit(stock).maxQuantity
        if (addition.quantity <= 0 || cap <= 0) return lines
        val index = lines.indexOfFirst { it.matches(addition) }
        val count = addition.quantity.coerceAtMost(cap)
        if (index < 0) return lines + addition.copy(quantity = count)
        val original = lines[index]
        val quantity = original.quantity.coerceAtMost(cap - count) + count
        return lines.toMutableList().apply { this[index] = original.copy(quantity = quantity) }
    }

    fun <T : CartProduct> setQuantity(
        lines: List<CartLine<T>>, target: CartLine<T>, quantity: Int, stock: InventoryStock
    ): List<CartLine<T>> {
        val index = lines.indexOfFirst { it.matches(target) }
        if (index < 0) return lines
        val count = quantity.coerceAtMost(target.limit(stock).maxQuantity)
        return lines.toMutableList().apply {
            if (count <= 0) removeAt(index) else this[index] = this[index].copy(quantity = count)
        }
    }

    fun subtotal(price: Double, quantity: Int): Double = price * quantity.coerceAtLeast(0)

    fun summary(lines: List<CartLine<*>>): CartSummary {
        var count = 0
        var total = 0.0
        for (line in lines) {
            count += line.quantity
            total += line.subtotal
        }
        return CartSummary(count, total)
    }
}
