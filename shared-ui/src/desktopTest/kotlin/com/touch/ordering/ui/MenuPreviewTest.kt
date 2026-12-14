package com.touch.ordering.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MenuPreviewTest {
    @get:Rule val compose = createComposeRule()

    @Test fun narrowMenuKeepsProductAndPriceReadableAtDoubleTextSize() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 2f)) {
                Box(Modifier.width(320.dp)) { MenuPreview() }
            }
        }
        val name = compose.onNodeWithText("Iced latte", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val price = compose.onNodeWithText("From ₱120.00", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("Give the name its own line instead of squeezing it: $name, $price", name.bottom <= price.top)
        compose.onNodeWithText("Iced latte").performScrollTo().performClick()
        compose.onNodeWithText("Large").performScrollTo().performClick()
        compose.onNodeWithText("Add to cart").performScrollTo().performClick()
        compose.onNodeWithText("View cart · 1 item").assertIsDisplayed()
    }

    @Test fun reachingTheLargeStockLimitLeavesMediumAvailable() {
        compose.setContent { MenuPreview() }
        repeat(2) {
            compose.onNodeWithText("Iced latte").performClick()
            compose.onNodeWithText("Large").performClick()
            compose.onNodeWithText("Add to cart").performClick()
        }
        compose.onNodeWithText("Iced latte").performClick()
        compose.onNodeWithText("Large").performClick()
        compose.onNodeWithText("Add to cart").assertIsNotEnabled()
        compose.onNodeWithText("Medium").performClick()
        compose.onNodeWithText("Add to cart").assertIsEnabled().performClick()
        compose.onNodeWithText("View cart · 3 items").performClick()
        compose.onNodeWithText("Total: ₱410.00").assertIsDisplayed()
    }

    @Test fun browseChooseSizeAndReviewCart() {
        compose.setContent { MenuPreview() }
        compose.onNodeWithText("Drinks").performClick()
        compose.onNodeWithText("Iced latte").performClick()
        compose.onNodeWithText("Large").performClick()
        compose.onNodeWithText("Add to cart").performClick()
        compose.onNodeWithText("View cart · 1 item").performClick()
        compose.onNodeWithText("Iced latte · Large").assertIsDisplayed()
        compose.onNodeWithText("Total: ₱145.00").assertIsDisplayed()
        compose.onNodeWithText("Remove").performClick()
        compose.onNodeWithText("Your cart is empty").assertIsDisplayed()
        compose.onNodeWithText("Back to menu").performClick()
        compose.onNodeWithText("Drinks").performClick()
        compose.onNodeWithText("Cold brew").assertIsNotEnabled()
    }
}
