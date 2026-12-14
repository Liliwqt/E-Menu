package com.example.androidkiosk.ui.menu.checkout

import com.example.androidkiosk.domain.repository.OrderRepository
import com.example.androidkiosk.domain.repository.PaymentOperationException
import com.example.androidkiosk.model.Order
import com.example.androidkiosk.model.QrCheckoutSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed interface QrCheckoutState {
    data object Idle : QrCheckoutState

    sealed interface Active : QrCheckoutState {
        val order: Order
    }

    data class Starting(override val order: Order) : Active
    data class AwaitingPayment(
        override val order: Order,
        val qrImage: String?,
        val expiresAt: Long
    ) : Active
    data class Processing(override val order: Order) : Active
    data class CancelPending(override val order: Order) : Active

    data class Paid(val order: Order, val session: QrCheckoutSession) : QrCheckoutState
    data class Failed(val order: Order, val message: String, val canRetry: Boolean) : QrCheckoutState
    data class Closed(
        val order: Order,
        val reason: Reason,
        val session: QrCheckoutSession
    ) : QrCheckoutState {
        val message: String
            get() = when (reason) {
                Reason.EXPIRED ->
                    "The QR code expired. No order was placed and reserved stock was released."
                Reason.CANCELLED ->
                    "QR payment was cancelled. No order was placed."
                Reason.REFUNDED ->
                    "PayMongo refunded this payment. The order record remains; contact the merchant about the refund."
                Reason.FAILED ->
                    "Payment was not completed. No order was placed; use pay at counter or try again."
            }

        enum class Reason { EXPIRED, CANCELLED, REFUNDED, FAILED }
    }
}

class VerifiedCheckout(
    private val repository: OrderRepository,
    private val scope: CoroutineScope,
    private val pollIntervalMs: Long = 2_000L,
    private val createRetryIntervalMs: Long = 1_000L
) {
    private val _state = MutableStateFlow<QrCheckoutState>(QrCheckoutState.Idle)
    val state: StateFlow<QrCheckoutState> = _state.asStateFlow()

    private var job: Job? = null
    private var generation = 0L

    fun start(order: Order) {
        val current = _state.value
        if (current is QrCheckoutState.Active || current is QrCheckoutState.Paid) return
        if (order.id.isBlank() || order.total <= 0.0) {
            _state.value = QrCheckoutState.Failed(
                order = order,
                message = "The order is not ready for QR payment.",
                canRetry = false
            )
            return
        }

        job?.cancel()
        val epoch = ++generation
        _state.value = QrCheckoutState.Starting(order)
        job = scope.launch { createAndPoll(order, epoch) }
    }

    fun cancel(): Boolean {
        val current = _state.value
        if (current is QrCheckoutState.Paid) return false
        if (current !is QrCheckoutState.Active) {
            reset()
            return true
        }
        if (current is QrCheckoutState.CancelPending) return false

        job?.cancel()
        val epoch = ++generation
        _state.value = QrCheckoutState.CancelPending(current.order)
        job = scope.launch { cancelAndPoll(current.order, epoch) }
        return false
    }

    fun reset() {
        generation++
        job?.cancel()
        job = null
        _state.value = QrCheckoutState.Idle
    }

    private suspend fun createAndPoll(order: Order, epoch: Long) {
        var creationPending = true

        while (scope.isActive && epoch == generation) {
            val result = if (creationPending) {
                repository.startQrCheckout(order)
            } else {
                repository.getQrCheckout(order.id)
            }
            if (epoch != generation) return

            val session = result.getOrNull()
            if (session == null) {
                val error = result.exceptionOrNull()
                if (error is PaymentOperationException && !error.mayBePending) {
                    _state.value = QrCheckoutState.Failed(
                        order = order,
                        message = error.message ?: "QR Ph is unavailable.",
                        canRetry = true
                    )
                    return
                }
                if (creationPending) {
                    _state.value = QrCheckoutState.Starting(order)
                    delay(createRetryIntervalMs)
                } else {
                    delay(pollIntervalMs)
                }
                continue
            }

            if (creationPending && session.status == "creating") {
                _state.value = QrCheckoutState.Starting(order)
                delay(createRetryIntervalMs)
                continue
            }

            creationPending = false
            apply(order, session)
            if (_state.value !is QrCheckoutState.Active) return
            delay(pollIntervalMs)
        }
    }

    private suspend fun cancelAndPoll(order: Order, epoch: Long) {
        var cancelAccepted = false

        while (scope.isActive && epoch == generation) {
            if (!cancelAccepted) {
                val cancelResult = repository.cancelQrCheckout(order.id)
                if (epoch != generation) return
                val session = cancelResult.getOrNull()
                if (session != null) {
                    apply(order, session)
                    if (_state.value !is QrCheckoutState.Active) return
                    cancelAccepted = session.status == "cancel_requested"
                }
            }

            delay(pollIntervalMs)
            val result = repository.getQrCheckout(order.id)
            if (epoch != generation) return
            val session = result.getOrNull()
            if (session == null) {
                cancelAccepted = false
                continue
            }

            apply(order, session)
            if (_state.value !is QrCheckoutState.Active) return
            cancelAccepted = session.status == "cancel_requested"
        }
    }

    private fun apply(order: Order, session: QrCheckoutSession) {
        val cancelling = _state.value is QrCheckoutState.CancelPending
        _state.value = when {
            session.isPaid -> QrCheckoutState.Paid(order, session)
            session.status == "cancel_requested" -> QrCheckoutState.CancelPending(order)
            cancelling && session.isPending -> QrCheckoutState.CancelPending(order)
            session.status == "creating" -> QrCheckoutState.Starting(order)
            session.status == "awaiting_payment" -> QrCheckoutState.AwaitingPayment(
                order = order,
                qrImage = session.qrImage,
                expiresAt = session.expiresAt
            )
            session.status == "processing" -> QrCheckoutState.Processing(order)
            session.isPending -> QrCheckoutState.CancelPending(order)
            else -> QrCheckoutState.Closed(
                order = order,
                reason = when (session.status) {
                    "expired" -> QrCheckoutState.Closed.Reason.EXPIRED
                    "cancelled" -> QrCheckoutState.Closed.Reason.CANCELLED
                    "refunded" -> QrCheckoutState.Closed.Reason.REFUNDED
                    else -> QrCheckoutState.Closed.Reason.FAILED
                },
                session = session
            )
        }
    }
}
