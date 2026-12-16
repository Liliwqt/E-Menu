package com.example.androidkiosk.ui.menu.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import com.example.androidkiosk.model.ManualPaymentQr
import com.example.androidkiosk.model.Order
import com.example.androidkiosk.ui.menu.OrderSubmissionState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ManualQrPaymentOverlayTest {
    @get:Rule val compose = createComposeRule()
    private val order = Order("11111111-1111-4111-8111-111111111111", "11111111", "Guest", emptyList(), 100.0)
    private val qr = ManualPaymentQr("11111111-1111-4111-8111-111111111111", "data:image/png;base64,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", "GCash · Main branch")

    @Test fun uploadedQrOffersPaidNowAndPayLater() {
        var paid = 0
        var later = 0
        compose.setContent { MaterialTheme {
            ManualQrPaymentOverlay(order, qr, true, OrderSubmissionState(), { paid++ }, { later++ }, {}, {})
        } }
        compose.onNodeWithContentDescription("Merchant payment QR for GCash · Main branch").assertExists()
        compose.onNodeWithText("I’ve paid · submit for review").performClick()
        compose.onNodeWithText("Pay later at the counter").performClick()
        compose.runOnIdle { assertEquals(1, paid); assertEquals(1, later) }
    }

    @Test fun unreadableOrRemovedQrCannotAcceptANewPaidReport() {
        compose.setContent { MaterialTheme {
            ManualQrPaymentOverlay(order, qr, false, OrderSubmissionState(), {}, {}, {}, {})
        } }
        compose.onNodeWithText("I’ve paid · submit for review").assertIsNotEnabled()
        compose.onNodeWithText("Pay later at the counter").assertIsEnabled()
        compose.onNodeWithContentDescription("Merchant payment QR for GCash · Main branch").assertDoesNotExist()
    }

    @Test fun submissionLocksChoicesAndLabelsTheReportAsUnverifiedAtDoubleText() {
        compose.setContent { MaterialTheme {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                ManualQrPaymentOverlay(order, qr, true,
                    OrderSubmissionState(orderId=order.id, isComplete=true, paymentStatus="CUSTOMER_REPORTED_PAID"), {}, {}, {}, {})
            }
        } }
        compose.onNodeWithText("Payment reported · awaiting staff verification")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.onNodeWithText("Payment confirmed").assertDoesNotExist()
        compose.onNodeWithText("Done").assertIsDisplayed()
        compose.onNodeWithText("I’ve paid · submit for review").assertDoesNotExist()
    }

    @Test fun manualChoiceRemainsReachableAtDoubleText() {
        compose.setContent { MaterialTheme {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                PaymentMethodOverlay(order, {}, {}, manualQrAvailable=true)
            }
        } }
        compose.onNodeWithText("Manual QR").performScrollTo().assertIsDisplayed()
    }

    @Test fun uncertainReportOnlyRetriesTheSameChoiceEvenAfterQrRemoval() {
        var retries = 0
        compose.setContent { MaterialTheme {
            ManualQrPaymentOverlay(order, qr, false,
                OrderSubmissionState(orderId = order.id, paymentStatus = "CUSTOMER_REPORTED_PAID", errorMessage = "Ask staff to check #11111111."),
                { retries++ }, {}, {}, {})
        } }
        compose.onNodeWithText("Ask staff to check #11111111.").assertExists()
        compose.onNodeWithText("Do not pay again", substring = true).assertExists()
        compose.onNodeWithText("Back to payment choices").assertDoesNotExist()
        compose.onNodeWithText("Pay later at the counter").assertDoesNotExist()
        compose.onNodeWithContentDescription("Merchant payment QR for GCash · Main branch").assertDoesNotExist()
        compose.onNodeWithText("Retry payment report").performClick()
        compose.runOnIdle { assertEquals(1, retries) }
    }

    @Test fun definiteRejectionAllowsCorrectionsWithoutRetryInstructions() {
        var backs = 0
        compose.setContent { MaterialTheme {
            ManualQrPaymentOverlay(order, qr, true,
                OrderSubmissionState(orderId = order.id, errorMessage = "An item price changed. Review the cart."),
                {}, {}, { backs++ }, {})
        } }
        compose.onNodeWithText("An item price changed", substring = true).assertExists()
        compose.onNodeWithText("Retry", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Back to payment choices").performClick()
        compose.runOnIdle { assertEquals(1, backs) }
    }

    @Test fun payLaterConfirmationStaysUnpaid() {
        compose.setContent { MaterialTheme {
            ManualQrPaymentOverlay(order, qr, true,
                OrderSubmissionState(orderId=order.id, isComplete=true, paymentStatus="PAY_AT_COUNTER"), {}, {}, {}, {})
        } }
        compose.onNodeWithText("Unpaid · pay later at the counter").assertExists()
        compose.onNodeWithText("Done").assertIsDisplayed()
    }
}
