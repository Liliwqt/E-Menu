package com.example.androidkiosk.ui.menu.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.example.androidkiosk.R
import com.example.androidkiosk.model.MenuItem
import com.example.androidkiosk.ui.theme.LocalBackgroundTheme
import com.example.androidkiosk.util.ImageUrlValidator
import com.touch.ordering.ui.CatalogCard
import java.util.Locale

/** Android owns the themed surface and validates every remote thumbnail before loading it. */
@Composable
fun MenuItemCard(
    item: MenuItem,
    modifier: Modifier = Modifier,
    compactRow: Boolean = false,
    onClick: () -> Unit
) {
    val storageBucket = stringResource(R.string.google_storage_bucket)
    val theme = LocalBackgroundTheme.current
    GlassCard(modifier = modifier, elevation = 3.dp) {
        CatalogCard(
            product = item,
            price = "₱${String.format(Locale.getDefault(), "%.2f", item.price)}",
            onOpen = onClick,
            accent = theme.accentColor,
            secondary = theme.secondaryTextColor,
            compact = compactRow
        ) { imageModifier ->
            AsyncImage(
                model = ImageUrlValidator.sanitize(item.imageUrl.ifEmpty { null }, storageBucket)
                    ?: R.drawable.menu_item_placeholder,
                contentDescription = null,
                modifier = imageModifier,
                contentScale = ContentScale.Crop,
                error = painterResource(R.drawable.menu_item_placeholder)
            )
        }
    }
}
