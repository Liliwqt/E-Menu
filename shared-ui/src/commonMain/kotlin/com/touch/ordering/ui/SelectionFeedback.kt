package com.touch.ordering.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics

internal val LocalOrderingReducedMotion = staticCompositionLocalOf { false }

/** Keep text and controls in place and visible even on the first frame. */
@Composable
internal fun Modifier.orderingEntrance(): Modifier {
    if (LocalOrderingReducedMotion.current) return this
    val opacity = remember { Animatable(0.8f) }
    LaunchedEffect(Unit) { opacity.animateTo(1f, tween(150)) }
    return graphicsLayer { alpha = opacity.value }
}

@Composable
internal fun Modifier.orderConfirmation(): Modifier = orderingEntrance().semantics {
    liveRegion = LiveRegionMode.Polite
}

/** Fade only the background wash. Selection markers, text and prices change immediately. */
@Composable
internal fun selectionTint(selected: Boolean, accent: Color): Color {
    val target = if (selected) 0.10f else 0f
    val alpha = if (LocalOrderingReducedMotion.current) target else {
        animateFloatAsState(target, tween(150), label = "Selection tint").value
    }
    return accent.copy(alpha = alpha)
}
