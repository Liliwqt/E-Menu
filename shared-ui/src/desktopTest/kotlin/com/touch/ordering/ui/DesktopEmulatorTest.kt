package com.touch.ordering.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import java.net.URI
import java.net.http.*
import java.time.Duration
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopEmulatorTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build()
    private val branch = "company-demo/branches/branch-test"

    private fun fixture(path: String, value: String? = null): JsonElement {
        val url = "http://127.0.0.1:9000/$path.json?ns=demo-menu-kiosk-default-rtdb"
        val req = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(10)).header("Authorization", "Bearer owner")
        if (value != null) req.PUT(HttpRequest.BodyPublishers.ofString(value))
        val result = http.send(req.build(), HttpResponse.BodyHandlers.ofString())
        assertEquals(200, result.statusCode())
        return Json.parseToJsonElement(result.body())
    }

    @Test fun enrolledDeviceRecoversLostReceiptAfterRestartThenLosesAccess() {
        assumeTrue(System.getenv("EMENU_LOCAL_TEST") == "1")
        val home = folder.newFolder().toPath()
        val stock = "$branch/inventory/Drinks/tea/sizes/Large/stock"
        val api = DesktopApi("demo-only", DesktopEmulators())
        fun DesktopSession.poll() = runBlocking { sync() }
        val store = DeviceStore(home)
        var current by androidx.compose.runtime.mutableStateOf(DesktopSession(api, store))
        compose.setContent { DevicePreview(current.menu) }
        current.poll()
        val uid = checkNotNull(store.uid)
        assertEquals("Register device", current.status)
        val pointer = "kioskEnrollments/$uid"
        fixture(pointer, """{"companyId":"company-demo","branchId":"branch-test","isActive":true}""")
        fixture("billingEntitlements/company-demo/branch-test", """{"plan":"basic","subscriptionStatus":"active","periodEndAt":${System.currentTimeMillis()+180000}}""")
        fixture(branch, """{"kiosks":{"$uid":{"isActive":true,"kioskUid":"$uid","name":"Test"}},"categories":{"Drinks":{"tea":{"name":"Tea","price":90,"sizes":{"Large":20}}}},"inventory":{"Drinks":{"tea":{"sizes":{"Large":{"stock":0}}}}}}""")
        current.poll()
        compose.onNodeWithText("Tea").assertIsNotEnabled()
        fixture("$branch/inventory/Drinks/tea/sizes/Large", """{"currentStock":1}""")
        current.poll()
        compose.onNodeWithText("Tea").assertIsEnabled()
        compose.onNodeWithText("Tea").performClick()
        compose.onNodeWithText("Add to cart").performClick()
        compose.onNodeWithText("View cart · 1 item").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("Alex")
        compose.onNodeWithText("Review order").performClick()
        fixture("checkoutFixture/dropNextReceipt", "true")
        compose.onNodeWithText("Place order").performClick()
        runBlocking { current.sendNext() }
        assertNotNull("${current.status}: ${current.menu.counter?.rejection}", store.pending)
        compose.onNodeWithText("Order not confirmed").assertIsDisplayed()
        val id = Json.parseToJsonElement(store.pending!!).jsonObject.getValue("orderId").jsonPrimitive.content
        assertEquals(0, fixture(stock).jsonPrimitive.int)
        store.close()
        DeviceStore(home).use { reopened ->
            current = DesktopSession(DesktopApi("demo-only", DesktopEmulators()), reopened)
            current.poll()
            assertEquals(uid, reopened.uid)
            compose.onNodeWithText("Retry same order").performClick()
            runBlocking { current.sendNext() }
            compose.onNodeWithText("Order ${id.take(8).uppercase()}").assertIsDisplayed()
            compose.onNodeWithText("Unpaid · Pay at Counter").assertIsDisplayed()
            assertNull(reopened.pending)
            assertEquals(setOf(id), fixture("$branch/logs").jsonObject.keys)
            assertEquals(0, fixture(stock).jsonPrimitive.int)
            fixture("$pointer/isActive", "false")
            current.poll()
            compose.onNodeWithText("Tea").assertDoesNotExist()
            compose.onNodeWithText("Unpaid · Pay at Counter").assertDoesNotExist()
            assertEquals("Register device", current.status)
        }
    }
}
