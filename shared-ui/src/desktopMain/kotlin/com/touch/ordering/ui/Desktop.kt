package com.touch.ordering.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyShortcut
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

private data class DesktopVersion(val major: Int, val minor: Int, val patch: Int) : Comparable<DesktopVersion> {
    override fun compareTo(other: DesktopVersion) = compareValuesBy(this, other,
        DesktopVersion::major, DesktopVersion::minor, DesktopVersion::patch)

    companion object {
        fun parse(text: String): DesktopVersion? {
            if (!text.matches(Regex("[0-9]{1,5}(\\.[0-9]{1,5}){2}"))) return null
            val (major, minor, patch) = text.split('.').map(String::toInt)
            return DesktopVersion(major, minor, patch)
        }
    }
}

internal fun newerRelease(installed: String, suffix: String, response: String): String? {
    if (suffix !in setOf("linux-amd64.deb", "windows-x64.msi")) return null
    val current = DesktopVersion.parse(installed) ?: return null
    val rows = runCatching { Json.parseToJsonElement(response) as? JsonArray }.getOrNull() ?: return null
    return rows.mapNotNull { item ->
        val row = item as? JsonObject ?: return@mapNotNull null
        if (row["draft"] != JsonPrimitive(false) || row["prerelease"] != JsonPrimitive(false)) return@mapNotNull null
        val tag = row.readText("tag_name")?.takeIf { it.startsWith("v") } ?: return@mapNotNull null
        val text = tag.drop(1)
        val version = DesktopVersion.parse(text)?.takeIf { it > current } ?: return@mapNotNull null
        val name = "E-Menu-$text-$suffix"
        val download = "https://github.com/Liliwqt/E-Menu/releases/download/$tag/$name"
        val assets = row["assets"] as? JsonArray ?: return@mapNotNull null
        if (assets.none { it is JsonObject && it.readText("name") == name &&
                it.readText("state") == "uploaded" && it.readText("browser_download_url") == download }) {
            return@mapNotNull null
        }
        version to text
    }.maxByOrNull { it.first }?.second
}

private suspend fun updateMessage(version: String) = withContext(Dispatchers.IO) {
    try {
        val request = HttpRequest.newBuilder(URI("https://api.github.com/repos/Liliwqt/E-Menu/releases?per_page=50"))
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

private val PORTAL_REQUEST_ID = Regex("[a-zA-Z0-9_-]{24}")

private data class PortalApproval(val id: String, val authorization: MenuAuthorization, val rechecked: Boolean) {
    fun matches(event: JsonObject) = id == event.readText("requestId") &&
        authorization.branch.companyId == event.readText("company") &&
        authorization.branch.branchId == event.readText("branch")
}

private fun portalFailure(problem: String?) = when (problem) {
    "sandbox", "renderer" -> "The isolated web renderer could not start safely. You can retry or open the web app in your browser. Menu mode is unavailable."
    "startup-timeout" -> "The embedded web app didn’t finish opening. You can retry or open the web app in your browser. Menu mode is unavailable."
    else -> "Couldn’t open the embedded portal. Try again or open the web app in your browser."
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
        val browserFallback = remember { PortalBrowserFallback() }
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
                val window = withContext(Dispatchers.IO) { DesktopPortalProcess.open(fixturePort) }
                if (local) println("Embedded loopback portal worker started")
                embedded = window
                portal = window
                window.tell("uid", active.deviceId)
                when (val opening = awaitPortalStartup(window::read)) {
                    PortalStartup.Ready -> if (local) println("Embedded loopback portal page ready")
                    PortalStartup.Closed -> {
                        exitApplication()
                        return@LaunchedEffect
                    }
                    is PortalStartup.Failed -> {
                        if (local) println("Embedded loopback portal startup failed: ${opening.reason ?: "unavailable"}")
                        portalProblem = portalFailure(opening.reason)
                        return@LaunchedEffect
                    }
                }
                var approval: PortalApproval? = null
                while (true) {
                    val event = window.read() ?: break
                    when (event.readText("action")) {
                        "unavailable" -> {
                            portalProblem = portalFailure(event.readText("problem"))
                            break
                        }
                        "closed" -> {
                            exitApplication()
                            return@LaunchedEffect
                        }
                        "records" -> if (!local) {
                            val branch = event.readText("branch").orEmpty()
                            if (branch.matches(RECORD_BRANCH)) openSystemPortal(policy.home.resolve("/subscription/$branch"))
                        }
                        "request" -> {
                            val id = event.readText("requestId").orEmpty()
                            val branch = DeviceBranch(event.readText("company").orEmpty(), event.readText("branch").orEmpty())
                            if (!id.matches(PORTAL_REQUEST_ID) || !branch.valid() || approval != null) {
                                window.tell("declined", requestId = id)
                                continue
                            }
                            val verified = active.authorizeMenu(branch)
                            if (verified == null || verified != active.menuAuthorization || !window.isAlive) {
                                window.tell("declined", requestId = id)
                                continue
                            }
                            approval = PortalApproval(id, verified, false)
                            window.tell("confirm", requestId = id)
                        }
                        "approved" -> {
                            val previous = approval?.takeIf { it.matches(event) && !it.rechecked } ?: continue
                            // The web request and the native click are not credentials. Recheck the
                            // same active enrollment and reject even a generation change in between.
                            val renewed = active.authorizeMenu(previous.authorization.branch)
                            if (renewed != previous.authorization || renewed != active.menuAuthorization || !window.isAlive) {
                                approval = null
                                window.tell("declined", requestId = previous.id)
                                continue
                            }
                            approval = previous.copy(rechecked = true)
                            window.tell("verified-approval", requestId = previous.id)
                        }
                        "cancelled" -> if (approval?.matches(event) == true) approval = null
                        "ready-to-enter" -> {
                            val confirmed = approval?.takeIf { it.matches(event) && it.rechecked } ?: continue
                            if (confirmed.authorization == active.menuAuthorization && window.isAlive) {
                                selectedMenu = confirmed.authorization
                                break
                            }
                            approval = null
                            window.tell("declined", requestId = confirmed.id)
                        }
                        else -> error("Unexpected portal worker response")
                    }
                }
                if (selectedMenu == null && portalProblem == null) portalProblem = portalFailure(null)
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
                if (menuVisible) Menu("View") {
                    Item("Return to web app", shortcut = KeyShortcut(Key.B, ctrl = true, shift = true), onClick = ::returnToPortal)
                }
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
                        fallbackBrowserState = browserFallback.state,
                        onWeb = ::returnToPortal,
                        onBrowser = { scope.launch {
                            // The browser never receives a device ID, bridge, or native menu authorization.
                            when (browserFallback.openOnce { openLinuxFallbackPortal(policy.home) }) {
                                true -> if (portalProblem != null) {
                                    portalProblem = "The web app is open in your browser. Menu mode needs the embedded web app."
                                }
                                false -> if (portalProblem != null) {
                                    portalProblem = "Couldn’t open the default browser. Check your browser and try again."
                                }
                                null -> Unit
                            }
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
internal fun WebEntry(
    status: String?, uid: String?, error: String?, useBrowser: Boolean, browserDispatched: Boolean,
    version: String, canEnter: Boolean, fallbackBrowserState: PortalBrowserState,
    onWeb: () -> Unit, onBrowser: () -> Unit, onEnter: () -> Unit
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
                OutlinedButton(onClick = onBrowser, enabled = fallbackBrowserState == PortalBrowserState.Available) {
                    Text(when (fallbackBrowserState) {
                        PortalBrowserState.Available -> "Open web app in browser instead"
                        PortalBrowserState.Opening -> "Opening web app in browser…"
                        PortalBrowserState.Opened -> "Web app opened in browser"
                    })
                }
            }
        }
    }
}
