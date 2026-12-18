package com.touch.ordering.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class DesktopOrderingTest {
    @get:Rule val compose = createComposeRule()

    @Test fun updateCheckRequiresNewerStableVersionAndMatchingPlatformAsset() {
        fun check(tag: String, file: String) = newerRelease("1.2.0", "linux-amd64.deb",
            """{"tag_name":"v$tag","draft":false,"prerelease":false,"assets":[{"name":"E-Menu-$tag-$file","state":"uploaded"}]}""")
        assertNull(check("1.1.9", "linux-amd64.deb"))
        assertNull(check("1.2.1", "windows-x64.msi"))
        assertNull(check("1.2.0", "linux-amd64.deb"))
        assertEquals("1.10.0", check("1.10.0", "linux-amd64.deb"))
    }

    @get:Rule val folder = org.junit.rules.TemporaryFolder()

    @Test fun restartKeepsOneProtectedPendingOrderBoundToTheOriginalDevice() {
        val home = folder.newFolder().toPath()
        val order = "pending customer order"
        DeviceStore(home).use { store ->
            assertThrows(Exception::class.java) { DeviceStore(home).close() }
            store.remember(DeviceToken("one", "id", "private refresh", 1L))
            assertTrue(store.save(order))
            assertFalse(store.save("another"))
        }
        home.toFile().listFiles()!!.forEach {
            assertFalse(it.readText().contains(order))
            assertFalse(it.readText().contains("private refresh"))
        }
        DeviceStore(home).use { store ->
            assertEquals("one", store.uid)
            assertEquals("private refresh", store.refreshToken)
            assertEquals(order, store.pending)
            assertThrows(Exception::class.java) { store.remember(DeviceToken("two", "other", "new", 1L)) }
            assertFalse(store.discard("another"))
            assertTrue(store.discard(order))
        }
        DeviceStore(home).use { assertNull(it.pending) }
    }

    @Test fun orderUsesEnrolledBranchAndShowsOnlyConfirmedUnpaidReceipt() {
        val menu = DeviceCatalog()
        menu.update("""{"Drinks":{"tea":{"name":"Jasmine tea","price":90},"soda":{"name":"Soda","price":30,"manualUnavailable":true}}}""", "{}")
        lateinit var attempt: CounterRequest
        val storage = object : CounterStorage {
            override fun save(body: String) = true
            override fun discard(body: String) = true
        }
        assertTrue(menu.enableOrdering("company-liliw", "branch-cebu", storage, null) { attempt = it })
        compose.setContent { DevicePreview(menu) }
        compose.onNodeWithText("Soda").assertIsNotEnabled()
        compose.onNodeWithText("Jasmine tea").performClick()
        compose.onNodeWithText("Add to cart").performClick()
        compose.onNodeWithText("View cart · 1 item").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("Alex")
        compose.onNodeWithText("Review order").performClick()
        compose.onNodeWithText("Place order").performClick()
        val payload = Json.parseToJsonElement(attempt.body).jsonObject
        assertEquals(JsonPrimitive("company-liliw"), payload["companyId"])
        assertEquals(JsonPrimitive("branch-cebu"), payload["branchId"])
        assertEquals(JsonPrimitive("COUNTER"), payload["paymentMethod"])
        assertFalse(DeviceCatalog().enableOrdering("company-liliw", "branch-other", storage, attempt.body) { fail() })
        val id = payload.getValue("orderId").jsonPrimitive.content
        val number = id.take(8).uppercase()
        compose.runOnIdle { attempt.complete(200, """{"orderId":"$id","orderNumber":"$number","paymentStatus":"PAY_AT_COUNTER","total":90}""") }
        compose.onNodeWithText("Order $number").assertIsDisplayed()
        compose.onNodeWithText("Unpaid · Pay at Counter").assertIsDisplayed()
    }
}
