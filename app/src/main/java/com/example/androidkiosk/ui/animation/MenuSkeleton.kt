package com.example.androidkiosk.ui.animation

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.unit.dp
import com.example.androidkiosk.ui.menu.MenuLayoutPolicy
import com.example.androidkiosk.ui.theme.LocalBackgroundTheme
import com.touch.ordering.ui.orderingEntrance

@Composable
private fun MenuItemPlaceholder(
    modifier: Modifier = Modifier
) {
    val theme = LocalBackgroundTheme.current

    Box(
        modifier = modifier
            .aspectRatio(0.75f)
            .clip(MaterialTheme.shapes.medium)
            .background(theme.surfaceContainerLow)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Image placeholder
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.6f)
                    .background(theme.surfaceContainerHigh.copy(alpha = 0.5f))
            )
            // Text placeholder area
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.4f)
                    .padding(8.dp),
                verticalArrangement = Arrangement.Center
            ) {
                // Title line
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.7f)
                        .height(12.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(theme.surfaceContainerHighest.copy(alpha = 0.4f))
                )
                Spacer(modifier = Modifier.height(6.dp))
                // Price line
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.4f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(theme.surfaceContainerHighest.copy(alpha = 0.4f))
                )
            }
        }
    }
}

@Composable
private fun CategoryPlaceholder(
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(horizontal = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(LocalBackgroundTheme.current.surfaceContainerHigh)
    )
}

/** One short entrance for the grid rather than an endless animation in every cell. */
@Composable
fun MenuSkeleton(
    modifier: Modifier = Modifier
) {
    val config = LocalConfiguration.current
    val portrait = config.orientation == Configuration.ORIENTATION_PORTRAIT
    val columns = if (portrait) MenuLayoutPolicy.portraitColumns(config.screenWidthDp, config.fontScale) else 3
    Row(modifier = modifier.fillMaxSize().orderingEntrance().clearAndSetSemantics {
        contentDescription = "Loading menu"
        liveRegion = LiveRegionMode.Polite
    }) {
        // Portrait places categories above the grid rather than beside it.
        if (!portrait) Box(
            modifier = Modifier
                .width(64.dp)
                .fillMaxHeight()
                .padding(start = 6.dp, top = 6.dp, bottom = 6.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(LocalBackgroundTheme.current.surfaceContainerHigh)
        )

        // Content area skeleton
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(14.dp))

            // Category header skeleton
            CategoryPlaceholder()

            Spacer(modifier = Modifier.height(8.dp))

            // Separator skeleton
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
                    .height(1.dp)
                    .background(
                        LocalBackgroundTheme.current.surfaceOverlayColor
                    )
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Reserve two rows at the current menu width and text size.
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                userScrollEnabled = false
            ) {
                items(2 * columns) {
                    MenuItemPlaceholder(modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}
