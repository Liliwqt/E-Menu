package com.example.androidkiosk.data.repository

import com.example.androidkiosk.BuildConfig
import com.example.androidkiosk.domain.repository.OrderSubmissionException
import com.example.androidkiosk.domain.repository.PaymentOperationException
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Blocking Android transport. The repository owns authentication and the IO dispatcher. */
internal class OrderHttpClient(
    private val origin: String = BuildConfig.ORDER_API_URL,
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpsURLConnection }
) {
    private companion object {
        // A QR image can contain 1,000,000 characters plus its JSON envelope.
        const val MAX_RESPONSE_BYTES = 2_000_000
        const val ORDERS = "/api/orders"
        const val CHECKOUTS = "/api/payments/qrph/checkouts"
        const val UUID = "[a-fA-F0-9]{8}(?:-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}"
        const val SCOPE = """\?companyId=company-[a-z0-9-]{1,112}&branchId=branch-[a-z0-9-]{1,113}"""
        val statusRoute = Regex("$CHECKOUTS/$UUID$SCOPE")
        val cancelRoute = Regex("$CHECKOUTS/$UUID/cancel$SCOPE")
    }

    fun request(path: String, method: String, token: String, body: String? = null): JsonObject {
        require(origin.removeSuffix("/") == BuildConfig.ORDER_API_URL) {
            "Untrusted order service origin"
        }
        require(token.isNotEmpty() && token.all { it in '!'..'~' }) { "Invalid credential" }
        val allowed = when (path) {
            ORDERS, CHECKOUTS -> method == "POST" && body != null
            else -> body == null && when (method) {
                "GET" -> statusRoute.matches(path)
                "POST" -> cancelRoute.matches(path)
                else -> false
            }
        }
        require(allowed) { "Invalid checkout request" }
        val connection = open(URL(BuildConfig.ORDER_API_URL + path))
        try {
            connection.instanceFollowRedirects = false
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
            if (status !in 200..599) throw IOException("Invalid checkout response")
            // A redirect is not evidence that the server refused the operation.
            if (status in 300..399) {
                if (path == ORDERS) throw OrderSubmissionException("Order service redirected. Retry the same order.")
                throw PaymentOperationException("Payment service redirected. Check this payment again.")
            }
            val text = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.use { readResponse(it) }.orEmpty()
            if (status !in 200..299) {
                val detail = runCatching {
                    Json.parseToJsonElement(text).jsonObject["detail"]?.jsonPrimitive?.content
                }.getOrNull()
                if (path == ORDERS) {
                    throw OrderSubmissionException(
                        detail ?: "Order service unavailable ($status). Retry with the same order.",
                        mayBePending = status >= 500 || status in setOf(408, 429)
                    )
                }
                throw PaymentOperationException(
                    detail ?: "Payment service unavailable ($status)",
                    mayBePending = connection.getHeaderField("X-Payment-Operation") != "not-started"
                )
            }
            return Json.parseToJsonElement(text).jsonObject
        } finally {
            connection.disconnect()
        }
    }

    private fun readResponse(input: InputStream): String {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        val bytes = ByteArrayOutputStream()
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return bytes.toString("UTF-8")
            if (bytes.size() + count > MAX_RESPONSE_BYTES) throw IOException("Checkout response too large")
            bytes.write(buffer, 0, count)
        }
    }
}
