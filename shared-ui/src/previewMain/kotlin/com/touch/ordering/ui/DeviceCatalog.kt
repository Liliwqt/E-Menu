package com.touch.ordering.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.touch.ordering.MenuSection
import kotlinx.serialization.json.*

/** One authorized branch. The simulator's public entry point stays fixture-only. */
class DeviceCatalog {
    internal var counter by mutableStateOf<CounterCheckout?>(null)
        private set

    fun enableCounter(storage: CounterStorage? = null, savedBody: String? = null, transport: CounterTransport): Boolean =
        enable(CounterCheckout("company-demo", "branch-test", true, storage, transport::send), storage, savedBody)

    internal fun enableOrdering(
        companyId: String, branchId: String, storage: CounterStorage, savedBody: String?, transport: CounterTransport
    ): Boolean = enable(CounterCheckout(companyId, branchId, false, storage, transport::send), storage, savedBody)

    private fun enable(checkout: CounterCheckout, storage: CounterStorage?, savedBody: String?): Boolean {
        if (counter != null) return false
        if (savedBody != null && (storage == null || !checkout.restore(savedBody))) return false
        counter = checkout
        return true
    }

    internal var sections by mutableStateOf(emptyList<MenuSection<Product>>())
        private set
    internal var stock by mutableStateOf(emptyMap<String, Map<String, Int>>())
        private set

    fun update(categories: String, inventory: String) {
        val items = objectFrom(categories)
        val counts = objectFrom(inventory)
        if (items == null || counts == null) {
            clear()
            return
        }
        sections = items.entries.sortedBy { it.key }.mapNotNull { (category, rows) ->
            val products = rows.fields().mapNotNull { (key, value) ->
                product(category, key, value.fields())
            }.sortedBy { it.name }
            if (products.isEmpty()) null else MenuSection(category, products)
        }
        stock = buildMap {
            for ((category, rows) in counts) for ((id, record) in rows.fields()) {
                put("$category/$id", buildMap {
                    for ((size, count) in record.fields()["sizes"].fields()) {
                        val n = (count.fields()["stock"] ?: count.fields()["currentStock"] ?: count).number() ?: continue
                        if (n % 1.0 == 0.0 && n <= Int.MAX_VALUE) put(size, n.toInt().coerceAtLeast(0))
                    }
                })
            }
        }
    }

    fun clear() {
        counter?.close()
        counter = null
        sections = emptyList()
        stock = emptyMap()
    }
}

private fun objectFrom(text: String) = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
private fun JsonElement?.fields() = (this as? JsonObject).orEmpty()
private fun JsonElement?.number() = (this as? JsonPrimitive)?.doubleOrNull?.takeIf(Double::isFinite)
private fun JsonElement?.text() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }

private fun product(category: String, key: String, row: Map<String, JsonElement>): Product? {
    val id = key // The service prices by database key, not a mutable field in the product.
    if (category.isBlank() || id.isBlank() || '/' in id) return null
    val price = row["price"].number()?.takeIf { it >= 0.0 } ?: return null
    val name = row["name"].text() ?: return null
    val sizes = buildMap {
        for ((size, value) in row["sizes"].fields()) {
            val extra = (value.fields()["priceModifier"] ?: value).number() ?: continue
            if (size.isNotBlank() && (price + extra).isFinite() && price + extra >= 0) put(size, Size(extra))
        }
    }
    if (row["sizes"] != null && sizes.isEmpty()) return null
    val available = row["manualUnavailable"] != JsonPrimitive(true) &&
        (row["available"] == null || row["available"] == JsonPrimitive(true))
    return Product(category, id, name, price, sizes, available)
}

@Composable
internal fun DevicePreview(menu: DeviceCatalog) {
    if (menu.sections.isEmpty() && menu.counter?.pendingTotal == null && menu.counter?.receipt == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No menu items available") }
    } else {
        // Discard stale products and prices on catalog replacement, but keep the cart on stock updates.
        key(menu, menu.sections, menu.counter) {
            PreviewMenu(menu.sections, menu.stock, offline = false, counter = menu.counter)
        }
    }
}
