package com.touch.ordering.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.touch.ordering.MenuProduct
import com.touch.ordering.MenuSection

fun catalogColumns(widthDp: Int, fontScale: Float): Int =
    if (widthDp < 360 || fontScale >= 1.5f) 1 else 2

/** Selection comes from either the visible Android section or the preview filter. */
@Composable
fun CatalogTabs(
    sections: List<MenuSection<*>>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.primary,
    inactive: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    icon: (@Composable (String, Color) -> Unit)? = null
) {
    val state = rememberLazyListState()
    LaunchedEffect(selectedIndex, sections.size) {
        val layout = state.layoutInfo
        val tab = layout.visibleItemsInfo.firstOrNull { it.index == selectedIndex }
        if (selectedIndex in sections.indices && (tab == null || tab.offset < layout.viewportStartOffset ||
                tab.offset + tab.size > layout.viewportEndOffset)) {
            state.scrollToItem(selectedIndex)
        }
    }
    LazyRow(
        modifier.fillMaxWidth().selectableGroup(), state = state,
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
    ) {
        items(sections.size, key = { sections[it].categoryName }) { index ->
            val label = sections[index].categoryName
            val selected = selectedIndex == index
            val tint = if (selected) accent else inactive
            Column(
                Modifier.width(IntrinsicSize.Max).widthIn(min = 48.dp)
                    .background(selectionTint(selected, accent))
                    .selectable(selected, role = Role.Tab, onClick = { onSelect(index) }),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(
                    Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    icon?.invoke(label, tint)
                    Text(label, style = MaterialTheme.typography.labelLarge, color = tint,
                        fontWeight = FontWeight.SemiBold)
                }
                HorizontalDivider(thickness = 2.dp, color = if (selected) accent else Color.Transparent)
            }
        }
    }
}

/** Keep a single last item aligned with the first column, not stretched across both. */
@Composable
fun <T : MenuProduct> CatalogRow(
    items: List<T>, columns: Int, card: @Composable (T, Modifier) -> Unit
) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        items.forEach { card(it, Modifier.weight(1f)) }
        repeat(columns - items.size) { Spacer(Modifier.weight(1f)) }
    }
}

/** One accessible action per product. The host supplies its surface, currency and optional image. */
@Composable
fun CatalogCard(
    product: MenuProduct,
    price: String,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    sizeHint: String? = null,
    unavailableLabel: String = "Unavailable",
    accent: Color = MaterialTheme.colorScheme.primary,
    secondary: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    compact: Boolean = false,
    thumbnail: (@Composable (Modifier) -> Unit)? = null
) {
    val action = modifier.fillMaxSize().heightIn(min = 48.dp)
        .clickable(enabled = product.available, role = Role.Button, onClick = onOpen)
        .padding(12.dp)
    val labels = @Composable {
        Text(product.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            color = if (product.available) LocalContentColor.current else secondary)
        if (product.available && sizeHint != null) {
            Text(sizeHint, style = MaterialTheme.typography.bodyMedium, color = secondary)
        }
        Text(price, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            color = if (product.available) accent else secondary)
        if (!product.available) {
            Text(unavailableLabel, style = MaterialTheme.typography.bodyMedium, color = secondary)
        }
    }
    if (thumbnail != null && compact && LocalDensity.current.fontScale < 1.5f) {
        Row(action, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            thumbnail(Modifier.size(88.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) { labels() }
        }
    } else {
        Column(action, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            thumbnail?.invoke(Modifier.fillMaxWidth().height(96.dp))
            labels()
        }
    }
}
