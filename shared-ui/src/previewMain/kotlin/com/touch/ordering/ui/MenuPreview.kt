package com.touch.ordering.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.touch.ordering.*
import kotlin.math.roundToLong

private enum class CartPage { MENU, EDIT, REVIEW }

internal data class Size(override val priceModifier: Double) : MenuSize
internal data class Product(
    override val categoryName: String,
    override val id: String,
    override val name: String,
    override val price: Double,
    override val sizes: Map<String, Size> = emptyMap(),
    override val available: Boolean = true
) : MenuProduct

private val latte = Product("Drinks", "latte", "Iced latte", 120.0,
    mapOf("Medium" to Size(0.0), "Large" to Size(25.0), "Small" to Size(0.0)))
private val bun = Product("Bakery", "bun", "Cinnamon bun", 75.0)
private val sampleSections = menuSections(listOf(latte, bun), listOf(
    MenuSection("Drinks", listOf(latte, Product("Drinks", "tea", "Lemon iced tea", 85.0),
        Product("Drinks", "coffee", "Cold brew", 110.0, available = false))),
    MenuSection("Bakery", listOf(bun, Product("Bakery", "roll", "Cheese roll", 55.0)))
))
private val sampleStock = mapOf("Drinks/latte" to mapOf("Medium" to 8, "Large" to 2, "Small" to 0))
internal val colors = lightColorScheme(
    primary = Color(0xFF5D4037), onPrimary = Color.White,
    secondaryContainer = Color(0xFFF0E4DA), onSecondaryContainer = Color(0xFF4E342E),
    surface = Color(0xFFFFFBF7), onSurface = Color(0xFF2C1B14),
    onSurfaceVariant = Color(0xFF5D4037), outline = Color(0xFF89746B),
    outlineVariant = Color(0xFFD7CCC8)
)

private fun pesos(amount: Double): String {
    val cents = (amount * 100).roundToLong()
    return "₱${cents / 100}.${(cents % 100).toString().padStart(2, '0')}"
}

/** In-memory preview only: no authentication, network, persistence or checkout service. */
@Composable
internal fun MenuPreview() = PreviewMenu(sampleSections, sampleStock, offline = true)

@Composable
internal fun PreviewMenu(
    sections: List<MenuSection<Product>>, stock: Map<String, Map<String, Int>>, offline: Boolean,
    counter: CounterCheckout? = null
) {
    var section by remember { mutableStateOf(sections.firstOrNull()) }
    var detail by remember { mutableStateOf<Product?>(null) }
    var page by remember { mutableStateOf(CartPage.MENU) }
    var lines by remember { mutableStateOf(emptyList<CartLine<Product>>()) }
    var name by rememberCheckoutName(lines)
    val draft = remember(lines, name) { CheckoutDraft(lines, name) }
    val summary = draft.summary
    val live = counter?.testOrder == false
    val orderLabel = if (live) "Order" else "Test order"
    MaterialTheme(colorScheme = colors, shapes = Shapes(extraLarge = RoundedCornerShape(10.dp))) {
        Surface(Modifier.fillMaxSize()) {
            BoxWithConstraints(contentAlignment = Alignment.TopCenter, modifier = Modifier.safeDrawingPadding()) {
                val columns = catalogColumns(maxWidth.value.toInt(), LocalDensity.current.fontScale)
                Column(Modifier.widthIn(max = 680.dp).fillMaxSize().padding(24.dp)) {
                    val pending = counter?.pendingTotal
                    if (pending != null) {
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                            val title = when {
                                counter.sending -> if (live) "Sending order…" else "Sending test order…"
                                counter.needsCleanup -> counter.receipt?.let { "$orderLabel ${it.number} · Unpaid" }
                                    ?: "Order not accepted"
                                else -> "Order not confirmed"
                            }
                            Text(title, style = MaterialTheme.typography.headlineMedium)
                            Text("Total: ${pesos(pending)}", Modifier.padding(vertical = 16.dp))
                            if (counter.needsCleanup) Text("Ask staff to unlock device storage. Retrying won’t send the order again.")
                            else if (!counter.sending) Text("Retry sends the same order. If it was already accepted, you’ll get the original receipt.")
                        }
                        if (!counter.sending) PreviewButton(
                            if (counter.needsCleanup) "Retry storage" else "Retry same order", onClick = counter::retry
                        )
                        return@Column
                    }
                    val receipt = counter?.receipt
                    if (receipt != null) {
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                            Text("$orderLabel ${receipt.number}", style = MaterialTheme.typography.headlineMedium)
                            Text("Unpaid · Pay at Counter", Modifier.padding(vertical = 16.dp).orderConfirmation())
                            Text("Total: ${pesos(receipt.total)}", style = MaterialTheme.typography.titleLarge)
                        }
                        PreviewButton("Done") {
                            lines = emptyList()
                            page = CartPage.MENU
                            counter.done()
                        }
                        return@Column
                    }
                    val product = detail
                    val title = when (page) {
                        CartPage.MENU -> product?.name ?: "Menu"
                        CartPage.EDIT -> "Your cart"
                        CartPage.REVIEW -> "Order for ${draft.customerName}"
                    }
                    val scroll = rememberScrollState()
                    LaunchedEffect(page, product, section) { scroll.scrollTo(0) }
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)) {
                        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Text(when {
                            offline -> "Offline preview · Sample items only"
                            live -> "Pay at the counter after placing your order."
                            counter != null -> "Local emulator · Test orders only"
                            else -> "Local emulator · Checkout unavailable"
                        }, color = colors.onSurfaceVariant)
                        Spacer(Modifier.height(24.dp))
                        when {
                            page == CartPage.REVIEW -> {
                                draft.items.forEach { CheckoutLine(it, ::pesos, Modifier.padding(vertical = 8.dp)) }
                                HorizontalDivider()
                                OrderTotal(summary)
                                if (counter != null) {
                                    Text("Pay at Counter · No payment taken", Modifier.padding(vertical = 16.dp))
                                    val inStock = lines.all { it.quantity <= it.limit(stock).maxQuantity }
                                    val message = when {
                                        !inStock -> "Stock changed. Edit your cart to continue."
                                        lines.size > 99 -> "Choose up to 99 different items per order."
                                        else -> counter.rejection
                                    }
                                    if (message != null) Text(message, Modifier.padding(bottom = 16.dp), color = colors.error)
                                    PreviewButton(if (live) "Place order" else "Place test order", inStock && lines.size <= 99) { counter.submit(draft) }
                                } else {
                                    Text("No order will be sent or payment taken.", Modifier.padding(vertical = 16.dp))
                                    PreviewButton("Finish preview") {
                                        lines = emptyList()
                                        page = CartPage.MENU
                                    }
                                }
                            }
                            page == CartPage.EDIT -> {
                                CartReview(lines, summary, stock) { line, quantity ->
                                    lines = Cart.setQuantity(lines, line, quantity, stock)
                                }
                                if ((offline || counter != null) && lines.isNotEmpty()) {
                                    CheckoutNameField(name, { name = it }, draft,
                                        Modifier.padding(vertical = 16.dp).testTag("checkoutName"))
                                    PreviewButton("Review order", draft.canConfirm) { page = CartPage.REVIEW }
                                }
                            }
                            product != null -> ProductDetails(product, lines, stock) {
                                lines = Cart.add(lines, it, stock)
                                detail = null
                            }
                            else -> section?.let { BrowseMenu(sections, it, stock, columns, { section = it }, { detail = it }) }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    // The detail view replaces the button, so observe the count outside that branch.
                    val cartTint = cartChangeTint(summary.itemCount)
                    if (page != CartPage.MENU || product != null) {
                        OutlinedButton(
                            onClick = {
                                counter?.edit()
                                page = if (page == CartPage.REVIEW) CartPage.EDIT else CartPage.MENU
                                detail = null
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            shape = MaterialTheme.shapes.small
                        ) { Text(if (page == CartPage.REVIEW) "Edit cart" else "Back to menu") }
                    } else {
                        val cartColors = if (summary.itemCount == 0) ButtonDefaults.filledTonalButtonColors()
                            else ButtonDefaults.buttonColors()
                        CartSummaryButton(summary, pesos(summary.total), cartColors,
                            onViewCart = { page = CartPage.EDIT }, modifier = Modifier.fillMaxWidth(), updateTint = cartTint)
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowseMenu(
    sections: List<MenuSection<Product>>, section: MenuSection<Product>,
    stock: Map<String, Map<String, Int>>, columns: Int,
    select: (MenuSection<Product>) -> Unit, open: (Product) -> Unit
) {
    CatalogTabs(sections, sections.indexOf(section), { select(sections[it]) })
    HorizontalDivider()
    section.items.chunked(columns).forEach { row ->
        Spacer(Modifier.height(16.dp))
        CatalogRow(row, columns) { product, modifier ->
            Surface(modifier, shape = MaterialTheme.shapes.small, border = BorderStroke(1.dp, colors.outlineVariant)) {
                val price = pesos(product.price)
                val counts = stock["${product.categoryName}/${product.id}"]
                val sizes = product.sizes.keys.ifEmpty { setOf(MenuQuantityRules.DEFAULT_STOCK_SIZE) }
                val soldOut = sizes.none { MenuQuantityRules.quantityLimit(counts, it).isAvailable }
                CatalogCard(
                    if (soldOut) product.copy(available = false) else product,
                    if (product.sizes.isEmpty()) price else "From $price", { open(product) },
                    sizeHint = if (product.sizes.isEmpty()) null else "Choose a size",
                    unavailableLabel = "Sold out"
                )
            }
        }
    }
}

@Composable
private fun ProductDetails(
    product: Product, lines: List<CartLine<Product>>, stock: Map<String, Map<String, Int>>,
    add: (CartLine<Product>) -> Unit
) {
    val details = rememberProductDetails(product, stock["${product.categoryName}/${product.id}"], lines)
    ProductOptions(details, ::pesos)
    ProductActions(details, add, Modifier.padding(top = 16.dp)) { enabled, onAdd ->
        val line = details.choice.line
        val total = line?.takeIf { it.quantity > 1 }?.let { "${pesos(it.subtotal)} total" }
        PreviewButton("Add to cart", enabled, total, onAdd)
    }
}

@Composable
private fun CartReview(
    lines: List<CartLine<Product>>, summary: CartSummary, stock: Map<String, Map<String, Int>>,
    update: (CartLine<Product>, Int) -> Unit
) {
    if (lines.isEmpty()) {
        Text("Your cart is empty")
        return
    }
    lines.forEach { line ->
        EditableCartLine(
            line, line.limit(stock), ::pesos,
            onQuantityChange = { update(line, it) },
            modifier = Modifier.padding(vertical = 12.dp)
        )
        HorizontalDivider()
    }
    OrderTotal(summary)
}

@Composable
private fun PreviewButton(label: String, enabled: Boolean = true, total: String? = null, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally)) {
            Text(label, fontWeight = FontWeight.SemiBold)
            if (total != null) Text(total, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun OrderTotal(summary: CartSummary) {
    Text("Total: ${pesos(summary.total)}", Modifier.padding(top = 24.dp), style = MaterialTheme.typography.titleLarge)
}
