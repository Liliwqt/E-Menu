package com.example.androidkiosk.data.repository

import com.touch.ordering.Cart
import com.example.androidkiosk.BuildConfig
import com.example.androidkiosk.admin.AuthManager
import com.example.androidkiosk.domain.repository.OrderSubmissionException
import com.example.androidkiosk.domain.repository.OrderRepository
import com.example.androidkiosk.model.Order
import com.example.androidkiosk.model.PaymentMethod
import com.example.androidkiosk.model.PaymentStatus
import com.example.androidkiosk.model.QrCheckoutSession
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import timber.log.Timber
import java.util.UUID
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.long
import kotlin.math.abs
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class OrderRepositoryImpl @Inject constructor(
    private val database: FirebaseDatabase,
    private val authManager: AuthManager,
    private val branchPathProvider: BranchPathProvider
) : OrderRepository {

    private val _subscriptionEndAt = MutableStateFlow<Long?>(null)
    override val subscriptionEndAt: StateFlow<Long?> = _subscriptionEndAt.asStateFlow()
    private val _lifecycleNotice = MutableStateFlow<String?>(null)
    override val lifecycleNotice: StateFlow<String?> = _lifecycleNotice.asStateFlow()
    private var billingBlocked = false
    private var entitlementRef: DatabaseReference? = null
    private var entitlementListener: ValueEventListener? = null
    private var lifecycleRef: DatabaseReference? = null
    private var lifecycleListener: ValueEventListener? = null
    private var entitlementExpiry: Long? = null
    private var lifecycleLoaded = false
    private var lifecycleStatus: String? = null
    private fun publishAccess() {
        _subscriptionEndAt.value = effectiveOrderExpiry(entitlementExpiry, lifecycleStatus, lifecycleLoaded, billingBlocked)
    }
    private var observationGeneration = 0

    override fun startSubscriptionObservation() {
        if (!branchPathProvider.isConfigured || entitlementListener != null) return
        val reference = database.getReference(
            "billingEntitlements/${branchPathProvider.companyId}/${branchPathProvider.branchId}"
        )
        val generation = ++observationGeneration
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (generation != observationGeneration) return
                entitlementExpiry = if (
                    snapshot.child("subscriptionStatus").getValue(String::class.java) in listOf("trialing", "active")
                ) snapshot.child("periodEndAt").getValue(Long::class.java) ?: 0L else 0L
                publishAccess()
            }
            override fun onCancelled(error: DatabaseError) {
                if (generation != observationGeneration) return
                entitlementExpiry = 0L
                publishAccess()
                Timber.e(error.toException(), "Unable to read branch subscription")
            }
        }
        entitlementRef = reference
        entitlementListener = listener
        _subscriptionEndAt.value = null
        reference.addValueEventListener(listener)
        val lifecycle = database.getReference("${branchPathProvider.companyId}/branches/${branchPathProvider.branchId}/lifecycle")
        val lifecycleObserver = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (generation != observationGeneration) return
                lifecycleStatus = snapshot.child("status").getValue(String::class.java)
                billingBlocked = snapshot.child("billingBlocked").getValue(Boolean::class.java) == true
                _lifecycleNotice.value = lifecycleNoticeText(lifecycleStatus, snapshot.child("deleteAt").getValue(Long::class.java))
                lifecycleLoaded = true
                publishAccess()
            }
            override fun onCancelled(error: DatabaseError) {
                if (generation != observationGeneration) return
                lifecycleStatus = "unreadable"
                _lifecycleNotice.value = "Branch access could not be checked. Ordering is paused; retry registration."
                lifecycleLoaded = true
                publishAccess()
                Timber.e(error.toException(), "Unable to read branch lifecycle")
            }
        }
        lifecycleRef = lifecycle
        lifecycleListener = lifecycleObserver
        lifecycle.addValueEventListener(lifecycleObserver)
    }

    override fun stopSubscriptionObservation() {
        observationGeneration++
        entitlementListener?.let { listener -> entitlementRef?.removeEventListener(listener) }
        lifecycleListener?.let { listener -> lifecycleRef?.removeEventListener(listener) }
        lifecycleListener = null
        lifecycleRef = null
        entitlementExpiry = null
        lifecycleLoaded = false
        lifecycleStatus = null
        billingBlocked = false
        _lifecycleNotice.value = null
        entitlementListener = null
        entitlementRef = null
        _subscriptionEndAt.value = null
    }

    override suspend fun submitOrder(order: Order): Result<Unit> {
        return try {
            check((order.paymentMethod == PaymentMethod.COUNTER && order.paymentStatus == PaymentStatus.PAY_AT_COUNTER) ||
                (order.paymentMethod == PaymentMethod.MANUAL_QR && order.paymentStatus == PaymentStatus.CUSTOMER_REPORTED_PAID && order.manualQrRevision != null)) {
                "QR Ph orders must use the verified payment flow"
            }
            validateOrder(order)
            check(authManager.authorizationState.value.isAuthorized) {
                "This device is not registered"
            }
            val token = authManager.idToken()
            val body = orderRequestJson(order, branchPathProvider.companyId, branchPathProvider.branchId)
            val response = withContext(Dispatchers.IO) {
                val connection = (URL(BuildConfig.ORDER_API_URL.trimEnd('/') + "/api/orders")
                    .openConnection() as HttpURLConnection)
                try {
                    connection.requestMethod = "POST"
                    connection.connectTimeout = 10000
                    connection.readTimeout = 25000
                    connection.doOutput = true
                    connection.setRequestProperty("Authorization", "Bearer $token")
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    val status = connection.responseCode
                    val responseText = (if (status in 200..299) connection.inputStream
                    else connection.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                    if (status !in 200..299) {
                        val detail = runCatching {
                            Json.parseToJsonElement(responseText).jsonObject["detail"]
                                ?.jsonPrimitive?.content
                        }.getOrNull()
                        throw OrderSubmissionException(detail ?: "Order service unavailable ($status). Retry with the same order.",
                            mayBePending = status >= 500 || status in setOf(408, 429))
                    }
                    responseText
                } finally {
                    connection.disconnect()
                }
            }
            val result = Json.parseToJsonElement(response).jsonObject
            check(result["orderId"]?.jsonPrimitive?.content == order.id) {
                "Order confirmation did not match the submitted order"
            }
            check(result["orderNumber"]?.jsonPrimitive?.content == order.orderNumber) {
                "Order confirmation number did not match"
            }
            check(result["paymentStatus"]?.jsonPrimitive?.content == order.paymentStatus?.name) {
                "Order payment status did not match the submission"
            }
            Timber.i("Order %s submitted through trusted checkout", order.orderNumber)
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (error.message?.contains("Device registration is inactive") == true) {
                authManager.reportAuthorizationDenied()
            }
            Timber.e(error, "Failed to submit order %s", order.orderNumber)
            Result.failure(error)
        }
    }

    override suspend fun startQrCheckout(order: Order): Result<QrCheckoutSession> = runCatching {
        validateOrder(order, requirePaymentSelection = false)
        val body = qrCheckoutRequestJson(order, branchPathProvider.companyId, branchPathProvider.branchId)
        parseQrCheckout(paymentRequest("/api/payments/qrph/checkouts", "POST", body), order.id)
    }

    override suspend fun getQrCheckout(orderId: String): Result<QrCheckoutSession> = runCatching {
        val company = branchPathProvider.companyId
        val branch = branchPathProvider.branchId
        parseQrCheckout(paymentRequest(
            "/api/payments/qrph/checkouts/$orderId?companyId=$company&branchId=$branch", "GET"
        ), orderId)
    }

    override suspend fun cancelQrCheckout(orderId: String): Result<QrCheckoutSession> = runCatching {
        val company = branchPathProvider.companyId
        val branch = branchPathProvider.branchId
        parseQrCheckout(paymentRequest(
            "/api/payments/qrph/checkouts/$orderId/cancel?companyId=$company&branchId=$branch", "POST"
        ), orderId)
    }

    private suspend fun paymentRequest(path: String, method: String, body: String? = null) =
        withContext(Dispatchers.IO) {
            check(authManager.authorizationState.value.isAuthorized) { "This device is not registered" }
            val token = authManager.idToken()
            val connection = URL(BuildConfig.ORDER_API_URL.trimEnd('/') + path).openConnection() as HttpURLConnection
            try {
                connection.useCaches = false
                connection.requestMethod = method
                connection.connectTimeout = 10000
                connection.readTimeout = 25000
                connection.setRequestProperty("Authorization", "Bearer $token")
                connection.setRequestProperty("Content-Type", "application/json")
                if (body != null) {
                    connection.doOutput = true
                    connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                val status = connection.responseCode
                val responseText = (if (status in 200..299) connection.inputStream else connection.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (status !in 200..299) {
                    val detail = runCatching {
                        Json.parseToJsonElement(responseText).jsonObject["detail"]?.jsonPrimitive?.content
                    }.getOrNull()
                    throw com.example.androidkiosk.domain.repository.PaymentOperationException(
                        detail ?: "Payment service unavailable ($status)",
                        mayBePending = connection.getHeaderField("X-Payment-Operation") != "not-started"
                    )
                }
                Json.parseToJsonElement(responseText).jsonObject
            } finally {
                connection.disconnect()
            }
        }

    private fun parseQrCheckout(result: kotlinx.serialization.json.JsonObject, expectedOrderId: String): QrCheckoutSession {
        val orderId = result["orderId"]?.jsonPrimitive?.content
            ?: error("Payment response omitted the order ID")
        check(orderId == expectedOrderId) { "Payment confirmation did not match the order" }
        return QrCheckoutSession(
            orderId = orderId,
            orderNumber = result["orderNumber"]?.jsonPrimitive?.content ?: orderId.take(8).uppercase(),
            total = result["total"]?.jsonPrimitive?.double ?: error("Payment response omitted the total"),
            status = result["status"]?.jsonPrimitive?.content ?: error("Payment response omitted the status"),
            expiresAt = result["expiresAt"]?.jsonPrimitive?.long ?: 0L,
            qrImage = result["qrImage"]?.jsonPrimitive?.content?.takeIf { it != "null" }
        )
    }

    private fun validateOrder(order: Order, requirePaymentSelection: Boolean = true) {
        require(runCatching { UUID.fromString(order.id) }.isSuccess) { "Order ID must be a UUID" }
        require(order.orderNumber.matches(Regex("[A-F0-9]{8}"))) { "Invalid display order number" }
        require(order.orderNumber == order.id.take(8).uppercase()) { "Display order number does not match ID" }
        require(
            order.customerName.isNotBlank() &&
                order.customerName == order.customerName.trim() &&
                order.customerName.length <= 80
        ) {
            "Invalid customer name"
        }
        require(order.items.isNotEmpty()) { "Order must contain at least one item" }
        if (requirePaymentSelection) {
            require(order.paymentMethod != null) { "Payment method is required" }
            require(order.paymentStatus != null) { "Payment status is required" }
            require((order.paymentMethod == PaymentMethod.COUNTER && order.paymentStatus == PaymentStatus.PAY_AT_COUNTER && order.manualQrRevision == null) ||
                (order.paymentMethod == PaymentMethod.MANUAL_QR && order.paymentStatus == PaymentStatus.CUSTOMER_REPORTED_PAID &&
                    order.manualQrRevision?.matches(Regex("[0-9a-f-]{36}")) == true)
            ) { "Only counter payment or an unverified manual QR report uses direct submission" }
        }
        require(order.items.all { item ->
            item.menuItem.id.isNotBlank() &&
                item.menuItem.categoryName.isNotBlank() &&
                item.menuItem.id.isFirebasePathSegment() &&
                item.menuItem.categoryName.isFirebasePathSegment() &&
                item.menuItem.name.isNotBlank() &&
                item.quantity in 1..99 &&
                item.price.isFinite() && item.price >= 0.0 &&
                if (item.menuItem.sizes.isEmpty()) {
                    item.selectedSize.isEmpty()
                } else {
                    item.selectedSize in item.menuItem.sizes && item.selectedSize.isFirebasePathSegment()
                }
        }) { "Order contains an invalid line item" }

        require(order.items.all { item ->
            val expected = item.menuItem.price +
                (item.menuItem.sizes[item.selectedSize]?.priceModifier ?: 0.0)
            expected.isFinite() && expected >= 0.0 && abs(expected - item.price) < 0.005
        }) { "Order line price does not match menu pricing" }

        val calculatedTotal = Cart.summary(order.items).total
        require(order.total.isFinite() && order.total >= 0.0 && abs(calculatedTotal - order.total) < 0.005) {
            "Order total does not match its line items"
        }
    }

    private fun String.isFirebasePathSegment(): Boolean =
        isNotBlank() && none { it == '.' || it == '#' || it == '$' || it == '[' || it == ']' || it == '/' }

    private companion object { const val DEFAULT_STOCK_SIZE = "Medium" }
}
