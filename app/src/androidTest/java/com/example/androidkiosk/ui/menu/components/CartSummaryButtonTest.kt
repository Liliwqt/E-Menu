package com.example.androidkiosk.ui.menu.components

import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.touch.ordering.CartSummary
import com.touch.ordering.ui.CartSummaryButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CartSummaryButtonTest {
    @get:Rule val compose = createComposeRule()

    @Test fun enlargedTextPlacesAmountBelowLabelAndKeepsOneAction() {
        var opens = 0
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                    CartSummaryButton(
                        summary = CartSummary(12, 12345.0),
                        formattedTotal = "₱12345.00",
                        colors = ButtonDefaults.buttonColors(),
                        onViewCart = { opens++ },
                        modifier = Modifier.width(288.dp)
                    )
                }
            }
        }
        val label = compose.onNodeWithText("View cart · 12 items", useUnmergedTree = true)
        val amount = compose.onNodeWithText("₱12345.00", useUnmergedTree = true)
        assertTrue(amount.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top >=
            label.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.bottom)
        compose.onNodeWithText("₱12345.00").assertHasClickAction().performClick()
        compose.runOnIdle { assertEquals(1, opens) }
    }

    @Test fun emptyCartRemainsAccessibleWithoutShowingAnAmount() {
        compose.setContent {
            MaterialTheme {
                CartSummaryButton(CartSummary(0, 0.0), "₱0.00", ButtonDefaults.buttonColors(), {})
            }
        }
        compose.onNodeWithText("View cart").assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithText("₱0.00").assertDoesNotExist()
    }
}
