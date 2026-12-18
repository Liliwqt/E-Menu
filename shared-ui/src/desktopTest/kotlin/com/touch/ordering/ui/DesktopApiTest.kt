package com.touch.ordering.ui

import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import org.junit.Assert.assertThrows
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopApiTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { start() }
    private val port = server.address.port
    private val api = DesktopApi("demo-only", DesktopEmulators(port, port, port))

    @After fun stop() = server.stop(0)

    private val requests = java.util.concurrent.LinkedBlockingQueue<String>()

    private fun reply(path: String, body: String, status: Int = 200) {
        server.createContext(path) { exchange ->
            exchange.use {
                val sent = it.requestBody.bufferedReader().readText()
                requests.add("${it.requestMethod} ${it.requestURI} $sent".trimEnd())
                val data = body.toByteArray()
                it.sendResponseHeaders(status, data.size.toLong())
                it.responseBody.write(data)
            }
        }
    }

    private val token = DeviceToken("device-1", "id+token=", "not-for-database", Long.MAX_VALUE)

    @Test fun checkoutPreservesBodyAndStatusWithoutFollowingRedirectsOrExposingTokens() {
        val body = """{"customerName":"José","orderId":"fixed-id"}"""
        val path = "/api/orders"
        val receipt = """{"orderNumber":"12345678"}"""
        val statuses = java.util.concurrent.LinkedBlockingQueue(listOf(200, 401, 403, 409, 503, 307))
        server.createContext(path) { exchange ->
            exchange.use {
                val status = statuses.remove()
                val submitted = it.requestBody.bufferedReader().readText()
                val headers = it.requestHeaders
                requests.add("${it.requestMethod} ${it.requestURI} ${headers.getFirst("Authorization")} ${headers.getFirst("Content-Type")} $submitted")
                if (status == 307) it.responseHeaders.add("Location", "http://127.0.0.1:$port/redirect")
                val response = (if (status == 200) receipt else "private").toByteArray()
                it.sendResponseHeaders(status, response.size.toLong())
                it.responseBody.write(response)
            }
        }
        reply("/redirect", "unexpected")
        assertEquals(200 to receipt, api.order(token, body))
        for (status in listOf(401, 403, 409, 503)) assertEquals(status to "", api.order(token, body))
        assertThrows(IOException::class.java) { api.order(token, body) }
        assertEquals(List(6) { "POST $path Bearer id+token= application/json $body" }, requests.toList())
        val bad = token.copy(idToken = "private\r\nnew-header: bad")
        val error = assertThrows(IllegalArgumentException::class.java) { api.order(bad, body) }
        assertTrue("private" !in error.stackTraceToString())
    }

    @Test fun snapshotRevalidatesPerDeviceAndBranchAndNeverUsesCacheAfterDenial() {
        val scope = DeviceBranch("company-demo", "branch-test")
        val root = "/company-demo/branches/branch-test"
        val menu = """{"Drinks":{}}"""
        val tags = java.util.concurrent.LinkedBlockingQueue<String>()
        server.createContext("$root/categories.json") { exchange ->
            exchange.use {
                val tag = it.requestHeaders.getFirst("If-None-Match").orEmpty()
                tags.add(tag)
                if (tag.isEmpty()) {
                    it.responseHeaders.add("ETag", "\"cat1\"")
                    it.sendResponseHeaders(200, menu.length.toLong())
                    it.responseBody.write(menu.toByteArray())
                } else it.sendResponseHeaders(304, -1)
            }
        }
        reply("$root/inventory.json", "null")
        val expected = BranchMenu(menu, "{}")
        assertEquals(expected, api.snapshot(token, scope))
        assertEquals(expected, api.snapshot(token, scope))
        assertEquals(expected, api.snapshot(token.copy(uid = "device-2"), scope))
        assertEquals(listOf("", "\"cat1\"", ""), tags.toList())
        server.removeContext("$root/inventory.json")
        reply("$root/inventory.json", "denied", 403)
        assertThrows(DeviceDenied::class.java) { api.snapshot(token, scope) }
        assertThrows(IllegalArgumentException::class.java) { api.snapshot(token, scope.copy(branchId = "branch-x?auth=bad")) }
    }

    @Test fun onlyActiveEnrollmentWithSafeBranchKeysAuthorizesReads() {
        val path = "/kioskEnrollments/device-1.json"
        val active = """{"companyId":"company-demo","branchId":"branch-test","isActive":true}"""
        reply(path, active)
        assertEquals(DeviceBranch("company-demo", "branch-test"), api.enrollment(token))
        assertEquals("GET $path?ns=demo-menu-kiosk-default-rtdb&auth=id%2Btoken%3D", requests.remove())
        server.removeContext(path)
        for (record in listOf("null", active.replace("true", "false"), active.replace("true", "\"true\""),
            active.replace("demo", "../other"), active.replace("test", "%2Fadmin"))) {
            reply(path, record)
            assertEquals(null, api.enrollment(token))
            server.removeContext(path)
        }
        assertThrows(IllegalArgumentException::class.java) { api.enrollment(token.copy(uid = "other/../uid")) }
        reply(path, "private", 401)
        assertThrows(DeviceDenied::class.java) { api.enrollment(token) }
        server.removeContext(path)
        reply(path, "private", 503)
        assertThrows(IOException::class.java) { api.enrollment(token) }
    }

    @Test fun refreshSeparatesInvalidCredentialsFromRateLimitsAndCorruptResponses() {
        val path = "/securetoken.googleapis.com/v1/token"
        val denied = """{"error":{"message":"INVALID_REFRESH_TOKEN"}}"""
        reply(path, denied, 400)
        assertThrows(DeviceDenied::class.java) { api.refresh("revoked") }
        server.removeContext(path)
        for ((status, body) in listOf(429 to denied, 503 to denied, 400 to "quota", 200 to "{private")) {
            reply(path, body, status)
            val error = assertThrows(IOException::class.java) { api.refresh("private") }
            assertTrue("private" !in error.stackTraceToString())
            server.removeContext(path)
        }
    }

    @Test fun anonymousDeviceRenewsTheSameIdentityWithoutPrintingCredentials() {
        reply("/identitytoolkit.googleapis.com/v1/accounts:signUp",
            """{"localId":"device-1","idToken":"first-id","refreshToken":"refresh+token&=","expiresIn":"3600"}""")
        reply("/securetoken.googleapis.com/v1/token",
            """{"user_id":"device-1","id_token":"next-id","refresh_token":"rotated","expires_in":"3600"}""")
        val now = System.currentTimeMillis()
        val first = api.signIn()
        val next = api.refresh(first.refreshToken)
        assertEquals("""POST /identitytoolkit.googleapis.com/v1/accounts:signUp?key=demo-only {"returnSecureToken":true}""", requests.remove())
        assertEquals("POST /securetoken.googleapis.com/v1/token?key=demo-only grant_type=refresh_token&refresh_token=refresh%2Btoken%26%3D", requests.remove())
        assertEquals("device-1", first.uid)
        assertEquals("first-id", first.idToken)
        assertEquals("refresh+token&=", first.refreshToken)
        assertEquals(first.uid, next.uid)
        assertEquals("next-id", next.idToken)
        assertEquals("rotated", next.refreshToken)
        for (token in listOf(first, next)) {
            assertTrue(token.expiresAtMillis in (now + 3600000)..(System.currentTimeMillis() + 3600000))
            assertTrue(token.idToken !in token.toString() && token.refreshToken !in token.toString())
        }
    }
}
