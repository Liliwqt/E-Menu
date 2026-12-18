package com.touch.ordering.ui

import org.junit.Assert.*
import org.junit.Test

class DesktopPortalPolicyTest {
    private val panel = DesktopPortalPolicy.production

    @Test fun onlyThePortalAndExpectedAuthenticationHostsMayNavigate() {
        assertEquals("https://touch-menu-web.online/", panel.home.toString())
        assertTrue(panel.permitsNavigation("https://touch-menu-web.online/home/main-branch"))
        assertTrue(panel.permitsNavigation("https://device-streaming-ded679cd.firebaseapp.com/__/auth/handler"))
        assertTrue(panel.permitsNavigation("https://device-streaming-ded679cd.web.app/__/auth/handler"))
        for (uri in listOf(
            "http://touch-menu-web.online/", "https://touch-menu-web.online:444/",
            "https://touch-menu-web.online.evil.test/", "https://example.test@touch-menu-web.online/",
            "https://other-project.web.app", "https://accounts.google.com", "file:///etc/passwd",
            "https://identitytoolkit.googleapis.com/", "https://storage.googleapis.com/",
            "https://device-streaming-ded679cd.firebaseapp.com/",
            "https://device-streaming-ded679cd.web.app/home/main-branch",
            "javascript:alert(1)", "data:text/html,test", "http://127.0.0.1:5192/"
        )) assertFalse(uri, panel.permitsNavigation(uri))
    }

    @Test fun menuRequestsAreOnlyForTheTrustedWorkspaceWithWellFormedIds() {
        val legitimate = panel.origin + "/home/main-branch"
        assertEquals(DeviceBranch("company-demo", "branch-test"),
            panel.requestedBranch(legitimate, "company-demo", "branch-test"))
        assertNull(panel.requestedBranch(legitimate, "", "branch-test"))
        assertNull(panel.requestedBranch(legitimate, "company-demo", "branch-test/../orders"))
        for (uri in listOf(panel.origin + "/", panel.origin + "/setup", panel.origin + "/home/%2Fmain",
            "https://device-streaming-ded679cd.web.app/home/main-branch", "https://example.test/home/main-branch")) {
            assertNull(uri, panel.requestedBranch(uri, "company-demo", "branch-test"))
        }
    }

    @Test fun fixtureCanAccessOnlyItsExactLoopbackEndpoint() {
        val fixture = DesktopPortalPolicy.loopback(5192)
        assertTrue(fixture.isBridgeOrigin("http://127.0.0.1:5192/home/main-branch"))
        assertFalse(fixture.permitsNavigation("http://localhost:5192/home/main-branch"))
        assertFalse(fixture.permitsNavigation("http://127.0.0.1:5193/"))
        assertFalse(fixture.permitsNavigation(panel.home.toString()))
    }
}
