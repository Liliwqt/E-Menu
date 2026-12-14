package com.example.androidkiosk.ui.menu.checkout

import com.example.androidkiosk.domain.repository.OrderRepository
import com.example.androidkiosk.domain.repository.PaymentOperationException
import com.example.androidkiosk.model.Order
import com.example.androidkiosk.model.QrCheckoutSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class VerifiedCheckoutTest {
    private val order = Order(
        id = "8fb46cb1-52a7-4e77-9030-b58be89b742f",
        orderNumber = "8FB46CB1",
        customerName = "Guest",
        items = emptyList(),
        total = 125.0
    )

    @Test
    fun `paid provider status completes checkout`() = runTest {
        val repository = FakeOrderRepository()
        val checkout = VerifiedCheckout(repository, this, 1L, 1L)
        repository.starts.add(Result.success(awaiting()))
        repository.statuses.add(Result.success(paid()))

        checkout.start(order)
        advanceUntilIdle()

        assertTrue("state=${checkout.state.value}", checkout.state.value is QrCheckoutState.Paid)
        assertEquals(listOf(order.id), repository.startedOrders.map { it.id })
        assertEquals(listOf(order.id), repository.statusOrders)
    }

    @Test
    fun `interrupted creation retries the same order before polling`() = runTest {
        val repository = FakeOrderRepository()
        val checkout = VerifiedCheckout(repository, this, 1L, 1L)
        repository.starts.add(Result.success(creating()))
        repository.starts.add(Result.success(awaiting()))
        repository.statuses.add(Result.success(paid()))

        checkout.start(order)
        advanceUntilIdle()

        assertTrue(checkout.state.value is QrCheckoutState.Paid)
        assertEquals(listOf(order.id, order.id), repository.startedOrders.map { it.id })
    }

    @Test
    fun `lost creation response recovers instead of failing`() = runTest {
        val repository = FakeOrderRepository()
        val checkout = VerifiedCheckout(repository, this, 1L, 1L)
        repository.starts.add(Result.failure(IOException("connection lost")))
        repository.starts.add(Result.success(awaiting()))
        repository.statuses.add(Result.success(paid()))

        checkout.start(order)
        advanceUntilIdle()

        assertTrue(checkout.state.value is QrCheckoutState.Paid)
        assertEquals(2, repository.startedOrders.size)
    }

    @Test
    fun `definitive refused start becomes a retryable failure`() = runTest {
        val repository = FakeOrderRepository()
        val checkout = VerifiedCheckout(repository, this, 1L, 1L)
        repository.starts.add(
            Result.failure(PaymentOperationException("QR Ph is unavailable", mayBePending = false))
        )

        checkout.start(order)
        advanceUntilIdle()

        val state = checkout.state.value
        assertTrue(state is QrCheckoutState.Failed)
        assertEquals("QR Ph is unavailable", (state as QrCheckoutState.Failed).message)
        assertTrue(state.canRetry)
    }

    @Test
    fun `cancel waits for provider and keeps the payment active`() = runTest {
        val repository = FakeOrderRepository()
        val checkout = VerifiedCheckout(repository, this, 1L, 1L)
        repository.starts.add(Result.success(awaiting()))
        repository.cancels.add(Result.success(cancelRequested()))
        repository.statuses.add(Result.success(paid()))

        checkout.start(order)
        runCurrent()
        assertFalse(checkout.cancel())
        assertTrue(checkout.state.value is QrCheckoutState.CancelPending)

        advanceUntilIdle()
        assertTrue(checkout.state.value is QrCheckoutState.Paid)
        assertEquals(listOf(order.id), repository.cancelledOrders)
    }

    @Test
    fun `cancellation stays pending while the provider still awaits payment`() = runTest {
        val repository = FakeOrderRepository()
        val checkout = VerifiedCheckout(repository, this, 1L, 1L)
        repository.starts.add(Result.success(awaiting()))
        repository.cancels.add(Result.success(cancelRequested()))
        repository.statuses.add(Result.success(awaiting()))
        repository.statuses.add(Result.success(paid()))

        checkout.start(order)
        runCurrent()
        assertFalse(checkout.cancel())
        runCurrent()
        assertTrue(checkout.state.value is QrCheckoutState.CancelPending)

        advanceTimeBy(1)
        runCurrent()
        assertTrue(checkout.state.value is QrCheckoutState.CancelPending)

        advanceUntilIdle()
        assertTrue(checkout.state.value is QrCheckoutState.Paid)
    }

    @Test
    fun `paid checkout cannot be cancelled`() = runTest {
        val repository = FakeOrderRepository()
        val checkout = VerifiedCheckout(repository, this, 1L, 1L)
        repository.starts.add(Result.success(awaiting()))
        repository.statuses.add(Result.success(paid()))

        checkout.start(order)
        advanceUntilIdle()
        assertTrue(checkout.state.value is QrCheckoutState.Paid)

        assertFalse(checkout.cancel())
        advanceUntilIdle()

        assertTrue(checkout.state.value is QrCheckoutState.Paid)
        assertTrue(repository.cancelledOrders.isEmpty())
    }

    @Test
    fun `cancellation retries while creation is still unresolved`() = runTest {
        val repository = FakeOrderRepository()
        val checkout = VerifiedCheckout(repository, this, 1L, 1L)
        val gate = CompletableDeferred<Result<QrCheckoutSession>>()
        repository.startGate = gate
        repository.cancels.add(Result.failure(IOException("provider session not ready")))
        repository.cancels.add(Result.success(cancelRequested()))
        repository.statuses.add(Result.failure(IOException("provider session not ready")))
        repository.statuses.add(Result.success(cancelled()))

        checkout.start(order)
        runCurrent()
        assertTrue(checkout.state.value is QrCheckoutState.Starting)

        assertFalse(checkout.cancel())
        runCurrent()
        assertTrue(checkout.state.value is QrCheckoutState.CancelPending)
        gate.complete(Result.success(awaiting()))

        advanceUntilIdle()

        val state = checkout.state.value
        assertTrue("state=$state", state is QrCheckoutState.Closed)
        assertEquals(QrCheckoutState.Closed.Reason.CANCELLED, (state as QrCheckoutState.Closed).reason)
        assertEquals(2, repository.cancelledOrders.size)
    }

    @Test
    fun `terminal provider statuses map to closed reasons`() = runTest {
        val cases = listOf(
            "expired" to QrCheckoutState.Closed.Reason.EXPIRED,
            "refunded" to QrCheckoutState.Closed.Reason.REFUNDED,
            "failed" to QrCheckoutState.Closed.Reason.FAILED
        )

        cases.forEach { (status, expectedReason) ->
            val repository = FakeOrderRepository()
            val checkout = VerifiedCheckout(repository, this, 1L, 1L)
            repository.starts.add(Result.success(awaiting()))
            repository.statuses.add(Result.success(status(status)))

            checkout.start(order)
            advanceUntilIdle()

            val state = checkout.state.value
            assertTrue("status=$status state=$state", state is QrCheckoutState.Closed)
            assertEquals(expectedReason, (state as QrCheckoutState.Closed).reason)
            assertTrue(state.message.isNotBlank())
        }
    }

    @Test
    fun `reset ignores a late creation response`() = runTest {
        val repository = FakeOrderRepository()
        val checkout = VerifiedCheckout(repository, this, 1L, 1L)
        val gate = CompletableDeferred<Result<QrCheckoutSession>>()
        repository.startGate = gate

        checkout.start(order)
        runCurrent()
        checkout.reset()
        assertEquals(QrCheckoutState.Idle, checkout.state.value)

        gate.complete(Result.success(awaiting()))
        advanceUntilIdle()

        assertEquals(QrCheckoutState.Idle, checkout.state.value)
        assertTrue(repository.statusOrders.isEmpty())
    }

    @Test
    fun `cancel completes closed when provider confirms cancellation`() = runTest {
        val repository = FakeOrderRepository()
        val checkout = VerifiedCheckout(repository, this, 1L, 1L)
        repository.starts.add(Result.success(awaiting()))
        repository.cancels.add(Result.success(cancelRequested()))
        repository.statuses.add(Result.success(cancelled()))

        checkout.start(order)
        runCurrent()
        assertFalse(checkout.cancel())
        advanceUntilIdle()

        val state = checkout.state.value
        assertTrue(state is QrCheckoutState.Closed)
        assertEquals(QrCheckoutState.Closed.Reason.CANCELLED, (state as QrCheckoutState.Closed).reason)
    }

    @Test
    fun `reset stops polling and returns to idle`() = runTest {
        val repository = FakeOrderRepository()
        val checkout = VerifiedCheckout(repository, this, 1L, 1L)
        repository.starts.add(Result.success(awaiting()))
        checkout.start(order)
        runCurrent()

        checkout.reset()
        advanceUntilIdle()

        assertEquals(QrCheckoutState.Idle, checkout.state.value)
        assertTrue(repository.statusOrders.isEmpty())
    }

    private fun creating() = QrCheckoutSession(
        orderId = order.id,
        orderNumber = order.orderNumber,
        total = order.total,
        status = "creating",
        expiresAt = 0L
    )

    private fun awaiting() = QrCheckoutSession(
        orderId = order.id,
        orderNumber = order.orderNumber,
        total = order.total,
        status = "awaiting_payment",
        expiresAt = 99_999L,
        qrImage = "data:image/png;base64,cXI="
    )

    private fun status(value: String) = QrCheckoutSession(
        orderId = order.id,
        orderNumber = order.orderNumber,
        total = order.total,
        status = value,
        expiresAt = 0L
    )

    private fun cancelRequested() = QrCheckoutSession(
        orderId = order.id,
        orderNumber = order.orderNumber,
        total = order.total,
        status = "cancel_requested",
        expiresAt = 0L
    )

    private fun paid() = QrCheckoutSession(
        orderId = order.id,
        orderNumber = order.orderNumber,
        total = order.total,
        status = "paid",
        expiresAt = 0L
    )

    private fun cancelled() = QrCheckoutSession(
        orderId = order.id,
        orderNumber = order.orderNumber,
        total = order.total,
        status = "cancelled",
        expiresAt = 0L
    )

    private class FakeOrderRepository : OrderRepository {
        val starts = ArrayDeque<Result<QrCheckoutSession>>()
        val statuses = ArrayDeque<Result<QrCheckoutSession>>()
        val cancels = ArrayDeque<Result<QrCheckoutSession>>()
        var startGate: CompletableDeferred<Result<QrCheckoutSession>>? = null
        val startedOrders = mutableListOf<Order>()
        val statusOrders = mutableListOf<String>()
        val cancelledOrders = mutableListOf<String>()

        override suspend fun submitOrder(order: Order): Result<Unit> = Result.success(Unit)

        override suspend fun startQrCheckout(order: Order): Result<QrCheckoutSession> {
            startedOrders += order
            val gate = startGate ?: return starts.removeFirstOrNull()
                ?: Result.failure(IllegalStateException("No start queued"))
            startGate = null
            return withContext(NonCancellable) { gate.await() }
        }

        override suspend fun getQrCheckout(orderId: String): Result<QrCheckoutSession> {
            statusOrders += orderId
            return statuses.removeFirstOrNull() ?: Result.failure(IllegalStateException("No status queued"))
        }

        override suspend fun cancelQrCheckout(orderId: String): Result<QrCheckoutSession> {
            cancelledOrders += orderId
            return cancels.removeFirstOrNull() ?: Result.failure(IllegalStateException("No cancel queued"))
        }
    }
}
