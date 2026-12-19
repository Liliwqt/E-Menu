package com.touch.ordering.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PortalStartupTest {
    private fun event(action: String, problem: String? = null) = buildJsonObject {
        put("action", action)
        if (problem != null) put("problem", problem)
    }

    private fun sequence(vararg events: JsonObject): suspend () -> JsonObject? {
        val input = events.iterator()
        return { if (input.hasNext()) input.next() else null }
    }

    @Test fun visibleWindowWithoutPageUsesOneOverallStartupDeadline() = runTest {
        var windowShown = false
        val result = awaitPortalStartup(timeoutMillis = 50, read = {
            if (!windowShown) {
                windowShown = true
                delay(30)
                event("visible")
            } else {
                delay(26)
                event("ready")
            }
        })
        assertEquals(PortalStartup.Failed("startup-timeout"), result)
        assertEquals(50L, currentTime)
    }

    @Test fun silentWorkerAlsoTimesOut() = runTest {
        val result = awaitPortalStartup(timeoutMillis = 50, read = { delay(100); null })
        assertEquals(PortalStartup.Failed("startup-timeout"), result)
    }

    @Test fun visibleThenTrustedPageCanContinue() = runTest {
        assertEquals(PortalStartup.Ready, awaitPortalStartup(sequence(event("visible"), event("ready"))))
    }

    @Test fun rendererFailureOrCloseIsNotReadiness() = runTest {
        assertEquals(
            PortalStartup.Failed("renderer"),
            awaitPortalStartup(sequence(event("visible"), event("unavailable", "renderer")))
        )
        assertEquals(PortalStartup.Closed, awaitPortalStartup(sequence(event("visible"), event("closed"))))
        assertEquals(PortalStartup.Failed(), awaitPortalStartup(sequence(event("visible"))))
    }

    @Test fun unsolicitedMenuRequestOrOutOfOrderPageCannotUnlockStartup() = runTest {
        assertEquals(PortalStartup.Failed(), awaitPortalStartup(sequence(event("visible"), event("request"))))
        assertEquals(PortalStartup.Failed(), awaitPortalStartup(sequence(event("ready"), event("visible"))))
    }

    @Test fun browserChoiceDoesNotReopenDuringOrAfterSuccessfulClick() = runTest {
        val fallback = PortalBrowserFallback()
        val completion = CompletableDeferred<Boolean>()
        var launches = 0
        val first = async(start = CoroutineStart.UNDISPATCHED) {
            fallback.openOnce { launches++; completion.await() }
        }
        assertEquals(PortalBrowserState.Opening, fallback.state)
        assertNull(fallback.openOnce { launches++; true })
        completion.complete(true)
        assertEquals(true, first.await())
        assertEquals(PortalBrowserState.Opened, fallback.state)
        assertNull(fallback.openOnce { launches++; true })
        assertEquals(1, launches)
    }

    @Test fun failedBrowserOpenCanBeRetriedDeliberately() = runTest {
        val fallback = PortalBrowserFallback()
        assertEquals(false, fallback.openOnce { false })
        assertEquals(PortalBrowserState.Available, fallback.state)
        assertEquals(true, fallback.openOnce { true })
    }
}
