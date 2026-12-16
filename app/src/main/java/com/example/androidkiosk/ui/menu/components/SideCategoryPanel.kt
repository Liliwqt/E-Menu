package com.example.androidkiosk.ui.menu.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuOpen
import androidx.compose.material.icons.filled.Cake
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material.icons.filled.DinnerDining
import androidx.compose.material.icons.filled.Fastfood
import androidx.compose.material.icons.filled.Icecream
import androidx.compose.material.icons.filled.LocalBar
import androidx.compose.material.icons.filled.LocalCafe
import androidx.compose.material.icons.filled.LocalPizza
import androidx.compose.material.icons.filled.LunchDining
import androidx.compose.material.icons.filled.RamenDining
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.androidkiosk.ui.theme.LocalBackgroundTheme
import com.touch.ordering.ui.selectionTint

/** Maps a category name to a recognizable Material icon. */
fun categoryIcon(name: String): ImageVector {
    val lower = name.lowercase()
    return when {
        "best" in lower && "seller" in lower -> Icons.Default.Star
        "beverage" in lower || "drink" in lower -> Icons.Default.LocalCafe
        "coffee" in lower -> Icons.Default.Coffee
        "tea" in lower -> Icons.Default.LocalCafe
        "juice" in lower || "smoothie" in lower -> Icons.Default.LocalBar
        "food" in lower || "meal" in lower || "main" in lower || "entree" in lower -> Icons.Default.Restaurant
        "dessert" in lower || "sweet" in lower -> Icons.Default.Cake
        "snack" in lower -> Icons.Default.Fastfood
        "pizza" in lower -> Icons.Default.LocalPizza
        "pasta" in lower || "noodle" in lower -> Icons.Default.RamenDining
        "burger" in lower || "sandwich" in lower -> Icons.Default.LunchDining
        "ice" in lower && "cream" in lower -> Icons.Default.Icecream
        "dinner" in lower -> Icons.Default.DinnerDining
        "breakfast" in lower -> Icons.Default.Restaurant
        else -> Icons.Default.Category
    }
}

/** A collapsible side panel showing category icons. */
@Composable
fun SideCategoryPanel(
    categories: List<String>,
    selectedIndex: Int,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onCategoryClick: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val panelTheme = LocalBackgroundTheme.current

    GlassCard(
        modifier = modifier
            .width(if (isExpanded) 200.dp else 64.dp)
            .fillMaxHeight()
            .clipToBounds()
            .padding(start = 6.dp, top = 6.dp, bottom = 6.dp),
        shape = MaterialTheme.shapes.large,
        borderWidth = 1.dp,
        elevation = 1.dp,
        useTonalSurface = true
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .clipToBounds()
                .padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Toggle / hamburger icon at the top with ripple
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(
                        indication = ripple(
                            bounded = true,
                            color = panelTheme.accentColor
                        ),
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        onClick = onToggleExpand
                    )
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.MenuOpen,
                        contentDescription = if (isExpanded) "Collapse" else "Expand",
                        tint = panelTheme.accentColor,
                        modifier = Modifier
                            .size(24.dp)
                            .graphicsLayer { scaleX = if (isExpanded) -1f else 1f }
                    )
                    if (isExpanded) {
                        Row {
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Menu",
                                color = panelTheme.accentColor,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            // M3 HorizontalDivider
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 10.dp),
                thickness = 1.dp,
                color = panelTheme.outlineVariantColor
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Category items with M3 NavigationRail-style indicator
            Column(
                modifier = Modifier
                    .weight(1f)
                    .selectableGroup()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                categories.forEachIndexed { index, name ->
                    val isSelected = index == selectedIndex
                    val iconTint = if (isSelected) panelTheme.categorySelectedColor else panelTheme.categoryUnselectedColor
                    val indicatorWidth = 3.dp

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .heightIn(min = 48.dp)
                            .background(selectionTint(isSelected, panelTheme.categorySelectedColor))
                            // Draw M3-style vertical indicator bar on the left
                            .drawBehind {
                                if (isSelected) {
                                    drawRoundRect(
                                        color = panelTheme.categorySelectedColor,
                                        topLeft = Offset(0f, size.height * 0.15f),
                                        size = Size(
                                            indicatorWidth.toPx(),
                                            size.height * 0.7f
                                        ),
                                        cornerRadius = CornerRadius(
                                            indicatorWidth.toPx() / 2f,
                                            indicatorWidth.toPx() / 2f
                                        )
                                    )
                                }
                            }
                            .selectable(
                                selected = isSelected, role = Role.Tab,
                                indication = ripple(
                                    bounded = true,
                                    color = panelTheme.categorySelectedColor
                                ),
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                            ) {
                                onCategoryClick(index)
                            }
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        ) {
                            Icon(
                                imageVector = categoryIcon(name),
                                contentDescription = if (isExpanded) null else name,
                                tint = iconTint,
                                modifier = Modifier.size(24.dp)
                            )
                            if (isExpanded) {
                                Row {
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = name,
                                        color = iconTint,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
