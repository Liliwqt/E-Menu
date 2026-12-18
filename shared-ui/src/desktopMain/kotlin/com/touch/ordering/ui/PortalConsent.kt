package com.touch.ordering.ui

import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit

/** Native-side state only. Neither this capability nor a consent result is a web API. */
internal class PortalConsent(
    private val policy: DesktopPortalPolicy,
    private val nanoTime: () -> Long = System::nanoTime,
    private val issueId: () -> String = {
        ByteArray(18).also(SecureRandom()::nextBytes)
            .let(Base64.getUrlEncoder().withoutPadding()::encodeToString)
    }
) {
    internal enum class Phase { VERIFY_REQUEST, NATIVE_PROMPT, VERIFY_APPROVAL }
    internal data class Request(
        val id: String,
        val branch: DeviceBranch,
        val location: String,
        val phase: Phase,
        val expiry: Long
    )

    private data class Gesture(val location: String, val at: Long)
    private var gesture: Gesture? = null
    var pending: Request? = null
        private set

    fun recordLocalWebGesture(location: String) {
        if (policy.isBridgeOrigin(location) && pending == null) gesture = Gesture(location, nanoTime())
    }

    fun propose(location: String, companyId: String, branchId: String): Request? {
        if (pending != null) return null
        val branch = policy.requestedBranch(location, companyId, branchId) ?: return null
        if (!consumeLocalWebGesture(location)) return null
        return Request(issueId(), branch, location, Phase.VERIFY_REQUEST, deadline()).also { pending = it }
    }

    fun consumeLocalWebGesture(location: String): Boolean {
        val received = gesture ?: return false
        gesture = null
        return received.location == location && policy.isBridgeOrigin(location) &&
            nanoTime() - received.at < VALID_NANOS
    }

    fun verifiedRequest(id: String, location: String): Request? =
        request(id, location, Phase.VERIFY_REQUEST)?.copy(phase = Phase.NATIVE_PROMPT, expiry = deadline())
            ?.also { pending = it }

    fun nativeApproved(id: String, location: String): Request? =
        request(id, location, Phase.NATIVE_PROMPT)?.copy(phase = Phase.VERIFY_APPROVAL, expiry = deadline())
            ?.also { pending = it }

    fun verifiedApproval(id: String, location: String): Request? =
        request(id, location, Phase.VERIFY_APPROVAL)?.also { invalidate() }

    fun invalidate(): Request? = pending.also { pending = null; gesture = null }

    fun isCurrent(location: String): Boolean = pending?.let {
        it.location == location && nanoTime() < it.expiry && policy.isBridgeOrigin(location)
    } ?: false

    private fun request(id: String, location: String, phase: Phase): Request? =
        pending?.takeIf { it.id == id && it.phase == phase && isCurrent(location) }

    private fun deadline(): Long = nanoTime() + VALID_NANOS

    companion object {
        private val VALID_NANOS = TimeUnit.SECONDS.toNanos(30)
    }
}
