package com.touch.ordering.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.touch.ordering.CartSummary

/** The host supplies theme colors, local currency formatting and navigation. */
@Composable
fun CartSummaryButton(
    summary: CartSummary,
    formattedTotal: String,
    colors: ButtonColors,
    onViewCart: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hasItems = summary.itemCount > 0
    Button(
        onClick = onViewCart,
        modifier = modifier.heightIn(min = 60.dp),
        shape = MaterialTheme.shapes.extraLarge,
        colors = colors
    ) {
        // Keep the amount together on its own line when the two groups no longer fit.
        FlowRow(
            modifier = if (hasItems) Modifier.fillMaxWidth() else Modifier,
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = if (hasItems) Modifier.padding(end = 12.dp) else Modifier,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.ShoppingCart, contentDescription = null, modifier = Modifier.size(24.dp))
                Text(summary.buttonLabel, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            if (hasItems) {
                Text(formattedTotal, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}
