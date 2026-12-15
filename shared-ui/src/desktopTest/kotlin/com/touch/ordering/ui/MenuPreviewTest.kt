package com.touch.ordering.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MenuPreviewTest {
    @get:Rule val compose = createComposeRule()

    @Test fun emulatorCatalogWaitsForStockAndNeverOffersCheckoutOrSamples() {
        val menu = DeviceCatalog()
        compose.setContent { DevicePreview(menu) }
        val categories = """{"Drinks":{"tea":{"name":"Jasmine tea","price":90,"sizes":{"Medium":0}}}}"""
        compose.onNodeWithText("Iced latte").assertDoesNotExist()
        compose.runOnIdle { menu.update(categories, """{"Drinks":{"tea":{"sizes":{"Medium":{"stock":0}}}}}""") }
        compose.onNodeWithText("Jasmine tea").assertIsNotEnabled()
        compose.runOnIdle { menu.update(categories, """{"Drinks":{"tea":{"sizes":{"Medium":3}}}}""") }
        compose.onNodeWithText("Jasmine tea").performClick()
        compose.onNodeWithText("Add to cart").performClick()
        compose.onNodeWithText("View cart · 1 item").performClick()
        compose.onNodeWithText("Total: ₱90.00").assertIsDisplayed()
        compose.onNodeWithText("Review order").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.runOnIdle { menu.clear() }
        compose.onNodeWithText("Jasmine tea", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Total: ₱90.00").assertDoesNotExist()
        compose.runOnIdle { menu.update(categories, "{}") }
        compose.onNodeWithText("View cart").performClick()
        compose.onNodeWithText("Your cart is empty").assertIsDisplayed()
    }

    @Test fun phoneCatalogShowsTwoCardsPerRowAndPreservesCategoryAfterOpeningAnItem() {
        compose.setContent { Box(Modifier.width(390.dp)) { MenuPreview() } }
        compose.onNodeWithText("Best Sellers").assertIsSelected()
        compose.onNodeWithText("Drinks").performClick().assertIsSelected()
        compose.onNodeWithText("Best Sellers").assertIsNotSelected()
        val latte = compose.onNodeWithText("Iced latte").getUnclippedBoundsInRoot()
        val tea = compose.onNodeWithText("Lemon iced tea").getUnclippedBoundsInRoot()
        assertTrue("Cards should share a row: $latte, $tea", latte.top == tea.top && latte.right < tea.left)
        assertTrue("Both cards should be tappable to the bottom of the row", latte.bottom == tea.bottom)
        compose.onNodeWithText("Cold brew").assertIsNotEnabled()
        compose.onNodeWithText("Sold out").assertIsDisplayed()
        compose.onNodeWithText("Lemon iced tea").performClick()
        compose.onNodeWithText("Add to cart").performClick()
        compose.onNodeWithText("Drinks").assertIsSelected()
        compose.onNodeWithText("Bakery").performClick().assertIsSelected()
        compose.onNodeWithText("Cheese roll").performClick()
        compose.onNodeWithText("Add to cart").performClick()
        compose.onNodeWithText("View cart · 2 items").performClick()
        compose.onNodeWithText("Total: ₱140.00").assertIsDisplayed()
    }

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

    @Test fun sizeOptionsExposeStockAndKeepQuantityWhenReselectingTheSameSize() {
        compose.setContent { MenuPreview() }
        compose.onNodeWithText("Iced latte").performClick()
        compose.onNodeWithText("Small — Sold out").assertIsNotEnabled()
        compose.onNodeWithText("Medium").assertIsSelected()
        compose.onNodeWithText("Large").performClick().assertIsSelected()
        compose.onNodeWithText("Medium").assertIsNotSelected()
        compose.onNodeWithContentDescription("Increase quantity of Iced latte (Large)").performClick()
        compose.onNodeWithText("Large").performClick()
        compose.onNodeWithText("₱290.00 total").assertIsDisplayed()
        compose.onNodeWithText("Add to cart").performClick()
        compose.onNodeWithText("View cart · 2 items").performClick()
        compose.onNodeWithText("Total: ₱290.00").assertIsDisplayed()
    }

    @Test fun productQuantityResetsOnSizeChangeAndCountsOnlyRemainingStock() {
        compose.setContent { MenuPreview() }
        compose.onNodeWithText("Iced latte").performClick()
        compose.onNodeWithContentDescription("Decrease quantity of Iced latte (Medium)").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Increase quantity of Iced latte (Medium)").performClick()
        compose.onNodeWithText("₱240.00 total").assertIsDisplayed()
        compose.onNodeWithText("Large").performClick()
        compose.onNodeWithContentDescription("Decrease quantity of Iced latte (Large)").assertIsNotEnabled()
        compose.onNodeWithText("Add to cart").performClick()
        compose.onNodeWithText("Drinks").performClick()
        compose.onNodeWithText("Iced latte").performClick()
        compose.onNodeWithText("Large").performClick()
        compose.onNodeWithContentDescription("Increase quantity of Iced latte (Large), maximum reached, only 2 in stock")
            .assertIsNotEnabled()
        compose.onNodeWithText("1 in cart · 1 more available").assertIsDisplayed()
        compose.onNodeWithText("Medium").performClick()
        compose.onNodeWithContentDescription("Increase quantity of Iced latte (Medium)").performClick()
        compose.onNodeWithText("Add to cart").performClick()
        compose.onNodeWithText("View cart · 3 items").performClick()
        compose.onNodeWithText("Total: ₱385.00").assertIsDisplayed()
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

    @Test fun cartEditsRespectStockAndClearTheNameWhenTheLastItemIsRemoved() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 2f)) {
                Box(Modifier.width(320.dp)) { MenuPreview() }
            }
        }
        fun openCart() {
            compose.onNodeWithText("Iced latte").performScrollTo().performClick()
            compose.onNodeWithText("Large").performScrollTo().performClick()
            compose.onNodeWithText("Add to cart").performScrollTo().performClick()
            compose.onNodeWithText("View cart · 1 item").performClick()
        }
        openCart()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextReplacement("Alex")
        compose.onNodeWithContentDescription("Increase quantity of Iced latte (Large)")
            .performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Increase quantity of Iced latte (Large), maximum reached, only 2 in stock")
            .assertIsNotEnabled()
        val limit = compose.onNodeWithText("Only 2 in stock")
        limit.performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Decrease quantity of Iced latte (Large)").performScrollTo().performClick()
        limit.assertDoesNotExist()
        compose.onNodeWithContentDescription("Increase quantity of Iced latte (Large)").performScrollTo().performClick()
        compose.onNodeWithText("Review order").performScrollTo().performClick()
        compose.onNodeWithText("2 × ₱145.00 each").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Total: ₱290.00").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Edit cart").performClick()
        repeat(2) {
            compose.onNodeWithContentDescription("Decrease quantity of Iced latte (Large)")
                .performScrollTo().performClick()
        }
        compose.onNodeWithText("Your cart is empty").assertIsDisplayed()
        compose.onNodeWithText("Back to menu").performClick()
        openCart()
        compose.onNodeWithText("Review order").performScrollTo().assertIsNotEnabled()
    }

    @Test fun removingOneSizeKeepsTheOtherSizeAndItsPriceAtDoubleTextSize() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 2f)) {
                Box(Modifier.width(320.dp)) { MenuPreview() }
            }
        }
        for (size in listOf("Medium", "Large")) {
            compose.onNodeWithText("Iced latte").performScrollTo().performClick()
            compose.onNodeWithText(size).performScrollTo().performClick()
            compose.onNodeWithText("Add to cart").performScrollTo().performClick()
        }
        compose.onNodeWithText("View cart · 2 items").performClick()
        compose.onNodeWithText("Total: ₱265.00").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Remove Iced latte · Large")
            .performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("Iced latte · Large").assertDoesNotExist()
        compose.onNodeWithContentDescription("Remove Iced latte · Medium").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Total: ₱120.00").performScrollTo().assertIsDisplayed()
    }

    @Test fun untrackedProductShowsTheOrderLimitRatherThanAStockCount() {
        compose.setContent { MenuPreview() }
        compose.onNodeWithText("Cinnamon bun").performClick()
        compose.onNodeWithText("Add to cart").performClick()
        compose.onNodeWithText("View cart · 1 item").performClick()
        val increase = compose.onNodeWithContentDescription("Increase quantity of Cinnamon bun")
        repeat(98) { increase.performClick() }
        compose.onNodeWithContentDescription("Increase quantity of Cinnamon bun, maximum reached, 99 per order")
            .assertIsNotEnabled()
        val limit = compose.onNodeWithText("Limit: 99 per order")
        limit.assertIsDisplayed()
        compose.onNodeWithContentDescription("Decrease quantity of Cinnamon bun").performClick()
        limit.assertDoesNotExist()
        increase.assertIsEnabled()
    }

    @Test fun reviewValidatesTheNameAndKeepsTheSizePriceWhenEditing() {
        compose.setContent { MenuPreview() }
        compose.onNodeWithText("Iced latte").performClick()
        compose.onNodeWithText("Large").performClick()
        compose.onNodeWithText("Add to cart").performClick()
        compose.onNodeWithText("View cart · 1 item").performClick()
        compose.onNodeWithText("Review order").assertIsNotEnabled()
        val name = compose.onNode(hasSetTextAction())
        name.performTextReplacement("A".repeat(81))
        compose.onNodeWithText("Customer name must be 80 characters or fewer").assertIsDisplayed()
        compose.onNodeWithText("Review order").assertIsNotEnabled()
        name.performTextReplacement("  Alex  ")
        compose.onNodeWithText("Review order").performClick()
        compose.onNodeWithText("Order for Alex").assertIsDisplayed()
        compose.onNodeWithText("Iced latte · Large").assertIsDisplayed()
        compose.onNodeWithText("Total: ₱145.00").assertIsDisplayed()
        compose.onNodeWithText("Edit cart").performClick()
        compose.onNodeWithText("Review order").assertIsEnabled()
        compose.onNodeWithText("Remove").performClick()
        compose.onNodeWithText("Your cart is empty").assertIsDisplayed()
    }

    @Test fun finishClearsTheCartAndNameAtDoubleTextSize() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 2f)) {
                Box(Modifier.width(320.dp)) { MenuPreview() }
            }
        }
        fun openCart() {
            compose.onNodeWithText("Iced latte").performScrollTo().performClick()
            compose.onNodeWithText("Add to cart").performScrollTo().performClick()
            compose.onNodeWithText("View cart · 1 item").performClick()
        }
        openCart()
        val required = compose.onNodeWithText("Required")
        required.performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Review order").performScrollTo().assertIsNotEnabled()
        val name = compose.onNode(hasSetTextAction())
        name.performScrollTo().performTextReplacement("   ")
        compose.onNodeWithText("Customer name is required").performScrollTo().assertIsDisplayed()
        name.performScrollTo().performTextReplacement("Alex")
        required.assertDoesNotExist()
        compose.onNodeWithText("Customer name is required").assertDoesNotExist()
        compose.onNodeWithText("Review order").performScrollTo().performClick()
        compose.onNodeWithText("1 × ₱120.00 each").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Finish preview").performScrollTo().performClick()
        compose.onNodeWithText("View cart").assertIsDisplayed()
        openCart()
        compose.onNodeWithText("Review order").performScrollTo().assertIsNotEnabled()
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
