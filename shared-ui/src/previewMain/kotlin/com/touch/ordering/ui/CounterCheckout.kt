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

/** One protected slot, bound to the authorized device. Never replace another order. */
interface CounterStorage {
    fun save(body: String): Boolean
    fun discard(body: String): Boolean
}

internal class CounterCheckout(
    private val companyId: String,
    private val branchId: String,
    val testOrder: Boolean,
    private val storage: CounterStorage?,
    private val send: (CounterRequest) -> Unit
) {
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

    private var active = true

    fun close() {
        active = false
        pending = null
        receipt = null
    }

    fun done() { receipt = null }

    private fun JsonObject.text(key: String, max: Int, optional: Boolean = false): String {
        val field = getValue(key).jsonPrimitive
        require(field.isString && field.content.length <= max && (optional || field.content.isNotBlank()))
        return field.content
    }

    private fun JsonObject.price(key: String): Double {
        val field = getValue(key).jsonPrimitive
        require(!field.isString && field.double in 0.0..1_000_000.0)
        return field.double
    }

    @OptIn(kotlin.uuid.ExperimentalUuidApi::class)
    private fun parseOrder(body: String): Order? = runCatching {
        val row = Json.parseToJsonElement(body).jsonObject
        require(row.size == 7 && row.toString() == body && row["companyId"] == JsonPrimitive(companyId) &&
            row["branchId"] == JsonPrimitive(branchId) && row["paymentMethod"] == JsonPrimitive("COUNTER"))
        val id = row.text("orderId", 36)
        require(Uuid.parse(id).toString() == id)
        val name = row.text("customerName", 80)
        require(name == name.trim())
        val items = row.getValue("items").jsonArray
        require(items.size in 1..99)
        for (item in items) with(item.jsonObject) {
            require(size == 5)
            text("categoryId", 120)
            text("itemId", 120)
            text("size", 40, optional = true)
            price("expectedUnitPrice")
            val quantity = getValue("quantity").jsonPrimitive
            require(!quantity.isString && quantity.int in 1..99)
        }
        Order(id, row.price("expectedTotal"), body)
    }.getOrNull()

    fun restore(body: String): Boolean {
        pending = parseOrder(body) ?: return false
        return true
    }

    @OptIn(kotlin.uuid.ExperimentalUuidApi::class)
    fun submit(draft: CheckoutDraft<Product>) {
        if (!active || pending != null || receipt != null || !draft.canConfirm) return
        val id = Uuid.random().toString()
        val total = (draft.summary.total * 100).roundToLong() / 100.0
        val body = buildJsonObject {
            put("companyId", companyId)
            put("branchId", branchId)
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
        val order = parseOrder(body)
        if (order == null) {
            rejection = "Order not sent. Review your cart and current prices."
            return
        }
        if (storage?.save(body) == false) {
            rejection = "Order not sent. Ask staff to check device storage."
            return
        }
        rejection = null
        pending = order
        dispatch(recovering = false)
    }

    val needsCleanup get() = pending != null && (receipt != null || rejection != null)

    fun retry() {
        val order = pending ?: return
        if (needsCleanup) {
            if (storage?.discard(order.body) != false) pending = null
        } else dispatch(recovering = true)
    }

    fun edit() { rejection = null }

    private fun dispatch(recovering: Boolean) {
        if (sending) return
        val (id, total, body) = pending ?: return
        sending = true
        send(CounterRequest(body) { status, response ->
            if (!active) return@CounterRequest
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
            if (receipt != null || rejection != null) {
                if (storage?.discard(body) != false) pending = null
            }
        })
    }
}
