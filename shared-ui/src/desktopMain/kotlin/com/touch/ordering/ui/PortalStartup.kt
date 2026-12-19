package com.touch.ordering.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject

internal sealed interface PortalStartup {
    data object Ready : PortalStartup
    data object Closed : PortalStartup
    data class Failed(val reason: String? = null) : PortalStartup
}

private fun startupEvent(event: JsonObject?, expected: String): PortalStartup = when (event?.readText("action")) {
    expected -> PortalStartup.Ready
    "closed" -> PortalStartup.Closed
    "unavailable" -> PortalStartup.Failed(event.readText("problem"))
    else -> PortalStartup.Failed()
}

/** The parent owns one deadline for both the shell window and a usable portal page. */
internal suspend fun awaitPortalStartup(
    read: suspend () -> JsonObject?,
    timeoutMillis: Long = 40_000,
): PortalStartup = withTimeoutOrNull(timeoutMillis) {
    when (val first = startupEvent(read(), "visible")) {
        PortalStartup.Ready -> startupEvent(read(), "ready")
        else -> first
    }
} ?: PortalStartup.Failed("startup-timeout")

internal enum class PortalBrowserState { Available, Opening, Opened }

/** One deliberate browser launch per app session; allow retry if the system opener fails. */
internal class PortalBrowserFallback {
    var state by mutableStateOf(PortalBrowserState.Available)
        private set

    suspend fun openOnce(open: suspend () -> Boolean): Boolean? {
        if (state != PortalBrowserState.Available) return null
        state = PortalBrowserState.Opening
        return try {
            open().also { state = if (it) PortalBrowserState.Opened else PortalBrowserState.Available }
        } finally {
            if (state == PortalBrowserState.Opening) state = PortalBrowserState.Available
        }
    }
}
