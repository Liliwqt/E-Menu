package com.touch.ordering.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MenuPreviewTest {
    @get:Rule val compose = createComposeRule()

    @Test fun emulatorCatalogWaitsForStockAndNeverOffersCheckoutOrSamples() {
        val menu = DeviceCatalog()
        compose.setContent { DevicePreview(menu) }
        val categories = """{"Drinks":{"tea":{"name":"Jasmine tea","price":90,"sizes":{"Medium":0}}}}"""
        compose.onNodeWithText("Iced latte").assertDoesNotExist()
        compose.runOnIdle { menu.update(categories, """{"Drinks":{"tea":{"sizes":{"Medium":{"stock":0}}}}}""") }
        compose.onNodeWithText("Jasmine tea").assertIsNotEnabled()
        compose.runOnIdle { menu.update(categories, """{"Drinks":{"tea":{"sizes":{"Medium":3}}}}""") }
        compose.onNodeWithText("Jasmine tea").performClick()
        compose.onNodeWithText("Add to cart").performClick()
        compose.onNodeWithText("View cart · 1 item").performClick()
        compose.onNodeWithText("Total: ₱90.00").assertIsDisplayed()
        compose.onNodeWithText("Review order").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.runOnIdle { menu.clear() }
        compose.onNodeWithText("Jasmine tea", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Total: ₱90.00").assertDoesNotExist()
        compose.runOnIdle { menu.update(categories, "{}") }
        compose.onNodeWithText("View cart").performClick()
        compose.onNodeWithText("Your cart is empty").assertIsDisplayed()
    }

    private fun reviewTea(menu: DeviceCatalog, reduced: Boolean = false) {
        compose.setContent {
            CompositionLocalProvider(LocalOrderingReducedMotion provides reduced) { DevicePreview(menu) }
        }
        compose.onNodeWithText("Jasmine tea").performClick()
        compose.onNodeWithText("Add to cart").performClick()
        compose.onNodeWithText("View cart · 1 item").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("  Alex  ")
        compose.onNodeWithText("Review order").performClick()
    }

    private fun CounterRequest.receipt(total: Int): String {
        val id = kotlinx.serialization.json.Json.parseToJsonElement(body).jsonObject.getValue("orderId").jsonPrimitive.content
        return """{"orderId":"$id","orderNumber":"${id.take(8).uppercase()}","paymentStatus":"PAY_AT_COUNTER","total":$total}"""
    }

    @Test fun counterRejectionPreservesTheCartAndRevocationDiscardsPendingResults() {
        val menu = DeviceCatalog()
        val categories = """{"Drinks":{"tea":{"name":"Jasmine tea","price":90}}}"""
        menu.update(categories, "{}")
        lateinit var current: CounterRequest
        menu.enableCounter { current = it }
        reviewTea(menu)
        val place = compose.onNodeWithText("Place test order")
        place.performClick()
        compose.runOnIdle { current.complete(403, "") }
        compose.onNodeWithText("Ordering is paused", substring = true).assertIsDisplayed()
        place.performClick()
        compose.runOnIdle { current.complete(409, "") }
        compose.onNodeWithText("Review your cart", substring = true).assertIsDisplayed()
        compose.runOnIdle { menu.update(categories, """{"Drinks":{"tea":{"sizes":{"Medium":0}}}}""") }
        place.assertIsNotEnabled()
        compose.runOnIdle { menu.update(categories, "{}") }
        place.performClick()
        compose.runOnIdle {
            menu.clear()
            menu.update(categories, "{}")
            current.complete(200, current.receipt(90))
        }
        compose.onNodeWithText("Unpaid · Pay at Counter").assertDoesNotExist()
        compose.onNodeWithText("View cart").performClick()
        compose.onNodeWithText("Your cart is empty").assertIsDisplayed()
    }

    private class TestStorage : CounterStorage {
        var saved: String? = null
        var locked = false
        override fun save(body: String): Boolean {
            if (locked) return false
            saved = body
            return true
        }
        override fun discard(body: String): Boolean {
            if (locked || saved != body) return false
            saved = null
            return true
        }
    }

    @Test fun invalidSavedCounterOrderCannotEnableCheckout() {
        val menu = DeviceCatalog()
        val storage = TestStorage()
        val body = """{"companyId":"company-demo","branchId":"branch-test","orderId":"afe321dc-b940-4523-a49c-403b734241ad","paymentMethod":"COUNTER","customerName":"Demo","expectedTotal":90,"items":[{"itemId":"tea","categoryId":"Drinks","size":"","quantity":1,"expectedUnitPrice":90}]}"""
        for (invalid in listOf("{}", body.replace("branch-test", "branch-other"), body.replace("COUNTER", "QR"),
            body.replace("afe321dc", "bad"), body.replace(":90,", ":-1,"), body.replace("quantity\":1", "quantity\":0"),
            body.replace("Demo", ""), body.replace("\"items\"", "\"orderSource\":\"ios\",\"items\""))) {
            assertTrue(!menu.enableCounter(storage, invalid) { error("Never replay corrupted requests") })
        }
    }

    @Test fun lockedStorageNeverSendsOrRepeatsAnAcceptedOrder() {
        val menu = DeviceCatalog()
        val storage = TestStorage().apply { locked = true }
        val attempts = mutableListOf<CounterRequest>()
        menu.update("""{"Drinks":{"tea":{"name":"Jasmine tea","price":90}}}""", "{}")
        menu.enableCounter(storage) { attempts.add(it) }
        reviewTea(menu)
        val place = compose.onNodeWithText("Place test order")
        place.performClick()
        compose.onNodeWithText("Order not sent", substring = true).assertIsDisplayed()
        assertTrue(attempts.isEmpty())
        storage.locked = false
        place.performClick()
        compose.runOnIdle {
            storage.locked = true
            attempts.single().run { complete(200, receipt(90)) }
        }
        compose.onNodeWithText("Retry same order").assertDoesNotExist()
        storage.locked = false
        compose.onNodeWithText("Retry storage").performClick()
        compose.onNodeWithText("Unpaid · Pay at Counter").assertIsDisplayed()
        org.junit.Assert.assertEquals(1, attempts.size)
        org.junit.Assert.assertNull(storage.saved)
    }

    @Test fun interruptedCounterOrderRequiresExplicitRetryAfterRestart() {
        val menu = DeviceCatalog()
        val storage = TestStorage()
        val attempts = mutableListOf<CounterRequest>()
        menu.update("""{"Drinks":{"tea":{"name":"Jasmine tea","price":90}}}""", "{}")
        menu.enableCounter(storage) {
            org.junit.Assert.assertEquals(it.body, storage.saved)
            attempts.add(it)
        }
        reviewTea(menu)
        compose.onNodeWithText("Place test order").performClick()
        val original = attempts.single()
        compose.runOnIdle {
            menu.clear()
            menu.enableCounter(storage, storage.saved) { attempts.add(it) }
        }
        compose.onNodeWithText("Total: ₱90.00").assertIsDisplayed()
        compose.onNodeWithText("Alex", substring = true).assertDoesNotExist()
        org.junit.Assert.assertEquals(1, attempts.size)
        // A late response from the previous session must not erase the recovered request.
        compose.runOnIdle { original.complete(200, original.receipt(90)) }
        org.junit.Assert.assertEquals(original.body, storage.saved)
        val retry = compose.onNodeWithText("Retry same order")
        retry.performClick()
        compose.runOnIdle { attempts.last().complete(403, "") }
        org.junit.Assert.assertEquals(original.body, storage.saved)
        retry.performClick()
        org.junit.Assert.assertEquals(original.body, attempts.last().body)
        compose.runOnIdle { attempts.last().complete(200, original.receipt(90)) }
        compose.onNodeWithText("Unpaid · Pay at Counter").assertIsDisplayed()
        org.junit.Assert.assertNull(storage.saved)
    }

    @Test fun uncertainCounterOrderRetriesTheSameBodyAfterStockAndMenuChange() {
        val menu = DeviceCatalog()
        val categories = """{"Drinks":{"tea":{"name":"Jasmine tea","price":90}}}"""
        menu.update(categories, "{}")
        val attempts = mutableListOf<CounterRequest>()
        menu.enableCounter { attempts.add(it) }
        reviewTea(menu)
        compose.onNodeWithText("Place test order").performClick()
        compose.onNodeWithText("Edit cart").assertDoesNotExist()
        val first = attempts.single()
        compose.runOnIdle {
            menu.update(categories.replace("90", "95"), """{"Drinks":{"tea":{"sizes":{"Medium":0}}}}""")
            first.complete(503, "")
        }
        compose.onNodeWithText("Retry same order").performClick()
        val second = attempts.last()
        org.junit.Assert.assertEquals(first.body, second.body)
        val receipt = second.receipt(90)
        compose.runOnIdle { second.complete(200, receipt.replace("PAY_AT_COUNTER", "PAID")) }
        compose.onNodeWithText("Unpaid · Pay at Counter").assertDoesNotExist()
        compose.onNodeWithText("Retry same order").performClick()
        compose.runOnIdle { attempts.last().complete(200, receipt) }
        compose.onNodeWithText("Unpaid · Pay at Counter").assertIsDisplayed()
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("Jasmine tea").assertIsNotEnabled()
    }

    @Test fun enrolledDeviceShowsOnlyAnUnpaidCounterReceiptAndResetsTheCart() = checkReceipt(reduced = false)
    @Test fun reducedMotionShowsTheFinalReceiptImmediately() = checkReceipt(reduced = true)

    private fun checkReceipt(reduced: Boolean) {
        val menu = DeviceCatalog()
        menu.update("""{"Drinks":{"tea":{"name":"Jasmine tea","price":90,"sizes":{"Large":15}}}}""", "{}")
        menu.enableCounter { it.complete(200, it.receipt(105)) }
        reviewTea(menu, reduced)
        compose.onNodeWithText("Order for Alex").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Place test order").performSemanticsAction(SemanticsActions.OnClick)
        compose.mainClock.advanceTimeBy(48)
        val status = compose.onNodeWithText("Unpaid · Pay at Counter").assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.onNodeWithText("Total: ₱105.00").assertIsDisplayed()
        compose.onNodeWithText("Done").assertIsEnabled()
        fun textPixels() = status.captureToImage().toPixelMap().let { image ->
            (0 until image.height).minOf { y -> (0 until image.width).minOf { x -> image[x, y].red } }
        }
        val early = textPixels()
        compose.mainClock.advanceTimeBy(240)
        assertTrue("Unexpected receipt fade", (early == textPixels()) == reduced)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("View cart").performClick()
        compose.onNodeWithText("Your cart is empty").assertIsDisplayed()
    }

    @Test fun emptyCartIsAvailableButLessEmphasizedThanAReadyCart() {
        compose.setContent { MenuPreview() }
        fun fill(label: String) = compose.onNodeWithText(label).captureToImage().toPixelMap().let {
            it[it.width / 2, 5]
        }
        val empty = fill("View cart")
        compose.onNodeWithText("Cinnamon bun").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Add to cart").performSemanticsAction(SemanticsActions.OnClick)
        val ready = fill("View cart · 1 item")
        assertTrue("Empty cart should be lighter than the primary action", empty.luminance() > ready.luminance())
    }

    @Test fun cartFeedbackIncludesTheCurrentCountAndAmountInOnePoliteAction() {
        compose.setContent { MenuPreview() }
        compose.onNodeWithText("Iced latte").performClick()
        compose.onNodeWithText("Large").performClick()
        compose.onNodeWithText("Add to cart").performClick()
        val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        compose.onNodeWithText("View cart · 1 item").assert(polite).assert(hasText("₱145.00"))
        compose.onNodeWithText("Cinnamon bun").performClick()
        compose.onNodeWithText("Add to cart").performClick()
        compose.onNodeWithText("View cart · 2 items").assert(polite).assert(hasText("₱220.00")).performClick()
        compose.onNodeWithText("Total: ₱220.00").assertIsDisplayed()
    }

    @Test fun changingCategoriesKeepsVisibleTapTargetsStill() {
        compose.setContent { Box(Modifier.width(390.dp)) { MenuPreview() } }
        val tabs = listOf("Best Sellers", "Drinks", "Bakery").map { compose.onNodeWithText(it) }
        val initial = tabs.map { it.getUnclippedBoundsInRoot() }
        tabs[1].performClick().assertIsSelected()
        val selected = tabs.map { it.getUnclippedBoundsInRoot() }
        assertTrue("Tab bounds moved: $initial → $selected", initial == selected)
    }

    @Test fun phoneCatalogShowsTwoCardsPerRowAndPreservesCategoryAfterOpeningAnItem() {
        compose.setContent { Box(Modifier.width(390.dp)) { MenuPreview() } }
        compose.onNodeWithText("Best Sellers").assertIsSelected()
        compose.onNodeWithText("Drinks").performClick().assertIsSelected()
        compose.onNodeWithText("Best Sellers").assertIsNotSelected()
        val latte = compose.onNodeWithText("Iced latte").getUnclippedBoundsInRoot()
        val tea = compose.onNodeWithText("Lemon iced tea").getUnclippedBoundsInRoot()
        assertTrue("Cards should share a row: $latte, $tea", latte.top == tea.top && latte.right < tea.left)
        assertTrue("Both cards should be tappable to the bottom of the row", latte.bottom == tea.bottom)
        compose.onNodeWithText("Cold brew").assertIsNotEnabled()
        compose.onNodeWithText("Sold out").assertIsDisplayed()
        compose.onNodeWithText("Lemon iced tea").performClick()
        compose.onNodeWithText("Add to cart").performClick()
        compose.onNodeWithText("Drinks").assertIsSelected()
        compose.onNodeWithText("Bakery").performClick().assertIsSelected()
        compose.onNodeWithText("Cheese roll").performClick()
        compose.onNodeWithText("Add to cart").performClick()
        compose.onNodeWithText("View cart · 2 items").performClick()
        compose.onNodeWithText("Total: ₱140.00").assertIsDisplayed()
    }

    @Test fun narrowMenuKeepsProductAndPriceReadableAtDoubleTextSize() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 2f)) {
                Box(Modifier.width(320.dp)) { MenuPreview() }
            }
        }
        val name = compose.onNodeWithText("Iced latte", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val price = compose.onNodeWithText("From ₱120.00", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("Give the name its own line instead of squeezing it: $name, $price", name.bottom <= price.top)
        compose.onNodeWithText("Iced latte").performScrollTo().performClick()
        compose.onNodeWithText("Large").performScrollTo().performClick()
        compose.onNodeWithText("Add to cart").performScrollTo().performClick()
        compose.onNodeWithText("View cart · 1 item").assertIsDisplayed()
    }

    @Test fun addingItemsBrieflyTintsTheCartWithoutDelayingTotals() = checkCartFeedback(reduced = false)

    @Test fun reducedMotionShowsTheFinalCartOnTheFirstFrame() = checkCartFeedback(reduced = true)

    private fun checkCartFeedback(reduced: Boolean) {
        compose.setContent {
            CompositionLocalProvider(LocalOrderingReducedMotion provides reduced) { MenuPreview() }
        }
        for (count in 1..2) {
            compose.onNodeWithText("Iced latte").performClick()
            compose.onNodeWithText("Add to cart").assertIsEnabled()
            compose.mainClock.autoAdvance = false
            compose.onNodeWithText("Add to cart").performSemanticsAction(SemanticsActions.OnClick)
            compose.mainClock.advanceTimeBy(48)
            val button = compose.onNodeWithText("View cart · $count " + if (count == 1) "item" else "items")
            button.assertIsEnabled().assert(hasText("₱${120 * count}.00"))
            fun background() = button.captureToImage().toPixelMap().let { it[it.width / 2, 5] }
            val updating = background()
            val bounds = button.getUnclippedBoundsInRoot()
            compose.mainClock.advanceTimeBy(240)
            assertTrue("Unexpected cart tint for $count items", (updating == background()) == reduced)
            assertTrue(bounds == button.getUnclippedBoundsInRoot())
            compose.mainClock.autoAdvance = true
        }
    }

    @Test fun reducedMotionTransfersTheSizeHighlightOnTheFirstFrame() {
        compose.setContent {
            CompositionLocalProvider(LocalOrderingReducedMotion provides true) { MenuPreview() }
        }
        compose.onNodeWithText("Iced latte").performSemanticsAction(SemanticsActions.OnClick)
        // Sample the top padding, clear of text and the radio button.
        fun background(size: String) = compose.onNodeWithText(size).captureToImage().toPixelMap().let {
            it[it.width / 2, 3]
        }
        val selected = background("Medium")
        val plain = background("Large")
        assertTrue("Chosen size should stand out across the row", selected != plain)
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Large").performSemanticsAction(SemanticsActions.OnClick)
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("Large").assertIsSelected().assert(hasText("₱145.00"))
        assertTrue(background("Large") == selected && background("Medium") == plain)
    }

    @Test fun sizeOptionsExposeStockAndKeepQuantityWhenReselectingTheSameSize() {
        compose.setContent { MenuPreview() }
        compose.onNodeWithText("Iced latte").performClick()
        compose.onNodeWithText("Small — Sold out").assertIsNotEnabled()
        compose.onNodeWithText("Medium").assertIsSelected()
        compose.onNodeWithText("Large").performClick().assertIsSelected()
        compose.onNodeWithText("Medium").assertIsNotSelected()
        compose.onNodeWithContentDescription("Increase quantity of Iced latte (Large)").performClick()
        compose.onNodeWithText("Large").performClick()
        compose.onNodeWithText("₱290.00 total").assertIsDisplayed()
        compose.onNodeWithText("Add to cart").performClick()
        compose.onNodeWithText("View cart · 2 items").performClick()
        compose.onNodeWithText("Total: ₱290.00").assertIsDisplayed()
    }

    @Test fun onlyTheEditedLineChangesTintWhenAdjustingTheCart() {
        compose.setContent { MenuPreview() }
        for (item in listOf("Iced latte", "Cinnamon bun")) {
            compose.onNodeWithText(item).performClick()
            compose.onNodeWithText("Add to cart").performClick()
        }
        compose.onNodeWithText("View cart · 2 items").performClick()
        val increase = compose.onNodeWithContentDescription("Increase quantity of Iced latte (Medium)")
        fun background(text: String) = compose.onNodeWithText(text).captureToImage().toPixelMap()[0, 0]
        val bun = background("1 × ₱75.00 each")
        compose.mainClock.autoAdvance = false
        increase.performSemanticsAction(SemanticsActions.OnClick)
        compose.mainClock.advanceTimeBy(48)
        val edited = background("2 × ₱120.00 each")
        compose.onNodeWithText("Total: ₱315.00").assertIsDisplayed()
        assertTrue(bun == background("1 × ₱75.00 each"))
        compose.mainClock.advanceTimeBy(240)
        assertTrue("The edited row should settle", edited != background("2 × ₱120.00 each"))
        compose.mainClock.autoAdvance = true
    }

    @Test fun increasingQuantityShowsTheSubtotalWithoutMovingTheControls() {
        compose.setContent { Box(Modifier.width(390.dp)) { MenuPreview() } }
        compose.onNodeWithText("Iced latte").performClick()
        val increase = compose.onNodeWithContentDescription("Increase quantity of Iced latte (Medium)")
        val add = compose.onNodeWithText("Add to cart")
        val before = listOf(increase, add).map { it.getUnclippedBoundsInRoot() }
        increase.performClick()
        compose.onNodeWithText("₱240.00 total").assertIsDisplayed()
        val after = listOf(increase, add).map { it.getUnclippedBoundsInRoot() }
        assertTrue("Quantity controls moved: $before → $after", before == after)
    }

    @Test fun productQuantityResetsOnSizeChangeAndCountsOnlyRemainingStock() {
        compose.setContent { MenuPreview() }
        compose.onNodeWithText("Iced latte").performClick()
        compose.onNodeWithContentDescription("Decrease quantity of Iced latte (Medium)").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Increase quantity of Iced latte (Medium)").performClick()
        compose.onNodeWithText("₱240.00 total").assertIsDisplayed()
        compose.onNodeWithText("Large").performClick()
        compose.onNodeWithContentDescription("Decrease quantity of Iced latte (Large)").assertIsNotEnabled()
        compose.onNodeWithText("Add to cart").performClick()
        compose.onNodeWithText("Drinks").performClick()
        compose.onNodeWithText("Iced latte").performClick()
        compose.onNodeWithText("Large").performClick()
        compose.onNodeWithContentDescription("Increase quantity of Iced latte (Large), maximum reached, only 2 in stock")
            .assertIsNotEnabled()
        compose.onNodeWithText("1 in cart · 1 more available").assertIsDisplayed()
        compose.onNodeWithText("Medium").performClick()
        compose.onNodeWithContentDescription("Increase quantity of Iced latte (Medium)").performClick()
        compose.onNodeWithText("Add to cart").performClick()
        compose.onNodeWithText("View cart · 3 items").performClick()
        compose.onNodeWithText("Total: ₱385.00").assertIsDisplayed()
    }

    @Test fun reachingTheLargeStockLimitLeavesMediumAvailable() {
        compose.setContent { MenuPreview() }
        repeat(2) {
            compose.onNodeWithText("Iced latte").performClick()
            compose.onNodeWithText("Large").performClick()
            compose.onNodeWithText("Add to cart").performClick()
        }
        compose.onNodeWithText("Iced latte").performClick()
        compose.onNodeWithText("Large").performClick()
        compose.onNodeWithText("Add to cart").assertIsNotEnabled()
        compose.onNodeWithText("Medium").performClick()
        compose.onNodeWithText("Add to cart").assertIsEnabled().performClick()
        compose.onNodeWithText("View cart · 3 items").performClick()
        compose.onNodeWithText("Total: ₱410.00").assertIsDisplayed()
    }

    @Test fun cartEditsRespectStockAndClearTheNameWhenTheLastItemIsRemoved() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 2f)) {
                Box(Modifier.width(320.dp)) { MenuPreview() }
            }
        }
        fun openCart() {
            compose.onNodeWithText("Iced latte").performScrollTo().performClick()
            compose.onNodeWithText("Large").performScrollTo().performClick()
            compose.onNodeWithText("Add to cart").performScrollTo().performClick()
            compose.onNodeWithText("View cart · 1 item").performClick()
        }
        openCart()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextReplacement("Alex")
        compose.onNodeWithContentDescription("Increase quantity of Iced latte (Large)")
            .performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Increase quantity of Iced latte (Large), maximum reached, only 2 in stock")
            .assertIsNotEnabled()
        val limit = compose.onNodeWithText("Only 2 in stock")
        limit.performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Decrease quantity of Iced latte (Large)").performScrollTo().performClick()
        limit.assertDoesNotExist()
        compose.onNodeWithContentDescription("Increase quantity of Iced latte (Large)").performScrollTo().performClick()
        compose.onNodeWithText("Review order").performScrollTo().performClick()
        compose.onNodeWithText("2 × ₱145.00 each").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Total: ₱290.00").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Edit cart").performClick()
        repeat(2) {
            compose.onNodeWithContentDescription("Decrease quantity of Iced latte (Large)")
                .performScrollTo().performClick()
        }
        compose.onNodeWithText("Your cart is empty").assertIsDisplayed()
        compose.onNodeWithText("Back to menu").performClick()
        openCart()
        compose.onNodeWithText("Review order").performScrollTo().assertIsNotEnabled()
    }

    @Test fun removingOneSizeKeepsTheOtherSizeAndItsPriceAtDoubleTextSize() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 2f)) {
                Box(Modifier.width(320.dp)) { MenuPreview() }
            }
        }
        for (size in listOf("Medium", "Large")) {
            compose.onNodeWithText("Iced latte").performScrollTo().performClick()
            compose.onNodeWithText(size).performScrollTo().performClick()
            compose.onNodeWithText("Add to cart").performScrollTo().performClick()
        }
        compose.onNodeWithText("View cart · 2 items").performClick()
        compose.onNodeWithText("Total: ₱265.00").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Remove Iced latte · Large")
            .performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("Iced latte · Large").assertDoesNotExist()
        compose.onNodeWithContentDescription("Remove Iced latte · Medium").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Total: ₱120.00").performScrollTo().assertIsDisplayed()
    }

    @Test fun untrackedProductShowsTheOrderLimitRatherThanAStockCount() {
        compose.setContent { MenuPreview() }
        compose.onNodeWithText("Cinnamon bun").performClick()
        compose.onNodeWithText("Add to cart").performClick()
        compose.onNodeWithText("View cart · 1 item").performClick()
        val increase = compose.onNodeWithContentDescription("Increase quantity of Cinnamon bun")
        repeat(98) { increase.performClick() }
        compose.onNodeWithContentDescription("Increase quantity of Cinnamon bun, maximum reached, 99 per order")
            .assertIsNotEnabled()
        val limit = compose.onNodeWithText("Limit: 99 per order")
        limit.assertIsDisplayed()
        compose.onNodeWithContentDescription("Decrease quantity of Cinnamon bun").performClick()
        limit.assertDoesNotExist()
        increase.assertIsEnabled()
    }

    @Test fun reviewValidatesTheNameAndKeepsTheSizePriceWhenEditing() {
        compose.setContent { MenuPreview() }
        compose.onNodeWithText("Iced latte").performClick()
        compose.onNodeWithText("Large").performClick()
        compose.onNodeWithText("Add to cart").performClick()
        compose.onNodeWithText("View cart · 1 item").performClick()
        compose.onNodeWithText("Review order").assertIsNotEnabled()
        val name = compose.onNode(hasSetTextAction())
        name.performTextReplacement("A".repeat(81))
        compose.onNodeWithText("Customer name must be 80 characters or fewer").assertIsDisplayed()
        compose.onNodeWithText("Review order").assertIsNotEnabled()
        name.performTextReplacement("  Alex  ")
        compose.onNodeWithText("Review order").performClick()
        compose.onNodeWithText("Order for Alex").assertIsDisplayed()
        compose.onNodeWithText("Iced latte · Large").assertIsDisplayed()
        compose.onNodeWithText("Total: ₱145.00").assertIsDisplayed()
        compose.onNodeWithText("Edit cart").performClick()
        compose.onNodeWithText("Review order").assertIsEnabled()
        compose.onNodeWithText("Remove").performClick()
        compose.onNodeWithText("Your cart is empty").assertIsDisplayed()
    }

    @Test fun finishClearsTheCartAndNameAtDoubleTextSize() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 2f)) {
                Box(Modifier.width(320.dp)) { MenuPreview() }
            }
        }
        fun openCart() {
            compose.onNodeWithText("Iced latte").performScrollTo().performClick()
            compose.onNodeWithText("Add to cart").performScrollTo().performClick()
            compose.onNodeWithText("View cart · 1 item").performClick()
        }
        openCart()
        val required = compose.onNodeWithText("Required")
        required.performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Review order").performScrollTo().assertIsNotEnabled()
        val name = compose.onNode(hasSetTextAction())
        name.performScrollTo().performTextReplacement("   ")
        compose.onNodeWithText("Customer name is required").performScrollTo().assertIsDisplayed()
        name.performScrollTo().performTextReplacement("Alex")
        required.assertDoesNotExist()
        compose.onNodeWithText("Customer name is required").assertDoesNotExist()
        compose.onNodeWithText("Review order").performScrollTo().performClick()
        compose.onNodeWithText("1 × ₱120.00 each").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Finish preview").performScrollTo().performClick()
        compose.onNodeWithText("View cart").assertIsDisplayed()
        openCart()
        compose.onNodeWithText("Review order").performScrollTo().assertIsNotEnabled()
    }

    @Test fun browseChooseSizeAndReviewCart() {
        compose.setContent { MenuPreview() }
        compose.onNodeWithText("Drinks").performClick()
        compose.onNodeWithText("Iced latte").performClick()
        compose.onNodeWithText("Large").performClick()
        compose.onNodeWithText("Add to cart").performClick()
        compose.onNodeWithText("View cart · 1 item").performClick()
        compose.onNodeWithText("Iced latte · Large").assertIsDisplayed()
        compose.onNodeWithText("Total: ₱145.00").assertIsDisplayed()
        compose.onNodeWithText("Remove").performClick()
        compose.onNodeWithText("Your cart is empty").assertIsDisplayed()
        compose.onNodeWithText("Back to menu").performClick()
        compose.onNodeWithText("Drinks").performClick()
        compose.onNodeWithText("Cold brew").assertIsNotEnabled()
    }
}
