package com.example.androidkiosk.ui.menu

import com.touch.ordering.MenuQuantityRules
import com.example.androidkiosk.admin.AuthManager
import com.example.androidkiosk.admin.DeviceAuthorizationState
import com.example.androidkiosk.admin.DeviceRegistrationStatus
import com.example.androidkiosk.domain.repository.AppSettingsRepository
import com.example.androidkiosk.domain.repository.MenuRepository
import com.example.androidkiosk.domain.repository.OrderRepository
import com.example.androidkiosk.domain.repository.OrderSubmissionException
import com.example.androidkiosk.model.AppSettings
import com.example.androidkiosk.model.CategoryWithItems
import com.example.androidkiosk.model.MenuItem
import com.example.androidkiosk.model.Order
import com.example.androidkiosk.model.PaymentMethod
import com.example.androidkiosk.model.PaymentStatus
import com.example.androidkiosk.model.QrCheckoutSession
import com.example.androidkiosk.model.SizeOption
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MenuViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var menuRepository: MenuRepository
    private lateinit var orderRepository: RecordingOrderRepository
    private lateinit var settingsRepository: AppSettingsRepository
    private lateinit var authManager: AuthManager
    private lateinit var authorizationState: kotlinx.coroutines.flow.MutableStateFlow<DeviceAuthorizationState>

    private val sizedItem = MenuItem(
        id = "coffee",
        categoryName = "Drinks",
        name = "Coffee",
        price = 100.0,
        sizes = linkedMapOf(
            "Medium" to SizeOption(),
            "Large" to SizeOption(25.0)
        )
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        menuRepository = mockk(relaxed = true)
        orderRepository = RecordingOrderRepository()
        settingsRepository = mockk(relaxed = true)
        authManager = mockk(relaxed = true)
        authorizationState = kotlinx.coroutines.flow.MutableStateFlow(
            DeviceAuthorizationState("registered-test-uid", DeviceRegistrationStatus.AUTHORIZED)
        )
        every { authManager.authorizationState } returns authorizationState
        every { menuRepository.observeCategories() } returns flowOf(
            listOf(CategoryWithItems("Drinks", listOf(sizedItem)))
        )
        every { menuRepository.observeBestSellers() } returns flowOf(listOf(sizedItem))
        every { menuRepository.observeInventoryStock() } returns flowOf(
            mapOf("Drinks/coffee" to mapOf("Medium" to 2, "Large" to 1))
        )
        every { menuRepository.observeManualPaymentQr() } returns flowOf(null)
        every { settingsRepository.observeAppSettings() } returns flowOf(AppSettings())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `sizes create separate cart lines and apply modifiers`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.addToCartWithQuantity(sizedItem, 1, "Medium")
        viewModel.addToCartWithQuantity(sizedItem, 1, "Large")

        assertEquals(2, viewModel.cartItems.value.size)
        assertEquals(100.0, viewModel.cartItems.value.first { it.selectedSize == "Medium" }.price, 0.0)
        assertEquals(125.0, viewModel.cartItems.value.first { it.selectedSize == "Large" }.price, 0.0)
    }

    @Test
    fun `matching item ids in different categories keep separate prices stock and edits`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        val special = sizedItem.copy(categoryName = "Specials", price = 150.0)
        viewModel.addToCartWithQuantity(sizedItem, 3, "Medium")
        viewModel.addToCartWithQuantity(special, 3, "Medium")

        val lines = viewModel.cartItems.value
        assertEquals(listOf(2, 3), lines.map { it.quantity })
        val order = viewModel.confirmOrder("Guest")
        assertEquals(650.0, order.total, 0.0)
        viewModel.updateQuantity(lines.last(), 5)
        assertEquals(listOf(2, 5), viewModel.cartItems.value.map { it.quantity })
        viewModel.removeFromCart(lines.last())
        assertEquals(lines.first(), viewModel.cartItems.value.single())
        assertEquals(listOf(2, 3), order.items.map { it.quantity })
    }

    @Test
    fun `known inventory caps quantity and missing known size is unavailable`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        val itemWithMissingSize = sizedItem.copy(
            sizes = sizedItem.sizes + ("Small" to SizeOption(-10.0))
        )

        viewModel.addToCartWithQuantity(sizedItem, 10, "Medium")
        viewModel.addToCartWithQuantity(itemWithMissingSize, 1, "Small")

        assertEquals(2, viewModel.cartItems.value.single().quantity)
    }

    @Test
    fun `missing inventory item remains legacy untracked`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        val legacyItem = sizedItem.copy(id = "legacy")

        viewModel.addToCartWithQuantity(legacyItem, 4, "Medium")

        assertEquals(4, viewModel.cartItems.value.single().quantity)
    }

    @Test
    fun `confirmed order uses full stable id and size adjusted total`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Large")

        val first = viewModel.confirmOrder(" Guest ")

        assertEquals(36, first.id.length)
        assertEquals(8, first.orderNumber.length)
        assertEquals("Guest", first.customerName)
        assertEquals(125.0, first.total, 0.0)
        assertNotEquals(first.id, first.orderNumber)
    }

    @Test
    fun `successful submission clears cart and records explicit status`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Medium")
        val order = viewModel.confirmOrder("Guest")

        viewModel.submitOrder(order)
        advanceUntilIdle()

        assertTrue(viewModel.cartItems.value.isEmpty())
        assertTrue(viewModel.submissionState.value.isComplete)
        assertFalse(viewModel.submissionState.value.isSubmitting)
        assertEquals(1, orderRepository.submittedOrders.size)
        assertEquals(order.id, orderRepository.submittedOrders.single().id)
        assertEquals(PaymentMethod.COUNTER, orderRepository.submittedOrders.single().paymentMethod)
        assertEquals(
            PaymentStatus.PAY_AT_COUNTER,
            orderRepository.submittedOrders.single().paymentStatus
        )
    }

    @Test
    fun `double tap submits an order once`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Medium")
        val order = viewModel.confirmOrder("Guest")

        repeat(2) {
            viewModel.submitOrder(order)
        }
        advanceUntilIdle()

        assertEquals(1, orderRepository.submittedOrders.size)
    }

    @Test
    fun `failed submission preserves cart and retry reuses stable id`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Medium")
        val order = viewModel.confirmOrder("Guest")
        orderRepository.nextResult = Result.failure(IllegalStateException("offline"))

        viewModel.submitOrder(order)
        advanceUntilIdle()

        assertFalse(viewModel.cartItems.value.isEmpty())
        assertTrue(viewModel.submissionState.value.errorMessage != null)

        orderRepository.nextResult = Result.success(Unit)
        viewModel.submitOrder(order)
        advanceUntilIdle()

        assertTrue(viewModel.cartItems.value.isEmpty())
        assertTrue(viewModel.submissionState.value.isComplete)
        assertEquals(listOf(order.id, order.id), orderRepository.submittedOrders.map { it.id })
    }

    @Test
    fun `server price rejection keeps cart and tells customer to review it`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Medium")
        val order = viewModel.confirmOrder("Guest")
        orderRepository.nextResult = Result.failure(
            OrderSubmissionException("An item price changed; refresh the menu", mayBePending = false)
        )

        viewModel.submitOrder(order)
        advanceUntilIdle()

        assertTrue(viewModel.cartItems.value.isNotEmpty())
        assertTrue(viewModel.submissionState.value.errorMessage?.contains("price changed") == true)
        assertFalse(viewModel.submissionState.value.isComplete)
    }

    @Test
    fun `service outage and subsequent refusal never send customer back to edit a pending counter order`() = runTest(dispatcher) {
        val viewModel = createViewModel(); advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Medium")
        val order = viewModel.confirmOrder("Guest")
        for (failure in listOf(
            OrderSubmissionException("Order service unavailable (503). Retry with the same order."),
            OrderSubmissionException("An item is unavailable", mayBePending = false)
        )) {
            orderRepository.nextResult = Result.failure(failure)
            viewModel.submitOrder(order); advanceUntilIdle()
            val state = viewModel.submissionState.value
            assertEquals("PAY_AT_COUNTER", state.paymentStatus)
            assertTrue(state.errorMessage.orEmpty().contains("staff"))
            assertTrue(state.errorMessage.orEmpty().contains(order.orderNumber))
            assertFalse(state.errorMessage.orEmpty().contains("cart"))
        }
        assertEquals(listOf(order.id, order.id), orderRepository.submittedOrders.map { it.id })
    }

    @Test
    fun `initial definite counter rejection allows a cart correction instead of a retry lock`() = runTest(dispatcher) {
        val viewModel = createViewModel(); advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Medium")
        val order = viewModel.confirmOrder("Guest")
        orderRepository.nextResult = Result.failure(OrderSubmissionException("An item is unavailable", mayBePending = false))
        viewModel.submitOrder(order); advanceUntilIdle()
        val state = viewModel.submissionState.value
        assertEquals(null, state.pendingDirect)
        assertTrue(state.errorMessage.orEmpty().contains("cart"))
        assertFalse(state.errorMessage.orEmpty().contains("retry", ignoreCase = true))
        assertNotEquals(order.id, viewModel.confirmOrder("Guest").id)
    }

    @Test
    fun `authorization revocation preserves cart and blocks submission`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Medium")
        val order = viewModel.confirmOrder("Guest")
        authorizationState.value = DeviceAuthorizationState(
            uid = "registered-test-uid",
            status = DeviceRegistrationStatus.PENDING_REGISTRATION
        )

        viewModel.submitOrder(order)
        advanceUntilIdle()

        assertTrue(viewModel.cartItems.value.isNotEmpty())
        assertTrue(viewModel.submissionState.value.errorMessage?.contains("not registered") == true)
        assertTrue(orderRepository.submittedOrders.isEmpty())
    }

    @Test
    fun `expired branch keeps cart but blocks checkout`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Medium")
        val order = viewModel.confirmOrder("Guest")
        orderRepository.subscriptionExpiry.value = 0L

        viewModel.submitOrder(order)
        advanceUntilIdle()

        assertTrue(viewModel.cartItems.value.isNotEmpty())
        assertTrue(viewModel.submissionState.value.errorMessage?.contains("expiry") == true)
        assertTrue(orderRepository.submittedOrders.isEmpty())
    }

    @Test
    fun `decrementing to zero removes the cart line`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 2, "Medium")
        val line = viewModel.cartItems.value.single()

        viewModel.updateQuantity(line, 0)

        assertTrue(viewModel.cartItems.value.isEmpty())
    }

    @Test
    fun `increase beyond tracked stock is clamped`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Medium")
        val line = viewModel.cartItems.value.single()

        viewModel.updateQuantity(line, 99)

        assertEquals(2, viewModel.cartItems.value.single().quantity)
    }

    @Test
    fun `quantity limit reports its source for the ui`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        val stockLimit = viewModel.quantityLimit(sizedItem, "Medium")
        assertEquals(MenuQuantityRules.LimitSource.STOCK, stockLimit.source)
        assertEquals(2, stockLimit.maxQuantity)

        val untrackedLimit = viewModel.quantityLimit(sizedItem.copy(id = "legacy"), "Medium")
        assertEquals(MenuQuantityRules.LimitSource.MAX_ORDER_QUANTITY, untrackedLimit.source)
        assertEquals(99, untrackedLimit.maxQuantity)
    }

    @Test
    fun `direct submission stamps pay at counter even with legacy qr fields`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Large")
        val order = viewModel.confirmOrder("Guest")
            .copy(paymentMethod = PaymentMethod.QR_CODE, paymentStatus = PaymentStatus.CUSTOMER_REPORTED_PAID)

        viewModel.submitOrder(order)
        advanceUntilIdle()

        assertTrue(viewModel.cartItems.value.isEmpty())
        assertEquals(PaymentMethod.COUNTER, orderRepository.submittedOrders.single().paymentMethod)
        assertEquals(PaymentStatus.PAY_AT_COUNTER, orderRepository.submittedOrders.single().paymentStatus)
    }

    @Test
    fun `verified qr waits for provider before clearing cart`() = runTest(dispatcher) {
        val viewModel = createViewModel(); advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Medium")
        val order = viewModel.confirmOrder("Guest")
        orderRepository.qrStart = Result.success(QrCheckoutSession(
            order.id, order.orderNumber, order.total, "awaiting_payment", 99_999L, "data:image/png;base64,cXI="
        ))
        orderRepository.qrStatuses.add(QrCheckoutSession(order.id, order.orderNumber, order.total, "paid", 0L))
        viewModel.startQrPayment(order); advanceUntilIdle()
        assertTrue(viewModel.submissionState.value.isComplete)
        assertEquals("paid", viewModel.submissionState.value.paymentStatus)
        assertTrue(viewModel.cartItems.value.isEmpty())
        assertEquals(listOf(order.id), orderRepository.startedQrOrders.map { it.id })
    }

    @Test
    fun `interrupted qr creation retries the same order then polls confirmation`() = runTest(dispatcher) {
        val viewModel = createViewModel(); advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Medium")
        val order = viewModel.confirmOrder("Guest")
        orderRepository.qrStarts.add(Result.success(QrCheckoutSession(
            order.id, order.orderNumber, order.total, "creating", 99_999L
        )))
        orderRepository.qrStarts.add(Result.success(QrCheckoutSession(
            order.id, order.orderNumber, order.total, "awaiting_payment", 99_999L, "data:image/png;base64,cXI="
        )))
        orderRepository.qrStatuses.add(QrCheckoutSession(order.id, order.orderNumber, order.total, "paid", 0L))
        viewModel.startQrPayment(order); advanceUntilIdle()
        assertTrue(viewModel.submissionState.value.isComplete)
        assertEquals(listOf(order.id, order.id), orderRepository.startedQrOrders.map { it.id })
    }

    @Test
    fun `failed qr creation preserves cart and can be retried`() = runTest(dispatcher) {
        val viewModel = createViewModel(); advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Medium")
        val order = viewModel.confirmOrder("Guest")
        orderRepository.qrStart = Result.failure(com.example.androidkiosk.domain.repository.PaymentOperationException("QR Ph unavailable", mayBePending = false))
        viewModel.startQrPayment(order); advanceUntilIdle()
        assertTrue(viewModel.cartItems.value.isNotEmpty())
        assertTrue(viewModel.submissionState.value.errorMessage?.contains("unavailable") == true)
    }

    @Test
    fun `processing remains pending until verified paid`() = runTest(dispatcher) {
        val viewModel = createViewModel(); advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Medium")
        val order = viewModel.confirmOrder("Guest")
        orderRepository.qrStart = Result.success(QrCheckoutSession(order.id, order.orderNumber, order.total, "processing", 0L))
        orderRepository.qrStatuses.add(QrCheckoutSession(order.id, order.orderNumber, order.total, "paid", 0L))
        viewModel.startQrPayment(order); runCurrent()
        assertFalse(viewModel.submissionState.value.isComplete)
        assertTrue(viewModel.cartItems.value.isNotEmpty())
        advanceUntilIdle()
        assertTrue(viewModel.submissionState.value.isComplete)
    }

    @Test
    fun `cancel waits for provider and preserves cart until cancellation confirmed`() = runTest(dispatcher) {
        val viewModel = createViewModel(); advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Medium")
        val order = viewModel.confirmOrder("Guest")
        orderRepository.qrStart = Result.success(QrCheckoutSession(order.id, order.orderNumber, order.total, "awaiting_payment", 0L, "data:image/png;base64,cXI="))
        orderRepository.qrStatuses.add(QrCheckoutSession(order.id, order.orderNumber, order.total, "cancel_requested", 0L))
        orderRepository.qrStatuses.add(QrCheckoutSession(order.id, order.orderNumber, order.total, "cancelled", 0L))
        viewModel.startQrPayment(order); runCurrent()
        assertFalse(viewModel.cancelQrPayment(order)); runCurrent()
        assertEquals("cancel_requested", viewModel.submissionState.value.paymentStatus)
        assertEquals(null, viewModel.submissionState.value.qrImage)
        assertTrue(viewModel.cartItems.value.isNotEmpty())
        advanceUntilIdle()
        assertEquals("cancelled", viewModel.submissionState.value.paymentStatus)
        assertTrue(viewModel.cancelQrPayment(order))
        assertTrue(viewModel.cartItems.value.isNotEmpty())
    }

    @Test
    fun `lost creation response recovers same order instead of offering another payment`() = runTest(dispatcher) {
        val viewModel = createViewModel(); advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Medium")
        val order = viewModel.confirmOrder("Guest")
        orderRepository.qrStarts.add(Result.failure(java.io.IOException("connection lost")))
        orderRepository.qrStarts.add(Result.success(QrCheckoutSession(order.id, order.orderNumber, order.total, "awaiting_payment", 0L)))
        orderRepository.qrStatuses.add(QrCheckoutSession(order.id, order.orderNumber, order.total, "paid", 0L))
        viewModel.startQrPayment(order); runCurrent()
        assertEquals("creating", viewModel.submissionState.value.paymentStatus)
        assertEquals(null, viewModel.submissionState.value.errorMessage)
        advanceUntilIdle()
        assertTrue(viewModel.submissionState.value.isComplete)
        assertEquals(listOf(order.id, order.id), orderRepository.startedQrOrders.map { it.id })
    }

    @Test
    fun `manual QR paid now remains unverified and clears cart after submission`() = runTest(dispatcher) {
        val viewModel = createViewModel(); advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Medium")
        val order = viewModel.confirmOrder("Guest")
        val qr = com.example.androidkiosk.model.ManualPaymentQr("11111111-1111-4111-8111-111111111111", "unused", "GCash")
        viewModel.reportManualQrPayment(order, qr)
        viewModel.reportManualQrPayment(order, qr)
        advanceUntilIdle()
        assertEquals(1, orderRepository.submittedOrders.size)
        assertEquals(PaymentMethod.MANUAL_QR, orderRepository.submittedOrders.single().paymentMethod)
        assertEquals(qr.revision, orderRepository.submittedOrders.single().manualQrRevision)
        assertEquals("CUSTOMER_REPORTED_PAID", viewModel.submissionState.value.paymentStatus)
        assertTrue(viewModel.submissionState.value.isComplete)
        assertTrue(viewModel.cartItems.value.isEmpty())
    }

    @Test
    fun `manual QR lost response keeps order and choice until successful retry`() = runTest(dispatcher) {
        val viewModel = createViewModel(); advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Medium")
        val order = viewModel.confirmOrder("Guest")
        val qr = com.example.androidkiosk.model.ManualPaymentQr("11111111-1111-4111-8111-111111111111", "unused", "GCash")
        orderRepository.nextResult = Result.failure(java.io.IOException("response lost"))
        viewModel.reportManualQrPayment(order, qr); advanceUntilIdle()
        assertTrue(viewModel.cartItems.value.isNotEmpty())
        viewModel.submitOrder(order); advanceUntilIdle()
        assertEquals(1, orderRepository.submittedOrders.size)
        orderRepository.nextResult = Result.success(Unit)
        viewModel.reportManualQrPayment(order, qr); advanceUntilIdle()
        assertEquals(listOf(order.id, order.id), orderRepository.submittedOrders.map { it.id })
        assertTrue(orderRepository.submittedOrders.all { it.paymentMethod == PaymentMethod.MANUAL_QR })
        assertTrue(viewModel.submissionState.value.isComplete)
    }

    @Test
    fun `paused access during manual retry keeps the original payment choice and revision`() = runTest(dispatcher) {
        val viewModel = createViewModel(); advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Medium")
        val order = viewModel.confirmOrder("Guest")
        val qr = com.example.androidkiosk.model.ManualPaymentQr("11111111-1111-4111-8111-111111111111", "unused", "GCash")
        orderRepository.nextResult = Result.failure(java.io.IOException("response lost"))
        viewModel.reportManualQrPayment(order, qr); advanceUntilIdle()
        orderRepository.subscriptionExpiry.value = null
        viewModel.reportManualQrPayment(order, qr); advanceUntilIdle()
        assertEquals("CUSTOMER_REPORTED_PAID", viewModel.submissionState.value.paymentStatus)
        assertTrue(viewModel.submissionState.value.errorMessage.orEmpty().contains("staff"))

        orderRepository.subscriptionExpiry.value = Long.MAX_VALUE
        orderRepository.nextResult = Result.success(Unit)
        viewModel.submitOrder(order)
        viewModel.startQrPayment(order)
        viewModel.reportManualQrPayment(order, qr.copy(revision = "22222222-2222-4222-8222-222222222222"))
        advanceUntilIdle()
        assertTrue(orderRepository.startedQrOrders.isEmpty())
        assertEquals(2, orderRepository.submittedOrders.size)
        assertEquals(orderRepository.submittedOrders.first(), orderRepository.submittedOrders.last())
        assertTrue(viewModel.submissionState.value.isComplete)
    }

    @Test
    fun `pay later submits unpaid counter order and no QR revision`() = runTest(dispatcher) {
        val viewModel = createViewModel(); advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Medium")
        val order = viewModel.confirmOrder("Guest")
        viewModel.submitOrder(order); advanceUntilIdle()
        assertEquals("PAY_AT_COUNTER", viewModel.submissionState.value.paymentStatus)
        assertEquals(null, orderRepository.submittedOrders.single().manualQrRevision)
    }

    @Test
    fun `late manual submission cannot complete a reset flow or clear its cart`() = runTest(dispatcher) {
        val viewModel = createViewModel(); advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Medium")
        val order = viewModel.confirmOrder("Guest")
        val qr = com.example.androidkiosk.model.ManualPaymentQr("11111111-1111-4111-8111-111111111111", "unused", "GCash")
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        orderRepository.submissionGate = gate
        viewModel.reportManualQrPayment(order, qr); runCurrent()
        viewModel.resetOrderFlow()
        gate.complete(Unit); advanceUntilIdle()
        assertFalse(viewModel.submissionState.value.isComplete)
        assertTrue(viewModel.cartItems.value.isNotEmpty())
        assertEquals(order.id, viewModel.confirmOrder("Another guest").id)
        assertEquals("CUSTOMER_REPORTED_PAID", viewModel.submissionState.value.paymentStatus)
        viewModel.reportManualQrPayment(order, qr); advanceUntilIdle()
        assertTrue(viewModel.submissionState.value.isComplete)
    }

    @Test
    fun `interrupted counter checkout ignores late success and retries only on the same device`() = runTest(dispatcher) {
        val viewModel = createViewModel(); advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Medium")
        val order = viewModel.confirmOrder("Guest")
        val authorized = authorizationState.value
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        orderRepository.submissionGate = gate
        viewModel.submitOrder(order); runCurrent()
        authorizationState.value = authorized.copy(status = DeviceRegistrationStatus.AUTHENTICATING)
        runCurrent()
        authorizationState.value = authorized.copy(uid = "another-device")
        gate.complete(Unit); advanceUntilIdle()
        assertEquals("PAY_AT_COUNTER", viewModel.submissionState.value.paymentStatus)
        assertFalse(viewModel.submissionState.value.isSubmitting)
        assertFalse(viewModel.submissionState.value.isComplete)
        assertTrue(viewModel.cartItems.value.isNotEmpty())
        viewModel.submitOrder(order); advanceUntilIdle()
        assertEquals(1, orderRepository.submittedOrders.size)
        authorizationState.value = authorized; runCurrent()
        viewModel.resetOrderFlow()
        assertEquals(order.id, viewModel.confirmOrder("Another guest").id)
        viewModel.submitOrder(order.copy(id = "different-order"))
        viewModel.startQrPayment(order)
        viewModel.submitOrder(order.copy(customerName = "Changed")); advanceUntilIdle()
        assertTrue(orderRepository.startedQrOrders.isEmpty())
        assertEquals(2, orderRepository.submittedOrders.size)
        assertEquals(orderRepository.submittedOrders.first(), orderRepository.submittedOrders.last())
        assertTrue(viewModel.submissionState.value.isComplete)
    }

    @Test
    fun `definite initial manual rejection allows safe corrections`() = runTest(dispatcher) {
        val viewModel = createViewModel(); advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Medium")
        val order = viewModel.confirmOrder("Guest")
        val qr = com.example.androidkiosk.model.ManualPaymentQr("11111111-1111-4111-8111-111111111111", "unused", "GCash")
        orderRepository.nextResult = Result.failure(com.example.androidkiosk.domain.repository.OrderSubmissionException("An item price changed", mayBePending=false))
        viewModel.reportManualQrPayment(order, qr); advanceUntilIdle()
        assertEquals(null, viewModel.submissionState.value.paymentStatus)
        assertTrue(viewModel.cartItems.value.isNotEmpty())
    }

    @Test
    fun `a later refusal cannot erase an earlier uncertain manual submission`() = runTest(dispatcher) {
        val viewModel = createViewModel(); advanceUntilIdle()
        viewModel.addToCartWithQuantity(sizedItem, 1, "Medium")
        val order = viewModel.confirmOrder("Guest")
        val qr = com.example.androidkiosk.model.ManualPaymentQr("11111111-1111-4111-8111-111111111111", "unused", "GCash")
        orderRepository.nextResult = Result.failure(java.io.IOException("response lost"))
        viewModel.reportManualQrPayment(order, qr); advanceUntilIdle()
        orderRepository.nextResult = Result.failure(com.example.androidkiosk.domain.repository.OrderSubmissionException("Branch closed", mayBePending=false))
        viewModel.reportManualQrPayment(order, qr); advanceUntilIdle()
        assertEquals("CUSTOMER_REPORTED_PAID", viewModel.submissionState.value.paymentStatus)
        viewModel.submitOrder(order); advanceUntilIdle()
        assertEquals(2, orderRepository.submittedOrders.size)
    }

    private fun createViewModel() = MenuViewModel(
        menuRepository,
        orderRepository,
        settingsRepository,
        authManager
    )

    private class RecordingOrderRepository : OrderRepository {
        val subscriptionExpiry = kotlinx.coroutines.flow.MutableStateFlow<Long?>(Long.MAX_VALUE)
        override val subscriptionEndAt: kotlinx.coroutines.flow.StateFlow<Long?> = subscriptionExpiry
        val submittedOrders = mutableListOf<Order>()
        var nextResult: Result<Unit> = Result.success(Unit)
        var submissionGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
        var qrStart: Result<QrCheckoutSession> = Result.failure(IllegalStateException("unset"))
        val qrStarts = ArrayDeque<Result<QrCheckoutSession>>()
        val qrStatuses = ArrayDeque<QrCheckoutSession>()
        val startedQrOrders = mutableListOf<Order>()
        val cancelledQrOrders = mutableListOf<String>()

        override suspend fun submitOrder(order: Order): Result<Unit> {
            submittedOrders += order
            submissionGate?.await()
            return nextResult
        }

        override suspend fun startQrCheckout(order: Order): Result<QrCheckoutSession> {
            startedQrOrders += order
            return qrStarts.removeFirstOrNull() ?: qrStart
        }

        override suspend fun getQrCheckout(orderId: String): Result<QrCheckoutSession> =
            qrStatuses.removeFirstOrNull()?.let(Result.Companion::success)
                ?: Result.failure(IllegalStateException("No QR status queued"))

        override suspend fun cancelQrCheckout(orderId: String): Result<QrCheckoutSession> {
            cancelledQrOrders += orderId
            return getQrCheckout(orderId)
        }
    }
}
