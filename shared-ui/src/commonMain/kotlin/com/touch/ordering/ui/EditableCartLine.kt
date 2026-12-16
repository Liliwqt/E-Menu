package com.touch.ordering.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.touch.ordering.CartLine
import com.touch.ordering.MenuQuantityRules.QuantityLimit

/** The host owns the cart. Both Remove and decrementing the last unit request zero. */
@Composable
fun EditableCartLine(
    line: CartLine<*>,
    limit: QuantityLimit,
    formatPrice: (Double) -> String,
    onQuantityChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.primary,
    secondary: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    thumbnail: @Composable (() -> Unit)? = null,
    buttonFrame: @Composable (@Composable () -> Unit) -> Unit = { it() }
) {
    val tint = key(line.menuItem.categoryName, line.menuItem.id, line.selectedSize) {
        cartChangeTint(line.quantity)
    }
    Column(
        modifier.fillMaxWidth().background(accent.copy(alpha = tint), MaterialTheme.shapes.small),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            thumbnail?.invoke()
            CheckoutLine(line, formatPrice, Modifier.weight(1f), accent, secondary)
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            QuantityStepper(
                line.menuItem, line.selectedSize, line.quantity, limit,
                onChange = onQuantityChange, minimum = 0, color = accent, buttonFrame = buttonFrame
            )
            TextButton(
                onClick = { onQuantityChange(0) },
                modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Remove ${line.displayName}" }
            ) {
                Text("Remove", color = MaterialTheme.colorScheme.error)
            }
        }
        CartLimitNotice(line.quantity, limit, color = secondary)
    }
}
