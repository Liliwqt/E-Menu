package com.touch.ordering.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.touch.ordering.*
import kotlin.math.roundToLong

private enum class CartPage { MENU, EDIT, REVIEW }

private data class Size(override val priceModifier: Double) : MenuSize
private data class Product(
    override val categoryName: String,
    override val id: String,
    override val name: String,
    override val price: Double,
    override val sizes: Map<String, Size> = emptyMap(),
    override val available: Boolean = true
) : MenuProduct

private val latte = Product("Drinks", "latte", "Iced latte", 120.0, mapOf("Medium" to Size(0.0), "Large" to Size(25.0)))
private val bun = Product("Bakery", "bun", "Cinnamon bun", 75.0)
private val sections = menuSections(listOf(latte, bun), listOf(
    MenuSection("Drinks", listOf(latte, Product("Drinks", "tea", "Lemon iced tea", 85.0),
        Product("Drinks", "coffee", "Cold brew", 110.0, available = false))),
    MenuSection("Bakery", listOf(bun, Product("Bakery", "roll", "Cheese roll", 55.0)))
))
private val stock = mapOf("Drinks/latte" to mapOf("Medium" to 8, "Large" to 2))
private val colors = lightColorScheme(
    primary = Color(0xFF5D4037), onPrimary = Color.White,
    surface = Color(0xFFFFFBF7), onSurface = Color(0xFF2C1B14),
    onSurfaceVariant = Color(0xFF5D4037), outlineVariant = Color(0xFFD7CCC8)
)

private fun pesos(amount: Double): String {
    val cents = (amount * 100).roundToLong()
    return "₱${cents / 100}.${(cents % 100).toString().padStart(2, '0')}"
}

/** In-memory preview only: no authentication, network, persistence or checkout service. */
@Composable
internal fun MenuPreview() {
    var section by remember { mutableStateOf(sections.first()) }
    var detail by remember { mutableStateOf<Product?>(null) }
    var page by remember { mutableStateOf(CartPage.MENU) }
    var lines by remember { mutableStateOf(emptyList<CartLine<Product>>()) }
    var name by rememberCheckoutName(lines)
    val draft = remember(lines, name) { CheckoutDraft(lines, name) }
    val summary = draft.summary
    MaterialTheme(colorScheme = colors, shapes = Shapes(extraLarge = RoundedCornerShape(10.dp))) {
        Surface(Modifier.fillMaxSize()) {
            Box(contentAlignment = Alignment.TopCenter, modifier = Modifier.safeDrawingPadding()) {
                Column(Modifier.widthIn(max = 680.dp).fillMaxSize().padding(24.dp)) {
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
                        Text("Offline preview · Sample items only", color = colors.onSurfaceVariant)
                        Spacer(Modifier.height(24.dp))
                        when {
                            page == CartPage.REVIEW -> {
                                draft.items.forEach { CheckoutLine(it, ::pesos, Modifier.padding(vertical = 8.dp)) }
                                HorizontalDivider()
                                OrderTotal(summary)
                                Text("No order will be sent or payment taken.", Modifier.padding(vertical = 16.dp))
                                PreviewButton("Finish preview") {
                                    lines = emptyList()
                                    page = CartPage.MENU
                                }
                            }
                            page == CartPage.EDIT -> {
                                CartReview(lines, summary) { line, quantity ->
                                    lines = Cart.setQuantity(lines, line, quantity, stock)
                                }
                                if (lines.isNotEmpty()) {
                                    CheckoutNameField(name, { name = it }, draft, Modifier.padding(vertical = 16.dp))
                                    PreviewButton("Review order", draft.canConfirm) { page = CartPage.REVIEW }
                                }
                            }
                            product != null -> ProductDetails(product, lines) {
                                lines = Cart.add(lines, it, stock)
                                detail = null
                            }
                            else -> BrowseMenu(section, { section = it }, { detail = it })
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    if (page != CartPage.MENU || product != null) {
                        OutlinedButton(
                            onClick = {
                                page = if (page == CartPage.REVIEW) CartPage.EDIT else CartPage.MENU
                                detail = null
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            shape = MaterialTheme.shapes.small
                        ) { Text(if (page == CartPage.REVIEW) "Edit cart" else "Back to menu") }
                    } else {
                        CartSummaryButton(summary, pesos(summary.total), ButtonDefaults.buttonColors(),
                            onViewCart = { page = CartPage.EDIT }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

/** Let the second group wrap before it can crowd the product name. */
@Composable
private fun MenuRow(modifier: Modifier, content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        itemVerticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

@Composable
private fun BrowseMenu(section: MenuSection<Product>, select: (MenuSection<Product>) -> Unit, open: (Product) -> Unit) {
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        sections.forEach { tab ->
            val active = tab == section
            Column(Modifier.selectable(active, role = Role.Tab, onClick = { select(tab) }).width(IntrinsicSize.Max)) {
                Text(tab.categoryName, Modifier.padding(vertical = 14.dp, horizontal = 4.dp),
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                HorizontalDivider(thickness = 2.dp, color = if (active) colors.primary else Color.Transparent)
            }
        }
    }
    HorizontalDivider()
    section.items.forEach { product ->
        MenuRow(Modifier.clickable(enabled = product.available, role = Role.Button) { open(product) }
            .padding(vertical = 20.dp)) {
            Column(Modifier.padding(end = 16.dp)) {
                Text(product.name, style = MaterialTheme.typography.titleMedium)
                if (product.sizes.isNotEmpty()) Text("Choose a size", style = MaterialTheme.typography.bodyMedium)
            }
            Text(when {
                !product.available -> "Sold out"
                product.sizes.isNotEmpty() -> "From ${pesos(product.price)}"
                else -> pesos(product.price)
            }, color = colors.onSurfaceVariant)
        }
        HorizontalDivider()
    }
}

@Composable
private fun ProductDetails(product: Product, lines: List<CartLine<Product>>, add: (CartLine<Product>) -> Unit) {
    var size by remember(product) { mutableStateOf("") }
    var quantity by remember(product, size) { mutableIntStateOf(1) }
    val choice = ProductSelection(product, stock["${product.categoryName}/${product.id}"], size, quantity, lines)
    if (product.sizes.isEmpty()) Text(pesos(choice.price), style = MaterialTheme.typography.titleLarge)
    Column(Modifier.selectableGroup()) {
        product.sizes.forEach { (name, option) ->
            val selected = choice.size == name
            MenuRow(Modifier.selectable(selected, role = Role.RadioButton, onClick = { size = name })
                .heightIn(min = 56.dp).padding(vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected, onClick = null)
                    Text(name, Modifier.padding(horizontal = 12.dp))
                }
                Text(pesos(MenuQuantityRules.effectivePrice(product.price, option.priceModifier)))
            }
        }
    }
    val line = choice.line
    Text(QuantityLabels.availabilityText(choice), color = colors.onSurfaceVariant)
    MenuRow(Modifier.padding(vertical = 16.dp)) {
        QuantityStepper(product, choice.size, choice.quantity, choice.limit, { quantity = it },
            maximum = choice.remaining, enabled = line != null)
        if (line != null && line.quantity > 1) {
            Text("${pesos(line.subtotal)} total", style = MaterialTheme.typography.titleMedium)
        }
    }
    PreviewButton("Add to cart", enabled = line != null) { line?.let(add) }
}

@Composable
private fun CartReview(lines: List<CartLine<Product>>, summary: CartSummary, update: (CartLine<Product>, Int) -> Unit) {
    if (lines.isEmpty()) {
        Text("Your cart is empty")
        return
    }
    lines.forEach { line ->
        CheckoutLine(line, ::pesos, Modifier.padding(top = 12.dp))
        val limit = line.limit(stock)
        MenuRow(Modifier.padding(vertical = 8.dp)) {
            QuantityStepper(line.menuItem, line.selectedSize, line.quantity, limit,
                onChange = { update(line, it) }, minimum = 0)
            TextButton(onClick = { update(line, 0) }) { Text("Remove") }
        }
        CartLimitNotice(line.quantity, limit, Modifier.padding(bottom = 8.dp))
        HorizontalDivider()
    }
    OrderTotal(summary)
}

@Composable
private fun PreviewButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(label) }
}

@Composable
private fun OrderTotal(summary: CartSummary) {
    Text("Total: ${pesos(summary.total)}", Modifier.padding(top = 24.dp), style = MaterialTheme.typography.titleLarge)
}
