package com.touch.ordering.ui

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import java.io.IOException

internal data class MenuAuthorization(val branch: DeviceBranch, val generation: Long)

/** One serialized worker per window. Commands never outlive the catalog that created them. */
internal class DesktopSession(private val api: DesktopApi, private val store: DeviceStore) {
    val menu = DeviceCatalog()
    var status by mutableStateOf("Connecting")
        private set
    var deviceId by mutableStateOf(store.uid)
        private set
    var menuAuthorization by mutableStateOf<MenuAuthorization?>(null)
        private set
    private var token: DeviceToken? = null
    private var branch: DeviceBranch? = null
    private var generation = 0L
    private sealed interface Command
    private class Attempt(val generation: Long, val request: CounterRequest) : Command
    private class Check(val expected: DeviceBranch?, val answer: CompletableDeferred<MenuAuthorization?>) : Command
    private val queue = Channel<Attempt>(Channel.UNLIMITED)
    private val checks = Channel<Check>(1)

    private fun pause(reason: String) {
        generation++
        branch = null
        menuAuthorization = null
        menu.clear()
        status = reason
    }

    private suspend fun credentials(): DeviceToken {
        token?.takeIf { it.expiresAtMillis > System.currentTimeMillis() + 120_000 }?.let { return it }
        val next = withContext(Dispatchers.IO) {
            (store.refreshToken?.let(api::refresh) ?: api.signIn()).also(store::remember)
        }
        token = next
        deviceId = next.uid
        return next
    }

    suspend fun sync() {
        try {
            val auth = credentials()
            val scope = withContext(Dispatchers.IO) { api.enrollment(auth) }
                ?: return pause("Register device")
            if (branch != null && branch != scope) pause("Connecting")
            val data = withContext(Dispatchers.IO) { api.snapshot(auth, scope) }
            menu.update(data.categories, data.inventory)
            if (branch == null) {
                val serial = generation
                if (!menu.enableOrdering(scope.companyId, scope.branchId, store, store.pending) {
                        queue.trySend(Attempt(serial, it))
                    }) return pause("Check previous order")
                branch = scope
            }
            menuAuthorization = MenuAuthorization(scope, generation)
            status = "Menu"
        } catch (_: DeviceDenied) {
            token = null
            pause("Check device access")
        } catch (_: IOException) {
            pause("Connection lost")
        }
    }

    /**
     * Recheck the server after the operator asks to enter. The browser cannot supply enrollment:
     * its selected workspace must match the device's own active enrollment. The session serializes
     * this with all token, catalog and checkout work.
     */
    suspend fun authorizeMenu(expected: DeviceBranch?): MenuAuthorization? {
        if (expected != null && !expected.valid()) return null
        val answer = CompletableDeferred<MenuAuthorization?>()
        if (!checks.trySend(Check(expected, answer)).isSuccess) return null
        return try {
            withTimeoutOrNull(30_000) { answer.await() }
        } finally {
            answer.cancel()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun sendNext(waitMillis: Long = 4_000) {
        // Select atomically so a poll timeout cannot consume and lose a submitted order.
        val command = select<Command?> {
            queue.onReceive { it }
            checks.onReceive { it }
            onTimeout(waitMillis) { null }
        } ?: return
        if (command is Check) {
            if (command.answer.isActive) {
                sync()
                command.answer.complete(menuAuthorization?.takeIf {
                    command.expected == null || command.expected == it.branch
                })
            }
            return
        }
        val attempt = command as Attempt
        if (attempt.generation != generation) return
        val request = attempt.request
        try {
            val auth = credentials()
            val current = withContext(Dispatchers.IO) { api.enrollment(auth) }
            if (current == null || current != branch) return pause("Check device access")
            val (code, response) = withContext(Dispatchers.IO) { api.order(auth, request.body) }
            request.complete(code, response)
            if (code == 401) token = null
        } catch (_: DeviceDenied) {
            token = null
            pause("Check device access")
        } catch (_: IOException) {
            request.complete(0, "")
        }
    }

    suspend fun run() {
        try {
            while (currentCoroutineContext().isActive) {
                sync()
                sendNext(if (status == "Connection lost") 10_000 else 4_000)
            }
        } finally {
            pause("Disconnected")
            queue.close()
            checks.close()
        }
    }
}
