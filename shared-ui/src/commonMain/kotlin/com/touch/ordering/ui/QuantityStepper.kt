package com.touch.ordering.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.touch.ordering.CartProduct
import com.touch.ordering.MenuQuantityRules.LimitSource
import com.touch.ordering.MenuQuantityRules.QuantityLimit

/** Keep the explanation outside the controls so it can wrap on narrow screens. */
@Composable
fun CartLimitNotice(
    quantity: Int,
    limit: QuantityLimit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    if (quantity < limit.maxQuantity) return
    val message = when {
        !limit.isAvailable -> "Out of stock"
        limit.source == LimitSource.STOCK -> "Only ${limit.maxQuantity} in stock"
        else -> "Limit: ${limit.maxQuantity} per order"
    }
    Text(message, modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium, color = color)
}

/** On detail screens the quantity is an addition. In the cart it is the entire line. */
@Composable
fun QuantityStepper(
    item: CartProduct,
    size: String,
    quantity: Int,
    limit: QuantityLimit,
    onChange: (Int) -> Unit,
    minimum: Int = 1,
    maximum: Int = limit.maxQuantity,
    enabled: Boolean = true,
    color: Color = MaterialTheme.colorScheme.primary,
    buttonFrame: @Composable (@Composable () -> Unit) -> Unit = { it() }
) {
    val atLimit = quantity >= maximum
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        buttonFrame {
            QuantityButton(false, QuantityLabels.decreaseContentDescription(item, size),
                enabled && quantity > minimum, color) { onChange(quantity - 1) }
        }
        Text("$quantity", modifier = Modifier.widthIn(min = 32.dp), textAlign = TextAlign.Center,
            fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        buttonFrame {
            QuantityButton(true, QuantityLabels.increaseContentDescription(item, size, atLimit, limit),
                enabled && !atLimit, color) { onChange(quantity + 1) }
        }
    }
}

@Composable
private fun QuantityButton(increase: Boolean, label: String, enabled: Boolean, color: Color, onClick: () -> Unit) {
    IconButton(onClick, enabled = enabled, modifier = Modifier.size(48.dp).semantics { contentDescription = label }) {
        val tint = if (enabled) color else LocalContentColor.current
        Canvas(Modifier.size(16.dp)) {
            val stroke = 2.dp.toPx()
            drawLine(tint, Offset(0f, center.y), Offset(size.width, center.y), stroke)
            if (increase) drawLine(tint, Offset(center.x, 0f), Offset(center.x, size.height), stroke)
        }
    }
}
