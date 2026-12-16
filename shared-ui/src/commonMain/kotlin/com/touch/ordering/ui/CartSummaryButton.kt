package com.touch.ordering.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.touch.ordering.CartSummary

/** React only to a change, not the initial count of a restored cart or a newly visible line. */
@Composable
internal fun cartChangeTint(count: Int): Float {
    if (LocalOrderingReducedMotion.current) return 0f
    val previous = remember { mutableIntStateOf(count) }
    val tint = remember { Animatable(0f) }
    LaunchedEffect(count) {
        if (previous.intValue != count) {
            previous.intValue = count
            tint.snapTo(if (count > 0) 0.10f else 0f)
            tint.animateTo(0f, tween(180))
        }
    }
    return tint.value
}

/** The host supplies theme colors, local currency formatting and navigation. */
@Composable
fun CartSummaryButton(
    summary: CartSummary,
    formattedTotal: String,
    colors: ButtonColors,
    onViewCart: () -> Unit,
    modifier: Modifier = Modifier,
    updateTint: Float = cartChangeTint(summary.itemCount)
) {
    val hasItems = summary.itemCount > 0
    Button(
        onClick = onViewCart,
        modifier = modifier.heightIn(min = 60.dp).semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.extraLarge,
        colors = if (updateTint == 0f) colors else colors.copy(
            containerColor = lerp(colors.containerColor, colors.contentColor, updateTint)
        )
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
