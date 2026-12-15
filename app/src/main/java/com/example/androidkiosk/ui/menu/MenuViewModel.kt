package com.example.androidkiosk.ui.menu

import com.touch.ordering.Cart
import com.touch.ordering.CheckoutDraft
import com.touch.ordering.MenuQuantityRules
import com.touch.ordering.ProductSelection
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.androidkiosk.admin.AuthManager
import com.example.androidkiosk.admin.DeviceAuthorizationState
import com.example.androidkiosk.domain.repository.AppSettingsRepository
import com.example.androidkiosk.domain.repository.MenuRepository
import com.example.androidkiosk.domain.repository.OrderSubmissionException
import com.example.androidkiosk.domain.repository.OrderRepository
import com.example.androidkiosk.model.AppSettings
import com.example.androidkiosk.model.CartItem
import com.example.androidkiosk.model.CategoryWithItems
import com.example.androidkiosk.model.ManualPaymentQr
import com.example.androidkiosk.model.MenuItem
import com.example.androidkiosk.model.Order
import com.example.androidkiosk.model.PaymentMethod
import com.example.androidkiosk.model.PaymentStatus
import com.example.androidkiosk.ui.menu.checkout.QrCheckoutState
import com.example.androidkiosk.ui.menu.checkout.VerifiedCheckout
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.UUID
import javax.inject.Inject

/** A direct submission may already exist on the server, even after access is lost. */
data class DirectSubmission(val order: Order, val uid: String?, val qr: ManualPaymentQr?)

data class OrderSubmissionState(
    val orderId: String? = null,
    val isSubmitting: Boolean = false,
    val isComplete: Boolean = false,
    val errorMessage: String? = null,
    val qrImage: String? = null,
    val paymentStatus: String? = null,
    val expiresAt: Long = 0L,
    val direct: DirectSubmission? = null
) {
    val pendingDirect: DirectSubmission? get() = direct?.takeUnless { isComplete }
}

@HiltViewModel
class MenuViewModel @Inject constructor(
    private val menuRepository: MenuRepository,
    private val orderRepository: OrderRepository,
    appSettingsRepository: AppSettingsRepository,
    private val authManager: AuthManager
) : ViewModel() {

    val authorizationState: StateFlow<DeviceAuthorizationState> = authManager.authorizationState
    val subscriptionEndAt: StateFlow<Long?> = orderRepository.subscriptionEndAt
    val lifecycleNotice: StateFlow<String?> = orderRepository.lifecycleNotice

    val categories: StateFlow<List<CategoryWithItems>> = menuRepository
        .observeCategories()
        .catch { e ->
            Timber.e(e, "Error observing categories")
            _errorMessage.value = "Unable to load menu. Please try again."
            _isLoading.value = false
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val bestSellers: StateFlow<List<MenuItem>> = menuRepository
        .observeBestSellers()
        .catch { e -> Timber.e(e, "Error observing best sellers") }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val appSettings: StateFlow<AppSettings> = appSettingsRepository
        .observeAppSettings()
        .catch { e -> Timber.e(e, "Error observing app settings") }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    val manualPaymentQr = menuRepository.observeManualPaymentQr()
        .catch { emit(null) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val inventoryStock: StateFlow<Map<String, Map<String, Int>>> = menuRepository
        .observeInventoryStock()
        .catch { e -> Timber.e(e, "Error observing inventory stock") }
        // Cart validation also reads this state when no composable is collecting it.
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _cartItems = MutableStateFlow<List<CartItem>>(emptyList())
    val cartItems: StateFlow<List<CartItem>> = _cartItems.asStateFlow()

    private val _submissionState = MutableStateFlow(OrderSubmissionState())
    private val verifiedCheckout = VerifiedCheckout(orderRepository, viewModelScope)
    private var cartClearedForOrderId: String? = null
    private var directSubmissionGeneration = 0L
    val submissionState: StateFlow<OrderSubmissionState> = _submissionState.asStateFlow()
    val qrCheckoutState: StateFlow<QrCheckoutState> = verifiedCheckout.state

    init {
        observeMenuData()
        viewModelScope.launch {
            verifiedCheckout.state.collect(::onQrCheckoutState)
        }
        viewModelScope.launch {
            authorizationState.collect { state ->
                val direct = _submissionState.value.direct
                if (!state.isAuthorized || (direct != null && direct.uid != state.uid)) {
                    if (!interruptDirectSubmission()) {
                        _submissionState.value = OrderSubmissionState(errorMessage = "This device is not registered. Ask an administrator to authorize its UID.")
                    }
                }
                if (state.isAuthorized) orderRepository.startSubscriptionObservation()
                else orderRepository.stopSubscriptionObservation()
            }
        }
    }

    private fun observeMenuData() {
        viewModelScope.launch {
            categories.collect { cats ->
                if (cats.isNotEmpty()) {
                    _isLoading.value = false
                    _errorMessage.value = null
                }
            }
        }
    }

    fun retryLoading() {
        _isLoading.value = true
        _errorMessage.value = null
        viewModelScope.launch {
            runCatching { menuRepository.refresh() }
                .onFailure { error ->
                    Timber.e(error, "Unable to refresh menu")
                    _isLoading.value = false
                    _errorMessage.value = "Unable to load menu. Please try again."
                }
        }
    }

    fun retryAuthorization() {
        viewModelScope.launch { authManager.refreshAuthorization() }
    }

    /** Current per-size limit for an item, so the UI can disable its increase control at the real cap. */
    fun quantityLimit(item: MenuItem, selectedSize: String): MenuQuantityRules.QuantityLimit {
        val effectiveSize = MenuQuantityRules.resolveSize(item, selectedSize)
        return Cart.limit(item, effectiveSize, inventoryStock.value)
    }

    fun addToCartWithQuantity(item: MenuItem, quantity: Int, selectedSize: String = "") {
        _cartItems.update { lines ->
            val stock = inventoryStock.value
            val choice = ProductSelection(item, stock["${item.categoryName}/${item.id}"], selectedSize, quantity, lines)
            choice.line?.let { Cart.add(lines, it, stock) } ?: lines
        }
    }

    fun removeFromCart(cartItem: CartItem) = updateQuantity(cartItem, 0)

    fun updateQuantity(cartItem: CartItem, newQuantity: Int) {
        _cartItems.update { Cart.setQuantity(it, cartItem, newQuantity, inventoryStock.value) }
    }

    private fun clearCart() {
        _cartItems.update { emptyList() }
    }

    fun confirmOrder(customerName: String): Order {
        _submissionState.value.pendingDirect?.let { return it.order }
        val draft = CheckoutDraft(_cartItems.value, customerName)
        require(draft.canConfirm) { draft.nameError ?: "Cannot submit an empty cart" }
        directSubmissionGeneration++
        val orderId = UUID.randomUUID().toString()
        val orderNumber = orderId.take(8).uppercase()
        val order = Order(
            id = orderId,
            orderNumber = orderNumber,
            customerName = draft.customerName,
            items = draft.items,
            total = draft.summary.total
        )
        _submissionState.value = OrderSubmissionState(orderId = order.id)
        return order
    }

    fun submitOrder(order: Order) = submitDirectOrder(order, null)

    fun reportManualQrPayment(order: Order, qr: ManualPaymentQr) =
        submitDirectOrder(order, qr)

    private fun submitDirectOrder(order: Order, qr: ManualPaymentQr?) {
        val previous = _submissionState.value
        if (previous.isSubmitting || previous.isComplete) return
        val pending = previous.pendingDirect?.order
        val authorization = authorizationState.value
        if (pending != null && previous.direct?.uid != authorization.uid) return
        if (verifiedCheckout.state.value is QrCheckoutState.Active) return
        val status = if (qr == null) PaymentStatus.PAY_AT_COUNTER else PaymentStatus.CUSTOMER_REPORTED_PAID
        if (pending != null && (pending.id != order.id || pending.paymentStatus != status)) {
            _submissionState.value = previous.copy(errorMessage = pendingMessage(pending))
            return
        }
        val accessError = when {
            !authorization.isAuthorized -> "This device is not registered. Ask an administrator to authorize its UID."
            (subscriptionEndAt.value ?: 0L) <= System.currentTimeMillis() ->
                "Branch access is paused by expiry, cancellation or closure. Ask the owner to check Records and access."
            else -> null
        }
        if (accessError != null) {
            _submissionState.value = if (pending != null) previous.copy(
                errorMessage = "Access is paused. Ask staff to check order #${pending.orderNumber}. Retry this order when access returns."
            ) else OrderSubmissionState(orderId = order.id, errorMessage = accessError)
            return
        }
        if (pending == null && !hasEnoughStock(order)) {
            _submissionState.value = OrderSubmissionState(
                orderId = order.id,
                errorMessage = "Some items no longer have enough stock. Return to the cart and update the order."
            )
            return
        }

        // The original payload (including the displayed revision) is the only safe retry.
        val submittedOrder = pending ?: order.copy(
            paymentMethod = if (qr == null) PaymentMethod.COUNTER else PaymentMethod.MANUAL_QR,
            paymentStatus = status,
            manualQrRevision = qr?.revision
        )
        val submitting = OrderSubmissionState(
            orderId = submittedOrder.id,
            direct = previous.pendingDirect ?: DirectSubmission(submittedOrder, authorization.uid, qr),
            paymentStatus = status.name,
            isSubmitting = true
        )
        _submissionState.value = submitting
        val generation = directSubmissionGeneration
        viewModelScope.launch {
            val result = orderRepository.submitOrder(submittedOrder)
            if (generation != directSubmissionGeneration || authorizationState.value != authorization) return@launch
            val error = result.exceptionOrNull()
            if (error == null) {
                clearCart()
                _submissionState.value = submitting.copy(isSubmitting = false, isComplete = true)
                return@launch
            }
            Timber.e(error, "Failed to submit order %s", submittedOrder.orderNumber)
            // A later rejection says nothing about an earlier request with a lost response.
            _submissionState.value = if (pending == null && error is OrderSubmissionException && !error.mayBePending) {
                OrderSubmissionState(orderId = submittedOrder.id, errorMessage = rejectionMessage(error))
            } else {
                submitting.copy(isSubmitting = false, errorMessage = pendingMessage(submittedOrder))
            }
        }
    }

    private fun pendingMessage(order: Order) =
        "We couldn’t confirm this order. Ask staff to check #${order.orderNumber} or retry this same order."

    private fun rejectionMessage(error: OrderSubmissionException): String {
        val detail = error.message.orEmpty()
        return when {
            detail.contains("manual QR", ignoreCase = true) ->
                "The manual QR changed or was removed. Ask staff to check your payment."
            detail.contains("plan expired", ignoreCase = true) -> "Branch access has expired. Ask staff for help."
            detail.contains("price changed", ignoreCase = true) || detail.contains("total changed", ignoreCase = true) ->
                "An item price changed. Return to the menu and review the cart."
            detail.contains("item is unavailable", ignoreCase = true) || detail.contains("size changed", ignoreCase = true) ->
                "An item or size is no longer available. Return to the menu and review the cart."
            detail.contains("inventory", ignoreCase = true) ->
                "Some items no longer have enough stock. Return to the cart and update the order."
            else -> "The order was not accepted. Ask staff for help."
        }
    }

    fun startQrPayment(order: Order) {
        if (_submissionState.value.pendingDirect != null) return
        if (_submissionState.value.isComplete || _submissionState.value.isSubmitting) return
        val current = verifiedCheckout.state.value
        if (current is QrCheckoutState.Active || current is QrCheckoutState.Paid) return
        if (!authorizationState.value.isAuthorized) {
            _submissionState.value = OrderSubmissionState(orderId = order.id, errorMessage = "This device is not registered.")
            return
        }
        if ((subscriptionEndAt.value ?: 0L) <= System.currentTimeMillis()) {
            _submissionState.value = OrderSubmissionState(orderId = order.id, errorMessage = "Branch access is paused by expiry, cancellation or closure. Ask the owner to check Records and access.")
            return
        }
        cartClearedForOrderId = null
        verifiedCheckout.start(order)
    }

    private fun onQrCheckoutState(state: QrCheckoutState) {
        when (state) {
            QrCheckoutState.Idle -> Unit
            is QrCheckoutState.Starting -> _submissionState.value = OrderSubmissionState(
                orderId = state.order.id,
                isSubmitting = true,
                paymentStatus = "creating"
            )
            is QrCheckoutState.AwaitingPayment -> _submissionState.value = OrderSubmissionState(
                orderId = state.order.id,
                qrImage = state.qrImage,
                paymentStatus = "awaiting_payment",
                expiresAt = state.expiresAt
            )
            is QrCheckoutState.Processing -> _submissionState.value = OrderSubmissionState(
                orderId = state.order.id,
                paymentStatus = "processing"
            )
            is QrCheckoutState.CancelPending -> _submissionState.value = OrderSubmissionState(
                orderId = state.order.id,
                paymentStatus = "cancel_requested"
            )
            is QrCheckoutState.Paid -> {
                if (cartClearedForOrderId != state.order.id) {
                    cartClearedForOrderId = state.order.id
                    clearCart()
                }
                _submissionState.value = OrderSubmissionState(
                    orderId = state.order.id,
                    isComplete = true,
                    paymentStatus = "paid"
                )
            }
            is QrCheckoutState.Failed -> _submissionState.value = OrderSubmissionState(
                orderId = state.order.id,
                errorMessage = state.message
            )
            is QrCheckoutState.Closed -> _submissionState.value = OrderSubmissionState(
                orderId = state.order.id,
                paymentStatus = state.session.status,
                errorMessage = state.message
            )
        }
    }

    fun cancelQrPayment(order: Order): Boolean {
        val active = verifiedCheckout.state.value as? QrCheckoutState.Active
        if (active != null && active.order.id != order.id) return false
        return verifiedCheckout.cancel()
    }

    private fun interruptDirectSubmission(): Boolean {
        directSubmissionGeneration++
        val current = _submissionState.value
        val pending = current.pendingDirect ?: return false
        _submissionState.value = current.copy(isSubmitting = false, errorMessage = pendingMessage(pending.order))
        return true
    }

    fun resetOrderFlow() {
        if (interruptDirectSubmission()) return
        cartClearedForOrderId = null
        verifiedCheckout.reset()
        _submissionState.value = OrderSubmissionState()
    }

    private fun hasEnoughStock(order: Order): Boolean {
        val stock = inventoryStock.value
        return order.items.all { it.quantity in 1..it.limit(stock).maxQuantity }
    }
}
