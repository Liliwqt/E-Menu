package com.touch.ordering

/** Cart and item detail use the same limit. The backend still validates stock and price. */
object MenuQuantityRules {

    /** Hard ceiling on a single line, regardless of stock. */
    const val MAX_ITEM_QUANTITY = 99

    /** Inventory size used for items that have no sizes of their own. */
    const val DEFAULT_STOCK_SIZE = "Medium"

    /** Pass keys in menu order: the first size is the fallback when Medium is absent. */
    fun resolveSize(sizes: Set<String>, requestedSize: String): String = when {
        requestedSize in sizes -> requestedSize
        DEFAULT_STOCK_SIZE in sizes -> DEFAULT_STOCK_SIZE
        else -> sizes.firstOrNull().orEmpty()
    }

    fun effectivePrice(basePrice: Double, priceModifier: Double): Double =
        (basePrice + priceModifier).takeIf(Double::isFinite)?.coerceAtLeast(0.0) ?: 0.0

    /** Which rule is currently the binding limit for a size. */
    enum class LimitSource {
        /** A known, lower stock count for the chosen size. */
        STOCK,

        /** Untracked inventory, or stock above the per-order ceiling. */
        MAX_ORDER_QUANTITY
    }

    /**
     * The effective limit for one size selection.
     *
     * @param maxQuantity maximum selectable quantity (0 means the size is unavailable).
     * @param source whether the limit comes from tracked stock or the per-order ceiling.
     * @param trackedStock known numeric stock for the size, or null when inventory is untracked.
     */
    data class QuantityLimit(
        val maxQuantity: Int,
        val source: LimitSource,
        val trackedStock: Int?
    ) {
        val isAvailable: Boolean get() = maxQuantity > 0
        val isTracked: Boolean get() = trackedStock != null
    }

    /**
     * @param itemStock the per-size stock map for an item, or null when the item has no
     *   inventory record at all (legacy/untracked, available up to the per-order ceiling).
     * @param sizeKey the resolved size, defaulting to [DEFAULT_STOCK_SIZE] when the item has no sizes.
     */
    fun quantityLimit(itemStock: Map<String, Int>?, sizeKey: String): QuantityLimit {
        if (itemStock == null) {
            return QuantityLimit(MAX_ITEM_QUANTITY, LimitSource.MAX_ORDER_QUANTITY, null)
        }
        val stock = itemStock[sizeKey] ?: 0
        return if (stock > MAX_ITEM_QUANTITY) {
            QuantityLimit(MAX_ITEM_QUANTITY, LimitSource.MAX_ORDER_QUANTITY, stock)
        } else {
            QuantityLimit(stock, LimitSource.STOCK, stock)
        }
    }
}
