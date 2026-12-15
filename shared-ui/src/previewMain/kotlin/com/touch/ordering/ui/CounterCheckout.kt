package com.touch.ordering.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.touch.ordering.CheckoutDraft
import kotlinx.serialization.json.*
import kotlin.math.roundToLong
import kotlin.uuid.Uuid

fun interface CounterTransport {
    fun send(request: CounterRequest)
}

/** One HTTP attempt. The native host supplies authentication, never prices or payment state. */
class CounterRequest internal constructor(val body: String, private var finish: ((Int, String) -> Unit)?) {
    fun complete(status: Int, response: String) {
        val callback = finish ?: return
        finish = null
        callback(status, response)
    }
}

internal class CounterCheckout(private val send: (CounterRequest) -> Unit) {
    private data class Order(val id: String, val total: Double, val body: String)
    private var pending by mutableStateOf<Order?>(null)
    val pendingTotal get() = pending?.total
    var sending by mutableStateOf(false)
        private set
    var rejection by mutableStateOf<String?>(null)
        private set

    data class Receipt(val number: String, val total: Double)
    var receipt by mutableStateOf<Receipt?>(null)
        private set

    fun done() { receipt = null }

    @OptIn(kotlin.uuid.ExperimentalUuidApi::class)
    fun submit(draft: CheckoutDraft<Product>) {
        if (pending != null || receipt != null || !draft.canConfirm) return
        val id = Uuid.random().toString()
        val total = (draft.summary.total * 100).roundToLong() / 100.0
        val body = buildJsonObject {
            put("companyId", "company-demo")
            put("branchId", "branch-test")
            put("paymentMethod", "COUNTER")
            put("customerName", draft.customerName)
            put("orderId", id)
            put("expectedTotal", total)
            putJsonArray("items") {
                draft.items.forEach { line ->
                    addJsonObject {
                        put("categoryId", line.menuItem.categoryName)
                        put("itemId", line.menuItem.id)
                        put("size", line.selectedSize)
                        put("quantity", line.quantity)
                        put("expectedUnitPrice", line.price)
                    }
                }
            }
        }.toString()
        rejection = null
        pending = Order(id, total, body)
        dispatch(recovering = false)
    }

    fun retry() = dispatch(recovering = true)

    fun edit() { rejection = null }

    private fun dispatch(recovering: Boolean) {
        if (sending) return
        val (id, total, body) = pending ?: return
        sending = true
        send(CounterRequest(body) { status, response ->
            sending = false
            if (status == 200) receipt = runCatching {
                val result = Json.parseToJsonElement(response).jsonObject
                val number = id.take(8).uppercase()
                require(result["orderId"] == JsonPrimitive(id))
                require(result["orderNumber"] == JsonPrimitive(number))
                require(result["paymentStatus"] == JsonPrimitive("PAY_AT_COUNTER"))
                val amount = result.getValue("total").jsonPrimitive
                require(!amount.isString && amount.double == total)
                Receipt(number, total)
            }.getOrNull()
            // A denial during recovery doesn't prove that the original request failed.
            if (!recovering) rejection = when (status) {
                401, 403 -> "Ordering is paused. Ask staff to check device and branch access."
                400, 404, 409, 422 -> "Order not accepted. Review your cart and current prices."
                else -> null
            }
            if (receipt != null || rejection != null) pending = null
        })
    }
}
