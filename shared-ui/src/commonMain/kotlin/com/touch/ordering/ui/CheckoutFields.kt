package com.touch.ordering.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.touch.ordering.CartLine
import com.touch.ordering.CheckoutDraft

/** Keep input across cart edits, but not across an empty cart or a change of session. */
@Composable
internal fun rememberCheckoutName(lines: List<CartLine<*>>, sessionKey: String? = null): MutableState<String> =
    remember(lines.isEmpty(), sessionKey) { mutableStateOf("") }

/** Keep untrimmed input in the host so editing never changes cursor position. */
@Composable
fun CheckoutNameField(
    value: String,
    onValueChange: (String) -> Unit,
    draft: CheckoutDraft<*>,
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.primary
) {
    val guidance = if (value.isEmpty()) "Required" else draft.nameError
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text("Customer Name") },
        singleLine = true,
        isError = value.isNotEmpty() && draft.nameError != null,
        supportingText = if (guidance != null) { { Text(guidance) } } else null,
        modifier = modifier.fillMaxWidth(),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = accent, focusedLabelColor = accent)
    )
}

@Composable
fun CheckoutLine(
    line: CartLine<*>,
    formatPrice: (Double) -> String,
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.primary,
    secondary: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.padding(end = 8.dp)) {
            Text(line.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            Text("${line.quantity} × ${formatPrice(line.price)} each",
                style = MaterialTheme.typography.bodySmall, color = secondary)
        }
        Text(formatPrice(line.subtotal), style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold, color = accent)
    }
}
