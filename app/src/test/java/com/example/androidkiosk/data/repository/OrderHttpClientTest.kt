package com.example.androidkiosk.data.repository

import com.example.androidkiosk.domain.repository.OrderSubmissionException
import com.example.androidkiosk.domain.repository.PaymentOperationException
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class OrderHttpClientTest {
    private val origin = "https://e-menu-web-production.up.railway.app"

    private class Response(url: URL, val status: Int, val payload: String = "{}") : HttpURLConnection(url) {
        override fun getInputStream() = payload.byteInputStream()
        override fun getErrorStream() = payload.byteInputStream()
        val sent = ByteArrayOutputStream()
        var closed = false
        override fun connect() = Unit
        override fun disconnect() { closed = true }
        override fun usingProxy() = false
        override fun getOutputStream() = sent
        override fun getResponseCode() = status
        override fun getHeaderField(name: String?) = when (name) {
            "Location" -> "https://example.org/redirect"
            "X-Payment-Operation" -> "not-started"
            else -> null
        }
    }

    @Test fun redirectsCannotForwardCredentialsOrReleaseTheOrderForReplacement() {
        for (status in listOf(301, 302, 303, 307, 308)) {
            lateinit var response: Response
            val client = OrderHttpClient(origin) { Response(it, status).also { response = it } }
            val direct = assertThrows(OrderSubmissionException::class.java) {
                client.request("/api/orders", "POST", "fixture", "{}")
            }
            assertFalse(response.instanceFollowRedirects)
            assertTrue(direct.mayBePending)
            assertTrue(response.closed)
            val qr = assertThrows(PaymentOperationException::class.java) {
                client.request("/api/payments/qrph/checkouts", "POST", "fixture", "{}")
            }
            assertFalse(response.instanceFollowRedirects)
            assertTrue(qr.mayBePending)
            assertTrue(response.closed)
        }
    }

    private val checkout = "/api/payments/qrph/checkouts"
    private val order = "$checkout/12345678-1234-4567-8123-123456789abc"
    private val scope = "?companyId=company-demo&branchId=branch-one"

    @Test fun allFourCheckoutOperationsSendOnlyTheExpectedBodyAndDoNotCache() {
        for ((path, method, body) in listOf(
            Triple("/api/orders", "POST", "{}"), Triple(checkout, "POST", "{}"),
            Triple("$order$scope", "GET", null), Triple("$order/cancel$scope", "POST", null)
        )) {
            lateinit var response: Response
            val client = OrderHttpClient("$origin/") { Response(it, 200).also { response = it } }
            client.request(path, method, "fixture", body)
            assertEquals(origin + path, response.url.toString())
            assertEquals(method, response.requestMethod)
            assertEquals("Bearer fixture", response.getRequestProperty("Authorization"))
            assertEquals(body.orEmpty(), response.sent.toString("UTF-8"))
            assertFalse(response.useCaches)
            assertFalse(response.instanceFollowRedirects)
            assertTrue(response.closed)
        }
    }

    @Test fun explicitRejectionsStillAllowCorrectionsButTimeoutsKeepTheirIdentity() {
        for (status in listOf(400, 409, 408, 429, 503)) {
            val client = OrderHttpClient(origin) { Response(it, status, """{"detail":"fixture"}""") }
            val failure = assertThrows(OrderSubmissionException::class.java) {
                client.request("/api/orders", "POST", "fixture", "{}")
            }
            assertEquals("fixture", failure.message)
            assertEquals(status != 400 && status != 409, failure.mayBePending)
        }
        val qr = OrderHttpClient(origin) { Response(it, 409) }
        assertFalse(assertThrows(PaymentOperationException::class.java) {
            qr.request(checkout, "POST", "fixture", "{}")
        }.mayBePending)
    }

    @Test fun responsesAreBoundedEvenWithoutContentLength() {
        val oversized = """{"detail":"${"x".repeat(2_000_000)}"}"""
        for (status in listOf(200, 400)) {
            lateinit var response: Response
            val client = OrderHttpClient(origin) { Response(it, status, oversized).also { response = it } }
            assertThrows(java.io.IOException::class.java) {
                client.request(checkout, "POST", "fixture", "{}")
            }
            assertTrue(response.closed)
        }
    }

    @Test fun onlyCheckoutRoutesCanCarryAuthorization() {
        val client = OrderHttpClient(origin) { throw AssertionError("Unexpected connection") }
        for (path in listOf("@example.org/api/orders", "//example.org", "/api/other", "$checkout/../orders",
            "$order$scope&branchId=branch-two", "$order/cancel$scope#extra", "$order%2Fcancel$scope")) {
            assertThrows(IllegalArgumentException::class.java) { client.request(path, "GET", "fixture") }
        }
        assertThrows(IllegalArgumentException::class.java) { client.request("/api/orders", "GET", "fixture") }
        assertThrows(IllegalArgumentException::class.java) { client.request("$order$scope", "GET", "fixture\ninvalid") }
    }

    @Test fun unsafeDestinationsNeverOpenAnAuthenticatedConnection() {
        val rejectOpen: (URL) -> Nothing = { throw AssertionError("Unexpected connection") }
        for (unsafe in listOf(
            origin.replace("https:", "http:"), "$origin.example.org", "$origin@example.org",
            "$origin:444", "$origin?next=", "$origin#fragment", "$origin/other", "https://example.org"
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                OrderHttpClient(unsafe, rejectOpen).request("/api/orders", "POST", "fixture", "{}")
            }
        }
    }
}
