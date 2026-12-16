package com.example.androidkiosk.ui.menu.components

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.example.androidkiosk.R
import com.example.androidkiosk.model.CartItem
import com.example.androidkiosk.model.MenuItem
import com.example.androidkiosk.ui.menu.CartPresentation
import com.touch.ordering.ui.ProductActions
import com.touch.ordering.ui.ProductOptions
import com.touch.ordering.ui.rememberProductDetails
import com.example.androidkiosk.ui.theme.LocalBackgroundTheme
import com.example.androidkiosk.util.ImageUrlValidator

/** Item details with a pinned quantity and Add to Cart action. */
@Composable
fun ItemDetailOverlay(
    item: MenuItem,
    stockBySize: Map<String, Int>?,
    initialSelectedSize: String = "",
    cartItems: List<CartItem> = emptyList(),
    onDismiss: () -> Unit,
    onAddToCart: (MenuItem, Int, String) -> Unit
) {
    val storageBucket = stringResource(R.string.google_storage_bucket)
    var leaving by remember { mutableStateOf(false) }
    val details = rememberProductDetails(item, stockBySize, cartItems, initialSelectedSize)
    val detailTheme = LocalBackgroundTheme.current
    val configuration = LocalConfiguration.current
    val isPortrait = configuration.orientation == Configuration.ORIENTATION_PORTRAIT
    // Shrink the hero image when vertical space is scarce so the footer stays reachable.
    val imageHeight = when {
        configuration.screenHeightDp < 600 -> 96.dp
        isPortrait -> 140.dp
        else -> 120.dp
    }

    fun close(line: CartItem? = null) {
        if (leaving) return
        leaving = true
        if (line != null) onAddToCart(line.menuItem, line.quantity, line.selectedSize)
        onDismiss()
    }

    OrderingOverlay(onDismiss = { close() }) {
        GlassCard(
            modifier = Modifier
                .fillMaxWidth(if (isPortrait) 0.92f else 0.6f)
                .widthIn(max = 560.dp)
                .fillMaxHeight(if (isPortrait) 0.72f else 0.92f)
                .clickable(enabled = false) { },
            shape = MaterialTheme.shapes.extraLarge,
            elevation = 0.dp,
            showFocusOutline = false
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // ── Image section (shrinks on constrained screens) ──
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(imageHeight)
                ) {
                    AsyncImage(
                        model = ImageUrlValidator.sanitize(
                            item.imageUrl.ifEmpty { null },
                            storageBucket
                        ) ?: R.drawable.menu_item_placeholder,
                        contentDescription = item.name,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        error = painterResource(R.drawable.menu_item_placeholder)
                    )

                    // Close button — M3 FilledTonalIconButton
                    FilledTonalIconButton(
                        onClick = { close() },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = Color.Black.copy(alpha = 0.5f),
                            contentColor = Color.White
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close"
                        )
                    }
                }

                // ── Scrollable details ──
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                ) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    ProductOptions(
                        details, CartPresentation::formatPrice, compact = true,
                        accent = detailTheme.accentColor,
                        primary = detailTheme.primaryTextColor,
                        secondary = detailTheme.secondaryTextColor
                    )
                }

                HorizontalDivider(
                    thickness = 1.dp,
                    color = detailTheme.outlineVariantColor
                )

                // ── Pinned quantity + Add to Cart footer ──
                ProductActions(
                    details = details,
                    onAdd = { close(it) },
                    modifier = Modifier.background(detailTheme.surfaceOverlayColor)
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    busy = leaving,
                    color = detailTheme.primaryTextColor,
                    buttonFrame = { button -> GlassCard(shape = CircleShape, elevation = 2.dp, content = button) }
                ) { enabled, add ->
                    GlassCard(shape = MaterialTheme.shapes.large, backgroundColor = detailTheme.accentColor, elevation = 2.dp) {
                        Button(
                            onClick = add,
                            modifier = Modifier.heightIn(min = 52.dp),
                            shape = MaterialTheme.shapes.large,
                            enabled = enabled,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Default.ShoppingCart,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Add to Cart",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}
