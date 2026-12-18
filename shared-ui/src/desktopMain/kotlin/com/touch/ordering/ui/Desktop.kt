package com.touch.ordering.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import java.awt.Dimension
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.net.URI
import java.net.http.*
import java.nio.file.Path
import java.time.Duration
import java.util.Properties
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

private val windows = System.getProperty("os.name").startsWith("Windows")

internal fun newerRelease(installed: String, suffix: String, response: String): String? {
    val row = Json.parseToJsonElement(response).jsonObject
    if (row["draft"] != JsonPrimitive(false) || row["prerelease"] != JsonPrimitive(false)) return null
    val tag = row.getValue("tag_name").jsonPrimitive.content
    if (!tag.matches(Regex("v[0-9]{1,5}(\\.[0-9]{1,5}){2}"))) return null
    val version = tag.drop(1)
    val difference = installed.split('.').zip(version.split('.')).firstOrNull { (a,b) -> a.toInt() != b.toInt() }
        ?: return null
    if (difference.first.toInt() > difference.second.toInt()) return null
    return version.takeIf {
        row.getValue("assets").jsonArray.any { asset ->
            asset.jsonObject["name"] == JsonPrimitive("E-Menu-$version-$suffix") &&
                asset.jsonObject["state"] == JsonPrimitive("uploaded")
        }
    }
}

private suspend fun updateMessage(version: String) = withContext(Dispatchers.IO) {
    try {
        val request = HttpRequest.newBuilder(URI("https://api.github.com/repos/Liliwqt/E-Menu/releases/latest"))
            .timeout(Duration.ofSeconds(10)).build()
        val response = HttpClient.newHttpClient().sendAsync(request, HttpResponse.BodyHandlers.ofString())
            .get(12, java.util.concurrent.TimeUnit.SECONDS)
        check(response.statusCode() == 200)
        val build = if (windows) "windows-x64.msi" else "linux-amd64.deb"
        val next = newerRelease(version, build, response.body())
        if (next == null) "No newer installer found for this computer."
        else "Version $next is available. Finish any open order, then use Get the app at touch-menu-web.online to update."
    } catch (_: Exception) { "Couldn’t check for updates. Check your connection and try again." }
}

fun main(args: Array<String>) {
    val local = args.contentEquals(arrayOf("--local-emulators"))
    require(local || (args.isEmpty() && System.getenv("EMENU_TEST_PROFILE") == null))
    val config = Properties().apply { DeviceStore::class.java.getResourceAsStream("/emenu.properties")!!.use(::load) }
    val version = config.getProperty("version")
    val root = when {
        local -> Path.of(checkNotNull(System.getenv("EMENU_TEST_PROFILE")), "emulator-only")
        windows -> Path.of(checkNotNull(System.getenv("LOCALAPPDATA")), "E-Menu")
        else -> Path.of(System.getProperty("user.home"), ".local", "share", "e-menu")
    }
    application {
        var session by remember { mutableStateOf<DesktopSession?>(null) }
        var error by remember { mutableStateOf<String?>(null) }
        var updates by remember { mutableStateOf<String?>(null) }
        val scope = rememberCoroutineScope()
        LaunchedEffect(Unit) {
            try {
                val api = if (local) DesktopApi("demo-only", DesktopEmulators()) else DesktopApi(config.getProperty("apiKey"))
                DeviceStore(root).use { store ->
                    DesktopSession(api, store).also { session = it }.run()
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                session = null
                error = "Close other copies of E-Menu and check access to this account’s device storage. Do not delete the device profile."
            }
        }
        val status = session?.status ?: if (error == null) "Connecting" else "Can’t open E-Menu"
        Window(
            title = (if (local) "E-Menu [LOCAL]" else "E-Menu") + " - $status",
            onCloseRequest = ::exitApplication,
            state = rememberWindowState(width = 720.dp, height = 720.dp)
        ) {
            window.minimumSize = Dimension(360, 480)
            if (!local) MenuBar {
                Menu("Help") {
                    Item("Check for updates…", enabled = updates == null) {
                        updates = "Checking for updates…"
                        scope.launch { val result = updateMessage(version); if (updates != null) updates = result }
                    }
                }
            }
            MaterialTheme(colorScheme = colors) {
                Surface(Modifier.fillMaxSize()) {
                    val active = session
                    if (active != null && status == "Menu") DevicePreview(active.menu)
                    else Registration(status, active?.deviceId, error, version)
                }
                updates?.let { message ->
                    AlertDialog(onDismissRequest = { updates = null }, title = { Text("E-Menu $version") },
                        text = { Text(message) }, confirmButton = { TextButton({ updates = null }) { Text("Close") } })
                }
            }
        }
    }
}

@Composable
private fun Registration(status: String, uid: String?, error: String?, version: String) {
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 496.dp).padding(32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("E-Menu  $version", style = MaterialTheme.typography.labelLarge, color = colors.primary)
            Text(status, style = MaterialTheme.typography.headlineLarge)
            Text(error ?: when (status) {
                "Register device" -> "Sign in at touch-menu-web.online. Open Devices for your branch and register this Device ID. If it’s already listed, check that it’s active."
                "Check device access" -> "Ask the branch manager to check registration. The menu will open automatically when access is restored."
                "Check previous order" -> "An unfinished order belongs to another branch or can’t be read. Ask staff to check Orders and restore the original registration."
                "Connection lost" -> "Ordering is paused. We’ll reconnect automatically when the network is available."
                else -> "Checking your device registration…"
            }, style = MaterialTheme.typography.bodyLarge)
            if (uid != null && status in setOf("Register device", "Check device access", "Check previous order")) {
                var copied by remember(uid) { mutableStateOf(false) }
                SelectionContainer { Text(uid, fontFamily = FontFamily.Monospace) }
                Button(onClick = {
                    copied = runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(uid), null) }.isSuccess
                }) { Text(if (copied) "Device ID copied" else "Copy Device ID") }
            }
        }
    }
}
