package com.touch.ordering.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class DesktopOrderingTest {
    @get:Rule val compose = createComposeRule()

    @Test fun updateCheckChoosesOnlyTheNewestMatchingPublicStableDesktopAsset() {
        fun row(tag: String, file: String, draft: Boolean = false, prerelease: Boolean = false,
                host: String = "https://github.com/Liliwqt/E-Menu"): String {
            val name = "E-Menu-$tag-$file"
            return """{"tag_name":"v$tag","draft":$draft,"prerelease":$prerelease,"assets":[
                {"name":"$name","state":"uploaded","browser_download_url":"$host/releases/download/v$tag/$name"}]}"""
        }
        fun check(vararg rows: String) = newerRelease("1.2.0", "linux-amd64.deb", rows.joinToString(",", "[", "]"))
        assertNull(check(row("1.1.9", "linux-amd64.deb"), row("1.2.0", "linux-amd64.deb"),
            row("5.0.0", "linux-amd64.deb", draft = true), row("6.0.0", "linux-amd64.deb", prerelease = true),
            row("7.0.0", "windows-x64.msi"), row("8.0.0", "linux-amd64.deb", host = "https://example.test")))
        assertEquals("1.10.0", check(row("1.1.0", "apk"), row("1.10.0", "linux-amd64.deb"),
            row("1.2.1", "linux-amd64.deb"), "null", "{}"))
    }

    @Test fun browserFallbackDoesNotElectMenuModeAutomatically() {
        val dispatched = androidx.compose.runtime.mutableStateOf(false)
        val enrolled = androidx.compose.runtime.mutableStateOf(false)
        var actions = 0
        compose.setContent {
            WebEntry(null, null, null, true, dispatched.value, "1.2.1",
                canEnter = dispatched.value && enrolled.value, fallbackBrowserState = PortalBrowserState.Available,
                onWeb = {}, onBrowser = {}, onEnter = { actions++ })
        }
        val entry = compose.onNodeWithText("Enter menu mode")
        entry.assertIsNotEnabled()
        compose.runOnIdle { enrolled.value = true }
        entry.assertIsNotEnabled()
        compose.runOnIdle { dispatched.value = true }
        entry.assertIsEnabled()
        compose.runOnIdle { assertEquals(0, actions) }
        entry.performClick()
        compose.runOnIdle { assertEquals(1, actions) }
    }

    @Test fun linuxPortalFailureOffersOneBrowserClickButNeverOffersMenuMode() {
        val browserState = androidx.compose.runtime.mutableStateOf(PortalBrowserState.Available)
        var openClicks = 0
        compose.setContent {
            WebEntry("Menu", "fixture-device", "The embedded web app didn’t finish opening.",
                useBrowser = false, browserDispatched = false, version = "1.2.1", canEnter = false,
                fallbackBrowserState = browserState.value, onWeb = {}, onBrowser = {
                    openClicks++
                    browserState.value = PortalBrowserState.Opened
                }, onEnter = { fail("An external browser must not authorize Menu Mode") })
        }
        compose.onNodeWithText("Open web app in browser instead").assertIsEnabled().performClick()
        compose.onNodeWithText("Web app opened in browser").assertIsNotEnabled()
        compose.onNodeWithText("Enter menu mode").assertDoesNotExist()
        compose.onNodeWithText("fixture-device").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, openClicks) }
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
