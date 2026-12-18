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
private val linux = System.getProperty("os.name").startsWith("Linux")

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
    if (linux && args.contentEquals(arrayOf(PORTAL_WORKER_ARG))) {
        runLinuxPortal()
        return
    }
    val local = args.contentEquals(arrayOf("--local-emulators"))
    require(local || (args.isEmpty() && System.getenv("EMENU_TEST_PROFILE") == null))
    val fixturePort = if (local) requireNotNull(System.getenv("EMENU_TEST_PORTAL_PORT")?.toIntOrNull()) else null
    val policy = fixturePort?.let(DesktopPortalPolicy::loopback) ?: DesktopPortalPolicy.production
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
        var portal by remember { mutableStateOf<DesktopPortalProcess?>(null) }
        var portalRound by remember { mutableIntStateOf(0) }
        var portalProblem by remember { mutableStateOf<String?>(null) }
        val useBrowser = !linux
        var browserDispatched by remember { mutableStateOf(false) }
        var checkingEntry by remember { mutableStateOf(false) }
        var selectedMenu by remember { mutableStateOf<MenuAuthorization?>(null) }
        val scope = rememberCoroutineScope()

        fun returnToPortal() {
            selectedMenu = null
            browserDispatched = false
            portalProblem = null
            portalRound++
        }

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
        val active = session
        val currentAuthorization = active?.menuAuthorization
        val menuVisible = selectedMenu != null && selectedMenu == currentAuthorization
        LaunchedEffect(selectedMenu, currentAuthorization) {
            // A different branch, loss of access or connection invalidates the old choice;
            // permission later coming back must not silently put this window into menu mode.
            if (selectedMenu != null && !menuVisible) returnToPortal()
        }
        LaunchedEffect(active, portalRound, useBrowser) {
            if (active == null) return@LaunchedEffect
            if (useBrowser) {
                browserDispatched = openSystemPortal(policy.home)
                if (!browserDispatched) portalProblem = "Couldn’t open the web app. Check your default browser and try again."
                return@LaunchedEffect
            }
            var embedded: DesktopPortalProcess? = null
            try {
                if (local) println("Opening the embedded loopback portal worker")
                val window = withContext(Dispatchers.IO) { DesktopPortalProcess.open(root.resolve("portal"), fixturePort) }
                if (local) println("Embedded loopback portal worker started")
                embedded = window
                portal = window
                window.tell("uid", active.deviceId)
                var visible = false
                while (true) {
                    val event = window.read() ?: break
                    when (event.readText("action")) {
                        "visible" -> {
                            visible = true
                            if (local) println("Embedded loopback portal window visible")
                        }
                        "unavailable" -> {
                            if (local) println("Embedded loopback portal engine unavailable")
                            break
                        }
                        "closed" -> {
                            if (visible) exitApplication()
                            break
                        }
                        "records" -> if (!local) {
                            val branch = event.readText("branch").orEmpty()
                            if (branch.matches(RECORD_BRANCH)) openSystemPortal(policy.home.resolve("/subscription/$branch"))
                        }
                        "enter" -> {
                            val requested = DeviceBranch(event.readText("company").orEmpty(), event.readText("branch").orEmpty())
                            if (!requested.valid()) continue
                            val approval = active.authorizeMenu(requested)
                            if (approval != null && approval == active.menuAuthorization && window.isAlive) {
                                selectedMenu = approval
                                break
                            }
                            window.tell("declined")
                        }
                    }
                }
                if (selectedMenu == null && !visible) {
                    portalProblem = "Couldn’t open the embedded portal. Try again or open the web app in your browser."
                } else if (selectedMenu == null && window.isAlive.not()) {
                    portalProblem = "The embedded portal stopped. Open it again before entering menu mode."
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (local) println("Embedded loopback launcher failure: ${e.javaClass.simpleName}")
                portalProblem = "Couldn’t open the embedded portal. Try again or open the web app in your browser."
            } finally {
                portal = null
                if (embedded != null) withContext(NonCancellable + Dispatchers.IO) { embedded.close() }
            }
        }
        LaunchedEffect(portal, active?.deviceId) { portal?.tell("uid", active?.deviceId) }

        val status = when {
            menuVisible -> "Menu"
            error != null -> "Can’t open E-Menu"
            useBrowser -> "Web app"
            else -> "Portal launcher"
        }
        Window(
            visible = menuVisible || useBrowser || portalProblem != null || error != null,
            title = (if (local) "E-Menu [LOCAL]" else "E-Menu") + " - $status",
            onCloseRequest = ::exitApplication,
            state = rememberWindowState(width = 720.dp, height = 720.dp)
        ) {
            window.minimumSize = Dimension(360, 480)
            if (!local || menuVisible) MenuBar {
                if (menuVisible) Menu("View") { Item("Return to web app", onClick = ::returnToPortal) }
                if (!local) Menu("Help") {
                    Item("Check for updates…", enabled = updates == null) {
                        updates = "Checking for updates…"
                        scope.launch { val result = updateMessage(version); if (updates != null) updates = result }
                    }
                }
            }
            MaterialTheme(colorScheme = colors) {
                Surface(Modifier.fillMaxSize()) {
                    if (active != null && menuVisible) DevicePreview(active.menu)
                    else WebEntry(
                        status = active?.status, uid = active?.deviceId, error = error ?: portalProblem,
                        useBrowser = useBrowser, browserDispatched = browserDispatched, version = version,
                        canEnter = !linux && browserDispatched && currentAuthorization != null && !checkingEntry,
                        onWeb = ::returnToPortal,
                        onBrowser = { scope.launch {
                            val opened = openSystemPortal(policy.home)
                            if (opened) portalProblem = "The web app is open in your browser. Retry the embedded web app to enter menu mode."
                        } },
                        onEnter = {
                            if (!linux && browserDispatched && active != null && !checkingEntry) {
                                checkingEntry = true
                                scope.launch {
                                    try {
                                        val approval = active.authorizeMenu(null)
                                        if (approval != null && approval == active.menuAuthorization && browserDispatched) {
                                            selectedMenu = approval
                                        }
                                    } finally {
                                        checkingEntry = false
                                    }
                                }
                            }
                        }
                    )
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
private fun WebEntry(
    status: String?, uid: String?, error: String?, useBrowser: Boolean, browserDispatched: Boolean,
    version: String, canEnter: Boolean, onWeb: () -> Unit, onBrowser: () -> Unit, onEnter: () -> Unit
) {
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 496.dp).padding(32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("E-Menu  $version", style = MaterialTheme.typography.labelLarge, color = colors.primary)
            Text("E-Menu web app", style = MaterialTheme.typography.headlineLarge)
            Text(error ?: when {
                !browserDispatched -> "Opening the E-Menu web app…"
                status == "Register device" -> "Sign in in your browser. In Devices, register the Device ID below, then return here to enter menu mode."
                status == "Check previous order" -> "An unfinished order belongs to another branch or can’t be read. Ask staff to restore the original registration."
                status == "Check device access" -> "Ask a branch manager to check this device’s registration."
                status == "Connection lost" -> "Ordering is paused until the connection returns."
                else -> "Use the E-Menu web app first. When you’re ready to take orders, return here and choose Enter menu mode."
            }, style = MaterialTheme.typography.bodyLarge)
            if (browserDispatched && uid != null && status in setOf("Register device", "Check device access", "Check previous order")) {
                var copied by remember(uid) { mutableStateOf(false) }
                SelectionContainer { Text(uid, fontFamily = FontFamily.Monospace) }
                OutlinedButton(onClick = {
                    copied = runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(uid), null) }.isSuccess
                }) { Text(if (copied) "Device ID copied" else "Copy Device ID") }
            }
            if (useBrowser) {
                OutlinedButton(onClick = onWeb) { Text("Open web app in browser") }
                Button(onClick = onEnter, enabled = canEnter) { Text("Enter menu mode") }
            } else if (error != null) {
                Button(onClick = onWeb) { Text("Retry embedded web app") }
                OutlinedButton(onClick = onBrowser) { Text("Open web app in browser instead") }
            }
        }
    }
}
