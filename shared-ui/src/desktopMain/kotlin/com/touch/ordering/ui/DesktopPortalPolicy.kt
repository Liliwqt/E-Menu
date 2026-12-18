package com.touch.ordering.ui

import java.net.URI

/** The paired browser is not an authority for company, branch, tokens, or arbitrary URLs. */
internal class DesktopPortalPolicy private constructor(val home: URI, private val local: Boolean) {
    val origin = home.toString().removeSuffix("/")

    private fun checked(target: String): URI? = target.takeIf { it.length in 1..4096 }
        ?.let { runCatching { URI(it) }.getOrNull() }
        ?.takeIf { !it.isOpaque && it.host != null && it.rawUserInfo == null }

    private fun isPortal(uri: URI): Boolean = uri.scheme == home.scheme &&
        uri.host.equals(home.host, ignoreCase = true) &&
        if (local) uri.port == home.port else uri.port in listOf(-1, 443)

    fun permitsNavigation(target: String): Boolean {
        val uri = checked(target) ?: return false
        if (isPortal(uri)) return true
        return !local && uri.scheme == "https" && uri.port in listOf(-1, 443) &&
            uri.host.lowercase() in AUTH_HOSTS && uri.rawPath in AUTH_HELPERS
    }

    fun isBridgeOrigin(target: String): Boolean = checked(target)?.let(::isPortal) == true

    fun requestedBranch(target: String, companyId: String, branchId: String): DeviceBranch? {
        val uri = checked(target)?.takeIf(::isPortal) ?: return null
        if (!WORKSPACE_PATH.matches(uri.rawPath.orEmpty())) return null
        return DeviceBranch(companyId, branchId).takeIf { it.valid() }
    }

    companion object {
        val production = DesktopPortalPolicy(URI("https://touch-menu-web.online/"), false)

        /** Tests cannot supply origins, non-loopback destinations, or production endpoints. */
        fun loopback(port: Int): DesktopPortalPolicy {
            require(port in 1..65535)
            return DesktopPortalPolicy(URI("http://127.0.0.1:$port/"), true)
        }

        private val AUTH_HOSTS = setOf(
            "device-streaming-ded679cd.web.app", "device-streaming-ded679cd.firebaseapp.com"
        )
        // Top-level/iframe navigation is restricted; Firebase fetches and other subresources are separate.
        private val AUTH_HELPERS = setOf("/__/auth/handler", "/__/auth/iframe", "/__/auth/action")
        private val WORKSPACE_PATH = Regex(
            "/(home|analytics|inventory|orders|menu|reports|analytics-history|devices|team|subscription|manual-qr|payments)/[a-z0-9][a-z0-9-]{0,119}/?"
        )
    }
}
