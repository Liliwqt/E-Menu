package com.touch.ordering.ui

import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class PortalConsentTest {
    private val url = "https://touch-menu-web.online/home/main-branch"
    private var now = 1L
    private var count = 0
    private val consent = PortalConsent(DesktopPortalPolicy.production, { now }, { "request-" + ++count })

    @Test fun trustedProjectWebPageStillCannotApproveMenu() {
        assertNull(consent.propose(url, "company-demo", "branch-test"))
        consent.recordLocalWebGesture(url)
        val request = checkNotNull(consent.propose(url, "company-demo", "branch-test"))
        assertNull(consent.verifiedApproval(request.id, url))
        assertNull(consent.nativeApproved(request.id, url))
        assertNotNull(consent.verifiedRequest(request.id, url))
        assertNull(consent.verifiedApproval(request.id, url))
        assertNotNull(consent.nativeApproved(request.id, url))
        assertEquals(DeviceBranch("company-demo", "branch-test"),
            consent.verifiedApproval(request.id, url)?.branch)
        assertNull(consent.verifiedApproval(request.id, url))
    }

    @Test fun malformedWorkerMessagesAreNotUsable() {
        assertNull(readPortalMessage("not JSON"))
        assertNull(readPortalMessage("[]"))
        assertNull(readPortalMessage("x".repeat(2049)))
        assertEquals("visible", readPortalMessage("""{"action":"visible"}""")?.readText("action"))
    }

    @Test fun cancellationChangedPageAndExpiredConsentDoNotCarryOver() {
        consent.recordLocalWebGesture(url)
        val first = checkNotNull(consent.propose(url, "company-demo", "branch-test"))
        assertNotNull(consent.verifiedRequest(first.id, url))
        consent.invalidate()
        assertNull(consent.nativeApproved(first.id, url))
        assertNull(consent.propose(url, "company-demo", "branch-test"))
        consent.recordLocalWebGesture(url)
        val second = checkNotNull(consent.propose(url, "company-demo", "branch-test"))
        assertNull(consent.verifiedRequest(second.id, url + "?another-page"))
        assertNotNull(consent.verifiedRequest(second.id, url))
        now += TimeUnit.SECONDS.toNanos(31)
        assertNull(consent.nativeApproved(second.id, url))
    }
}
