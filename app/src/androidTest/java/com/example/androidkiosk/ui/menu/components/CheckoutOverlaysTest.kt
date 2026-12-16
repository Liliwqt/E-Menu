package com.example.androidkiosk.ui.menu.components

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.androidkiosk.model.MenuItem
import com.example.androidkiosk.model.Order
import com.example.androidkiosk.model.QrCheckoutSession
import com.example.androidkiosk.model.SizeOption
import com.example.androidkiosk.ui.menu.checkout.QrCheckoutState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CheckoutOverlaysTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val order = Order(
        id = "8fb46cb1-52a7-4e77-9030-b58be89b742f",
        orderNumber = "8FB46CB1",
        customerName = "Guest",
        items = emptyList(),
        total = 125.0
    )

    private val qrImage = "data:image/png;base64," +
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAusB9Y9Zl1sAAAAASUVORK5CYII="

    private fun awaitingState() = QrCheckoutState.AwaitingPayment(
        order = order,
        qrImage = qrImage,
        expiresAt = 99_999L
    )

    private fun paidState() = QrCheckoutState.Paid(
        order = order,
        session = QrCheckoutSession(
            orderId = order.id,
            orderNumber = order.orderNumber,
            total = order.total,
            status = "paid",
            expiresAt = 0L
        )
    )

    @Test
    fun qrAwaitingRendersVerifiedScanActions() {
        var cancels = 0
        composeRule.setContent {
            MaterialTheme {
                QRPaymentOverlay(
                    order = order,
                    state = awaitingState(),
                    onRetry = {},
                    onRequestCancel = { cancels++ },
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithContentDescription("QR Ph code for order 8FB46CB1").assertExists()
        composeRule.onNodeWithText("Scan with GCash or any QR Ph-compatible banking app.").assertExists()
        composeRule.onNodeWithText("Waiting for verified payment…").assertExists()
        composeRule.onNodeWithContentDescription("Cancel QR payment").performClick()
        composeRule.runOnIdle { assertEquals(1, cancels) }
    }

    @Test
    fun counterSubmissionIsSingleFire() {
        var submissions = 0
        composeRule.setContent {
            MaterialTheme {
                CounterPaymentOverlay(
                    order = order,
                    isSubmitting = false,
                    isComplete = false,
                    onSubmit = { submissions++ },
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithText("SUBMIT ORDER").performClick().assertIsNotEnabled()
        composeRule.runOnIdle { assertEquals(1, submissions) }
    }

    @Test
    fun uncertainCounterSubmissionBlocksBackAndCloseButAllowsSameOrderRetry() {
        lateinit var dispatcher: OnBackPressedDispatcher
        var dismissals = 0
        var retries = 0
        composeRule.setContent {
            dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            BackHandler { dismissals++ }
            MaterialTheme {
                CounterPaymentOverlay(
                    order = order,
                    isSubmitting = false,
                    isComplete = false,
                    mayBePending = true,
                    errorMessage = "Ask staff to check #8FB46CB1.",
                    onSubmit = { retries++ },
                    onDismiss = { dismissals++ }
                )
            }
        }
        composeRule.runOnIdle { dispatcher.onBackPressed() }
        composeRule.onNodeWithContentDescription("Close").assertIsNotEnabled()
        composeRule.onNodeWithText("Ask staff to check #8FB46CB1.").assertExists()
        composeRule.onNodeWithText("Retry this order").performClick()
        composeRule.runOnIdle {
            assertEquals(0, dismissals)
            assertEquals(1, retries)
        }
    }

    @Test
    fun collapsedCategoriesExposeSelectionAndFullTouchTargets() {
        composeRule.setContent {
            MaterialTheme {
                SideCategoryPanel(listOf("Drinks", "Bakery"), selectedIndex = 0, isExpanded = false,
                    onToggleExpand = {}, onCategoryClick = {})
            }
        }
        composeRule.onNodeWithContentDescription("Expand").assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithContentDescription("Drinks").assertIsSelected().assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithContentDescription("Bakery").assertIsNotSelected().assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun itemDetailSelectsSizeAndDisablesOutOfStockSelection() {
        val item = MenuItem(
            id = "coffee",
            categoryName = "Drinks",
            name = "Coffee",
            price = 100.0,
            sizes = linkedMapOf(
                "Medium" to SizeOption(),
                "Large" to SizeOption(25.0)
            )
        )
        val events = mutableListOf<String>()
        composeRule.setContent {
            MaterialTheme {
                ItemDetailOverlay(
                    item = item,
                    stockBySize = mapOf("Medium" to 0, "Large" to 1),
                    onDismiss = { events += "dismiss" },
                    onAddToCart = { _, _, size -> events += size }
                )
            }
        }

        composeRule.onNodeWithText("Out of stock").assertExists()
        composeRule.onNodeWithText("Add to Cart").assertIsNotEnabled()
        composeRule.onNodeWithText("Large +₱25.00").performClick()
        composeRule.onNodeWithText("₱125.00").assertExists()
        // The action must finish once, without waiting for an animation or another frame.
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithText("Add to Cart").performClick().performClick()
        composeRule.runOnIdle { assertEquals(listOf("Large", "dismiss"), events) }
    }

    @Test
    fun qrFailureShowsRetryAction() {
        var retries = 0
        composeRule.setContent {
            MaterialTheme {
                QRPaymentOverlay(
                    order = order,
                    state = QrCheckoutState.Failed(order, "QR Ph is unavailable.", canRetry = true),
                    onRetry = { retries++ },
                    onRequestCancel = {},
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithText("QR payment unavailable").assertExists()
        composeRule.onNodeWithText("Try again").performClick()
        composeRule.runOnIdle { assertEquals(1, retries) }
    }

    @Test
    fun registrationScreenDisplaysAnonymousUidAndRetries() {
        var retries = 0
        composeRule.setContent {
            MaterialTheme {
                DeviceRegistrationScreen(
                    uid = "new-anonymous-kiosk-uid",
                    message = null,
                    onRetry = { retries++ }
                )
            }
        }

        composeRule.onNodeWithText("new-anonymous-kiosk-uid").assertExists()
        composeRule.onNodeWithText("Check registration").performClick()
        composeRule.runOnIdle { assertEquals(1, retries) }
    }

    @Test
    fun registrationScreenUsesDeviceWording() {
        composeRule.setContent {
            MaterialTheme {
                DeviceRegistrationScreen(
                    uid = "uid",
                    message = null,
                    onRetry = {}
                )
            }
        }

        composeRule.onNodeWithText("Device registration required").assertExists()
    }

    private val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)

    @Test fun menuSkeletonAnnouncesLoading() {
        composeRule.setContent { MaterialTheme { LoadingScreen() } }
        composeRule.onNodeWithContentDescription("Loading menu").assert(polite)
    }

    // ── Order confirmation ──────────────────────────────────────────────

    @Test
    fun qrSuccessWaitsForDoneInsteadOfAutoDismissing() {
        var dismissals = 0
        composeRule.setContent {
            MaterialTheme {
                QRPaymentOverlay(
                    order = order,
                    state = paidState(),
                    onRetry = {},
                    onRequestCancel = {},
                    onDismiss = { dismissals++ }
                )
            }
        }

        composeRule.onNodeWithText("Payment confirmed").assert(polite)
        composeRule.onNodeWithText("Done / Next customer").assertExists()

        // The previous build auto-dismissed success after 1500 ms; wait past that to prove it no longer does.
        Thread.sleep(2200)
        composeRule.waitForIdle()

        assertEquals(0, dismissals)
        composeRule.onNodeWithText("Done / Next customer").assertExists()
    }

    @Test
    fun counterSuccessWaitsForDoneInsteadOfAutoDismissing() {
        var dismissals = 0
        composeRule.setContent {
            MaterialTheme {
                CounterPaymentOverlay(
                    order = order,
                    isSubmitting = false,
                    isComplete = true,
                    onSubmit = {},
                    onDismiss = { dismissals++ }
                )
            }
        }

        composeRule.onNodeWithText("Order submitted.", substring = true).assert(polite)
        composeRule.onNodeWithText("Done / Next customer").assertExists()

        Thread.sleep(2200)
        composeRule.waitForIdle()

        assertEquals(0, dismissals)
        composeRule.onNodeWithText("Done / Next customer").assertExists()
    }

    @Test
    fun doneDismissesQrConfirmationOnce() {
        var dismissals = 0
        composeRule.setContent {
            MaterialTheme {
                QRPaymentOverlay(
                    order = order,
                    state = paidState(),
                    onRetry = {},
                    onRequestCancel = {},
                    onDismiss = { dismissals++ }
                )
            }
        }

        val done = composeRule.onNodeWithText("Done / Next customer")
        composeRule.mainClock.autoAdvance = false
        done.performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, dismissals)
        done.performSemanticsAction(SemanticsActions.OnClick)
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(1, dismissals)
    }

    @Test
    fun doneDismissesCounterConfirmationOnce() {
        var dismissals = 0
        composeRule.setContent {
            MaterialTheme {
                CounterPaymentOverlay(
                    order = order,
                    isSubmitting = false,
                    isComplete = true,
                    onSubmit = {},
                    onDismiss = { dismissals++ }
                )
            }
        }

        val done = composeRule.onNodeWithText("Done / Next customer")
        composeRule.mainClock.autoAdvance = false
        done.performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, dismissals)
        done.performSemanticsAction(SemanticsActions.OnClick)
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(1, dismissals)
    }

    @Test
    fun qrSuccessConfirmationKeepsVerifiedPaymentCopy() {
        composeRule.setContent {
            MaterialTheme {
                QRPaymentOverlay(
                    order = order,
                    state = paidState(),
                    onRetry = {},
                    onRequestCancel = {},
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithText(
            "PayMongo confirmed this QR Ph payment. Your order has been sent to the branch."
        ).assertExists()
    }

    @Test
    fun qrCancellationPendingDisablesCloseAndKeepsPaymentOpen() {
        composeRule.setContent {
            MaterialTheme {
                QRPaymentOverlay(
                    order = order,
                    state = QrCheckoutState.CancelPending(order),
                    onRetry = {},
                    onRequestCancel = {},
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithContentDescription("Cancel QR payment").assertIsNotEnabled()
        composeRule.onNodeWithText(
            "Cancellation requested. Waiting for PayMongo to confirm the outcome. Please keep this screen open."
        ).assertExists()
    }

    // ── Responsive item detail ──────────────────────────────────────────

    @Test
    fun itemDetailShowsUnknownInventoryMessageWhenStockIsUnknown() {
        val untracked = MenuItem(
            id = "tea",
            categoryName = "Drinks",
            name = "Tea",
            price = 50.0
        )
        composeRule.setContent {
            MaterialTheme {
                ItemDetailOverlay(
                    item = untracked,
                    stockBySize = null,
                    onDismiss = {},
                    onAddToCart = { _, _, _ -> }
                )
            }
        }

        composeRule.onNodeWithText("Availability checked when ordering").assertExists()
    }

    @Test
    fun itemDetailMarksUnavailableSizesAndLabelsQuantityControls() {
        val item = MenuItem(
            id = "coffee",
            categoryName = "Drinks",
            name = "Coffee",
            price = 100.0,
            sizes = linkedMapOf(
                "Medium" to SizeOption(),
                "Large" to SizeOption(25.0)
            )
        )
        composeRule.setContent {
            MaterialTheme {
                ItemDetailOverlay(
                    item = item,
                    stockBySize = mapOf("Medium" to 0, "Large" to 2),
                    onDismiss = {},
                    onAddToCart = { _, _, _ -> }
                )
            }
        }

        composeRule.onNodeWithText("Medium — Sold out").assertExists()

        // The default (sold-out) size explains that increase is unavailable.
        composeRule.onNodeWithContentDescription("Increase quantity of Coffee (Medium), unavailable")
            .assertExists()

        // Select the available size so the availability line reflects tracked stock.
        composeRule.onNodeWithText("Large +₱25.00").performClick()
        composeRule.onNodeWithContentDescription("Decrease quantity of Coffee (Large)", substring = true)
            .assertExists()
        composeRule.onNodeWithContentDescription("Increase quantity of Coffee (Large)", substring = true)
            .assertExists()
        // Tracked stock is stated plainly. The 99-per-order ceiling is only surfaced on the
        // disabled control's accessible label, never as visible copy.
        composeRule.onNodeWithText("2 left in stock").assertExists()
    }

    @Test
    fun itemDetailKeepsPrimaryActionReachableWithManySizesAndLargeFonts() {
        val item = MenuItem(
            id = "combo",
            categoryName = "Drinks",
            name = "Signature Iced Caramel Macchiato With Extra Cream",
            price = 100.0,
            sizes = linkedMapOf(
                "Small" to SizeOption(),
                "Medium" to SizeOption(),
                "Large" to SizeOption(25.0),
                "Extra Large" to SizeOption(40.0),
                "Family" to SizeOption(80.0),
                "Party" to SizeOption(150.0)
            )
        )
        composeRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)
                ) {
                    Box(Modifier.requiredSize(360.dp, 520.dp)) {
                        ItemDetailOverlay(
                            item = item,
                            stockBySize = null,
                            onDismiss = {},
                            onAddToCart = { _, _, _ -> }
                        )
                    }
                }
            }
        }

        composeRule.onNodeWithText("Add to Cart").assertIsDisplayed()
    }
}
