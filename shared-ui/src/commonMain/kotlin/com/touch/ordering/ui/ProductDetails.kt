package com.touch.ordering.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.touch.ordering.CartLine
import com.touch.ordering.MenuProduct
import com.touch.ordering.MenuQuantityRules
import com.touch.ordering.ProductSelection
import kotlin.math.abs

/** A single selection feeds the scrollable details and the independently positioned footer. */
class ProductDetails<T : MenuProduct> internal constructor(
    internal val product: T,
    internal val stock: Map<String, Int>?,
    internal val choice: ProductSelection<T>,
    internal val select: (String) -> Unit,
    internal val changeQuantity: (Int) -> Unit
)

@Composable
fun <T : MenuProduct> rememberProductDetails(
    product: T, stock: Map<String, Int>?, cart: List<CartLine<T>>, initialSize: String = ""
): ProductDetails<T> {
    var size by remember(product.categoryName, product.id, product.sizes, initialSize) { mutableStateOf(initialSize) }
    var quantity by remember(product.categoryName, product.id, product.sizes, initialSize, size) { mutableIntStateOf(1) }
    val choice = ProductSelection(product, stock, size, quantity, cart)
    // Don't restore a larger quantity automatically if a stock reduction is later reversed.
    LaunchedEffect(choice.quantity, quantity) { quantity = choice.quantity }
    return ProductDetails(product, stock, choice, { if (it != choice.size) size = it }, { quantity = it })
}

@Composable
fun ProductOptions(
    details: ProductDetails<*>,
    formatPrice: (Double) -> String,
    compact: Boolean = false,
    accent: Color = MaterialTheme.colorScheme.primary,
    primary: Color = MaterialTheme.colorScheme.onSurface,
    secondary: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    optionFrame: @Composable (Boolean, @Composable () -> Unit) -> Unit = { _, content -> content() }
) {
    val choice = details.choice
    val product = details.product
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Compact options show differences from the base price; full rows show absolute prices.
        if (compact || product.sizes.isEmpty()) {
            Text(formatPrice(choice.price), style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.ExtraBold, color = accent)
        }
        // Compact layouts pin the controls separately. Full-width layouts put the total on Add.
        choice.line?.takeIf { compact && it.quantity > 1 }?.let {
            Text("${formatPrice(it.subtotal)} total", style = MaterialTheme.typography.titleMedium, color = secondary)
        }
        if (product.sizes.isNotEmpty()) {
            if (compact) HorizontalDivider()
            Text("Choose a size", style = MaterialTheme.typography.labelLarge, color = primary)
            FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                product.sizes.forEach { (name, option) ->
                    val selected = choice.size == name
                    val available = MenuQuantityRules.quantityLimit(details.stock, name).isAvailable
                    val difference = option.priceModifier
                    val label = when {
                        !available -> "$name — Sold out"
                        !compact || difference == 0.0 -> name
                        else -> "$name ${if (difference > 0) "+" else "−"}${formatPrice(abs(difference))}"
                    }
                    optionFrame(selected) {
                        val shape = MaterialTheme.shapes.small
                        val outline = if (selected) accent else MaterialTheme.colorScheme.outlineVariant
                        FlowRow(
                            modifier = Modifier.then(if (compact) Modifier else Modifier.fillMaxWidth())
                                .clip(shape).background(selectionTint(selected, accent))
                                .border(1.dp, outline, shape)
                                .selectable(selected, enabled = available, role = Role.RadioButton) { details.select(name) }
                                .heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.Center,
                            itemVerticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                // Reset the built-in dot animation without recreating the focusable row.
                                key(if (LocalOrderingReducedMotion.current) selected else null) {
                                    RadioButton(selected, onClick = null, enabled = available,
                                        colors = RadioButtonDefaults.colors(selectedColor = accent, unselectedColor = secondary))
                                }
                                Text(label, Modifier.padding(horizontal = 8.dp),
                                    fontWeight = FontWeight.Medium,
                                    color = if (!available) secondary else if (selected) accent else primary)
                            }
                            if (!compact && available) Text(formatPrice(MenuQuantityRules.effectivePrice(product.price, difference)))
                        }
                    }
                }
            }
        }
        Text(QuantityLabels.availabilityText(choice), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium,
            color = if (choice.limit.isAvailable) secondary else MaterialTheme.colorScheme.error)
    }
}

@Composable
fun <T : MenuProduct> ProductActions(
    details: ProductDetails<T>,
    onAdd: (CartLine<T>) -> Unit,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    color: Color = MaterialTheme.colorScheme.primary,
    buttonFrame: @Composable (@Composable () -> Unit) -> Unit = { it() },
    addButton: @Composable (enabled: Boolean, add: () -> Unit) -> Unit
) {
    val choice = details.choice
    val line = choice.line
    val enabled = !busy && line != null
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        QuantityStepper(details.product, choice.size, choice.quantity, choice.limit, details.changeQuantity,
            maximum = choice.remaining, enabled = enabled, color = color, buttonFrame = buttonFrame)
        addButton(enabled) { if (!busy) line?.let(onAdd) }
    }
}
