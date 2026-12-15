package com.touch.ordering

interface MenuSize {
    val priceModifier: Double
}

interface MenuProduct : CartProduct {
    val price: Double
    val available: Boolean
    val sizes: Map<String, MenuSize>
}

/** Recompute on inventory updates. The stepper shows one even when adding is disabled. */
class ProductSelection<T : MenuProduct>(
    item: T, stockBySize: Map<String, Int>?, requestedSize: String = "", requestedQuantity: Int = 1,
    cart: List<CartLine<T>> = emptyList()
) {
    val size = MenuQuantityRules.resolveSize(item.sizes.keys, requestedSize)
    val limit = MenuQuantityRules.quantityLimit(stockBySize, size.ifEmpty { MenuQuantityRules.DEFAULT_STOCK_SIZE })
    val inCart = cart.firstOrNull { it.matches(item, size) }?.quantity ?: 0
    val remaining = (limit.maxQuantity.coerceAtLeast(0) - inCart).coerceAtLeast(0)
    val price = MenuQuantityRules.effectivePrice(item.price, item.sizes[size]?.priceModifier ?: 0.0)
    val quantity = requestedQuantity.coerceIn(1, remaining.coerceAtLeast(1))
    val line = if (item.available && remaining > 0 && requestedQuantity > 0) {
        CartLine(item, price, quantity, size)
    } else null
}

data class MenuSection<T : CartProduct>(val categoryName: String, val items: List<T>)

/** Featured products keep their original category for stock and order lookup. */
fun <T : CartProduct> menuSections(
    bestSellers: List<T>, categories: List<MenuSection<T>>
): List<MenuSection<T>> {
    if (bestSellers.isEmpty()) return categories
    val title = "Best Sellers"
    val (matching, others) = categories.partition { it.categoryName.equals(title, ignoreCase = true) }
    val featured = (bestSellers + matching.flatMap { it.items }).distinctBy { it.categoryName to it.id }
    return listOf(MenuSection(title, featured)) + others
}
