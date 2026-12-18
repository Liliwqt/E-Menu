package com.touch.ordering.ui

import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal class DeviceDenied : Exception("Device access denied")

internal data class BranchMenu(val categories: String, val inventory: String)

internal data class DeviceBranch(val companyId: String, val branchId: String) {
    internal fun valid() = companyId.matches(Regex("company-[a-z0-9-]{1,112}")) &&
        branchId.matches(Regex("branch-[a-z0-9-]{1,113}"))
}

internal data class DeviceToken(
    val uid: String,
    val idToken: String,
    val refreshToken: String,
    val expiresAtMillis: Long
) {
    override fun toString() = "DeviceToken(redacted)"
}

/** Only loopback ports may be substituted; no caller-supplied hosts or URLs. */
internal class DesktopEmulators(
    val authPort: Int = 9099,
    val databasePort: Int = 9000,
    val orderPort: Int = 8765,
    val namespace: String = "demo-menu-kiosk-default-rtdb"
) {
    init {
        require(listOf(authPort, databasePort, orderPort).all { it in 1..65535 })
        require(namespace.matches(Regex("demo-[a-z0-9-]{1,60}")))
    }
}

/** Blocking transport. Call only from a background thread. */
internal class DesktopApi(apiKey: String, private val emulators: DesktopEmulators? = null) {
    private val key = encoded(apiKey.also { require(it.isNotBlank()) })
    private val client = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NEVER)
        .proxy(HttpClient.Builder.NO_PROXY)
        .connectTimeout(Duration.ofSeconds(8))
        .build()

    fun signIn(): DeviceToken = authenticate(
        "identitytoolkit.googleapis.com/v1/accounts:signUp", "application/json", """{"returnSecureToken":true}"""
    )

    fun refresh(refreshToken: String): DeviceToken = authenticate(
        "securetoken.googleapis.com/v1/token", "application/x-www-form-urlencoded",
        "grant_type=refresh_token&refresh_token=${encoded(refreshToken)}"
    )

    fun order(token: DeviceToken, body: String): Pair<Int, String> {
        require(token.idToken.isNotEmpty() && token.idToken.all { it in '!'..'~' }) { "Invalid credential" }
        val host = emulators?.let { "http://127.0.0.1:${it.orderPort}" }
            ?: "https://e-menu-web-production.up.railway.app"
        val response = send(HttpRequest.newBuilder(URI.create("$host/api/orders"))
            // Avoid h2c upgrade attempts on the HTTP/1.1 checkout service.
            .version(HttpClient.Version.HTTP_1_1)
            .header("Authorization", "Bearer ${token.idToken}")
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body)))
        val status = response.statusCode()
        if (status !in 200..599 || status in 300..399) unavailable()
        // Only a receipt needs decoding. CounterCheckout decides recovery based on the exact status.
        return status to if (status == 200) response.body() else ""
    }

    fun enrollment(token: DeviceToken): DeviceBranch? {
        require(token.uid.matches(Regex("[a-zA-Z0-9_-]{1,128}")))
        val response = send(database(token, "kioskEnrollments/${token.uid}"))
        val row = databaseRow(response) ?: return null
        if (row["isActive"] != JsonPrimitive(true)) return null
        val company = (row["companyId"] as? JsonPrimitive)?.content ?: return null
        val branch = (row["branchId"] as? JsonPrimitive)?.content ?: return null
        return DeviceBranch(company, branch).takeIf { it.valid() }
    }

    private class Read(val json: String, val tag: String?)
    private class Snapshot(val uid: String, val branch: DeviceBranch, val categories: Read, val inventory: Read)
    private var previous: Snapshot? = null

    @Synchronized fun snapshot(token: DeviceToken, branch: DeviceBranch): BranchMenu {
        require(branch.valid())
        val cached = previous?.takeIf { it.uid == token.uid && it.branch == branch }
        previous = null // A denied or failed read must never fall back to stale stock or prices.
        val root = "${branch.companyId}/branches/${branch.branchId}"
        val categories = read(token, "$root/categories", cached?.categories)
        val inventory = read(token, "$root/inventory", cached?.inventory)
        previous = Snapshot(token.uid, branch, categories, inventory)
        return BranchMenu(categories.json, inventory.json)
    }

    private fun read(token: DeviceToken, path: String, cached: Read?): Read {
        val request = database(token, path).header("X-Firebase-ETag", "true")
        cached?.tag?.let { request.header("If-None-Match", it) }
        val response = send(request)
        if (response.statusCode() == 304 && cached?.tag != null) return cached
        val data = databaseRow(response)?.toString() ?: "{}"
        return Read(data, response.headers().firstValue("ETag").orElse(null))
    }

    private fun database(token: DeviceToken, path: String): HttpRequest.Builder {
        val root = emulators?.let { "http://127.0.0.1:${it.databasePort}" }
            ?: "https://device-streaming-ded679cd-default-rtdb.asia-southeast1.firebasedatabase.app"
        val ns = emulators?.let { "ns=${it.namespace}&" }.orEmpty()
        return HttpRequest.newBuilder(URI.create("$root/$path.json?${ns}auth=${encoded(token.idToken)}"))
    }

    private fun databaseRow(response: HttpResponse<String>): JsonObject? {
        when (response.statusCode()) {
            200 -> Unit
            401, 403 -> throw DeviceDenied()
            else -> unavailable()
        }
        return when (val row = json(response.body())) {
            kotlinx.serialization.json.JsonNull -> null
            is JsonObject -> row
            else -> unavailable()
        }
    }

    private fun authenticate(path: String, type: String, body: String): DeviceToken {
        val base = emulators?.let { "http://127.0.0.1:${it.authPort}/" } ?: "https://"
        val started = System.currentTimeMillis()
        val response = send(HttpRequest.newBuilder(URI.create("$base$path?key=$key"))
            .header("Content-Type", type).POST(HttpRequest.BodyPublishers.ofString(body)))
        when (response.statusCode()) {
            200 -> Unit
            401, 403 -> throw DeviceDenied()
            400 -> {
                val error = (json(response.body()) as? JsonObject)?.get("error") as? JsonObject
                val code = (error?.get("message") as? JsonPrimitive)?.content?.substringBefore(" :")
                if (code in setOf("INVALID_REFRESH_TOKEN", "TOKEN_EXPIRED", "USER_DISABLED", "USER_NOT_FOUND", "INVALID_GRANT")) {
                    throw DeviceDenied()
                }
                unavailable()
            }
            else -> unavailable()
        }
        val row = json(response.body()) as? JsonObject ?: unavailable()
        val seconds = row.text("expiresIn", "expires_in").toLongOrNull()?.takeIf { it in 1..86400 } ?: unavailable()
        return DeviceToken(row.text("localId", "user_id"), row.text("idToken", "id_token"),
            row.text("refreshToken", "refresh_token"), started + seconds * 1000)
    }

    private fun JsonObject.text(key: String, alternative: String): String =
        ((this[key] ?: this[alternative]) as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotBlank() }
            ?.content ?: unavailable()

    private fun send(request: HttpRequest.Builder): HttpResponse<String> {
        val http = request.timeout(Duration.ofSeconds(20)).build()
        val pending = client.sendAsync(http, HttpResponse.BodyHandlers.ofString(Charsets.UTF_8))
        // JDK 17's request timeout alone does not bound a stalled response body.
        return try {
            pending.get(20, TimeUnit.SECONDS)
        } catch (e: Exception) {
            pending.cancel(true)
            if (e is InterruptedException) Thread.currentThread().interrupt()
            unavailable() // Never expose a Firebase query, credential or upstream error text.
        }
    }

    private fun json(body: String) = try {
        Json.parseToJsonElement(body)
    } catch (_: IllegalArgumentException) {
        unavailable()
    }

    private fun encoded(value: String) = URLEncoder.encode(value, Charsets.UTF_8)
    private fun unavailable(): Nothing = throw IOException("Device service unavailable")
}
